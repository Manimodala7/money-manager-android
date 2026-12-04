package com.fintech.moneymanager.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fintech.moneymanager.data.AppDatabase
import com.fintech.moneymanager.data.BudgetEntity
import com.fintech.moneymanager.data.CategoryCatalog
import com.fintech.moneymanager.data.TransactionEntity
import com.fintech.moneymanager.notifications.NotificationHelper
import com.fintech.moneymanager.sms.BankSmsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()

    val transactions = dao.getApprovedTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingTransactions = dao.getPendingSmsTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val budgets = dao.getAllBudgets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (dao.getBudgetByCategory("ICICI Credit Card xx3008") == null) {
                dao.upsertBudget(BudgetEntity("ICICI Credit Card xx3008", 15000.0))
            }
        }
    }

    fun addTransaction(
        amount: Double,
        type: String,
        category: String,
        subCategory: String,
        paymentMode: String,
        accountName: String,
        note: String
    ) {
        viewModelScope.launch {
            dao.insertTransaction(
                TransactionEntity(
                    amount = amount,
                    type = type,
                    category = category,
                    subCategory = subCategory,
                    paymentMode = paymentMode,
                    merchantOrNote = note.ifBlank { "$subCategory ($category)" },
                    bankName = accountName,
                    isPendingApproval = false
                )
            )
            checkBudgetThreshold(category)
            checkBudgetThreshold(accountName)
        }
    }

    fun editTransaction(updated: TransactionEntity) {
        viewModelScope.launch {
            dao.updateTransaction(updated)
            checkBudgetThreshold(updated.category)
            checkBudgetThreshold(updated.bankName)
        }
    }

    fun deleteTransaction(tx: TransactionEntity) {
        viewModelScope.launch {
            dao.deleteTransaction(tx)
        }
    }

    fun clearAllTransactions() {
        viewModelScope.launch {
            dao.clearAllTransactions()
        }
    }

    fun recordCreditCardRepayment(
        amount: Double,
        fromBankAccount: String,
        creditCardName: String = "Credit Card xx1009"
    ) {
        viewModelScope.launch {
            dao.insertTransaction(
                TransactionEntity(
                    amount = amount,
                    type = "EXPENSE",
                    category = "Self Transfer",
                    subCategory = "CC Bill Repayment",
                    paymentMode = "Bank Transfer",
                    merchantOrNote = "Paid $creditCardName from $fromBankAccount",
                    bankName = fromBankAccount,
                    isPendingApproval = false
                )
            )
            dao.insertTransaction(
                TransactionEntity(
                    amount = amount,
                    type = "INCOME",
                    category = "Self Transfer",
                    subCategory = "CC Bill Repayment",
                    paymentMode = "Credit Card",
                    merchantOrNote = "Repayment from $fromBankAccount",
                    bankName = creditCardName,
                    isPendingApproval = false
                )
            )
        }
    }

    fun approvePendingTransaction(
        item: TransactionEntity,
        selectedCategory: String,
        selectedSubCategory: String,
        selectedAccount: String,
        customNote: String
    ) {
        viewModelScope.launch {
            dao.updateTransaction(
                item.copy(
                    category = selectedCategory,
                    subCategory = selectedSubCategory,
                    bankName = selectedAccount,
                    merchantOrNote = customNote.ifBlank { "$selectedSubCategory - ${item.merchantOrNote}" },
                    isPendingApproval = false
                )
            )
            checkBudgetThreshold(selectedCategory)
            checkBudgetThreshold(selectedAccount)
        }
    }

    fun dismissPendingTransaction(item: TransactionEntity) {
        viewModelScope.launch {
            dao.deleteTransaction(item)
        }
    }

    fun updateBudget(categoryOrAccount: String, limit: Double) {
        viewModelScope.launch {
            dao.upsertBudget(BudgetEntity(categoryOrAccount, limit))
        }
    }

    fun simulateBankSms(rawMessage: String, onResult: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            val parsed = BankSmsParser.parse("BANK-SMS", rawMessage)
            if (parsed != null) {
                val settingsPrefs = getApplication<Application>()
                    .getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)
                val autoApprove = settingsPrefs.getBoolean("auto_approve_sms", false)
                val (autoCat, autoSub) = CategoryCatalog.autoDetectCategory(rawMessage, parsed.type)

                dao.insertTransaction(
                    TransactionEntity(
                        amount = parsed.amount,
                        type = parsed.type,
                        category = autoCat,
                        subCategory = autoSub,
                        paymentMode = parsed.paymentMode,
                        merchantOrNote = if (autoApprove) "[$autoSub] ${parsed.merchant}" else parsed.merchant,
                        bankName = parsed.bankName,
                        isPendingApproval = !autoApprove,
                        rawSms = rawMessage
                    )
                )
                NotificationHelper.sendSmsDetectedNotification(
                    context = getApplication(),
                    amount = parsed.amount,
                    type = parsed.type,
                    merchant = "${parsed.merchant} ($autoSub)",
                    bank = parsed.bankName,
                    autoApproved = autoApprove
                )
                onResult?.invoke(
                    if (autoApprove) "Auto-saved ${parsed.type} ₹${parsed.amount} (${parsed.bankName})"
                    else "Detected ${parsed.type} ₹${parsed.amount} (${parsed.bankName}) — Approve pop-up ready"
                )
            } else {
                onResult?.invoke("Ignored! (Spam or unrecognized bank account)")
            }
        }
    }

    fun importCsvFromUri(uri: Uri, onComplete: (Int, Int) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            var importedCount = 0
            var skippedCount = 0

            try {
                val existing = dao.getApprovedTransactionsSnapshot()
                val existingKeys = existing.map { tx ->
                    "${tx.timestamp / 60_000L}_${tx.amount}_${tx.type}_${tx.bankName}"
                }.toMutableSet()

                val toInsert = mutableListOf<TransactionEntity>()
                val dateFormats = listOf(
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()),
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()),
                    SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.getDefault()),
                    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()),
                    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                )

                val resolver = getApplication<Application>().contentResolver
                resolver.openInputStream(uri)?.use { inputStream ->
                    BufferedReader(InputStreamReader(inputStream)).useLines { lines ->
                        lines.forEachIndexed { index, rawLine ->
                            val line = rawLine.trim()
                            if (line.isEmpty()) return@forEachIndexed
                            if (index == 0 && (line.startsWith("Date_Time", true) || line.startsWith("Date", true))) {
                                return@forEachIndexed
                            }

                            val cols = parseCsvRow(line)
                            if (cols.size < 6) return@forEachIndexed

                            val dateStr = cols[0].trim()
                            val account = cols[1].trim().ifEmpty { "Union Bank *0007" }
                            val typeRaw = cols[2].trim().uppercase()
                            val type = if (typeRaw == "INCOME" || typeRaw == "CREDIT") "INCOME" else "EXPENSE"
                            val category = cols[3].trim().ifEmpty { "Food & Dining" }
                            val mode = cols[4].trim().ifEmpty { "UPI" }
                            val amount = cols[5].trim().replace(",", "").replace("₹", "").toDoubleOrNull()
                                ?: return@forEachIndexed
                            val note = cols.getOrNull(6)?.trim() ?: ""

                            val timestamp = dateStr.toLongOrNull() ?: run {
                                var parsedTime: Long? = null
                                for (fmt in dateFormats) {
                                    parsedTime = try {
                                        fmt.parse(dateStr)?.time
                                    } catch (_: Exception) {
                                        null
                                    }
                                    if (parsedTime != null) break
                                }
                                parsedTime ?: System.currentTimeMillis()
                            }

                            val subCat = Regex("""^\[([^\]]+)]""").find(note)?.groupValues?.get(1) ?: "General"
                            val dedupeKey = "${timestamp / 60_000L}_${amount}_${type}_${account}"

                            if (existingKeys.contains(dedupeKey)) {
                                skippedCount++
                            } else {
                                existingKeys.add(dedupeKey)
                                toInsert.add(
                                    TransactionEntity(
                                        amount = amount,
                                        type = type,
                                        category = category,
                                        subCategory = subCat,
                                        paymentMode = mode,
                                        merchantOrNote = note.ifBlank { category },
                                        bankName = account,
                                        timestamp = timestamp,
                                        isPendingApproval = false
                                    )
                                )
                                importedCount++
                            }
                        }
                    }
                }

                if (toInsert.isNotEmpty()) {
                    dao.insertTransactions(toInsert)
                }
            } catch (_: Exception) {
            }

            withContext(Dispatchers.Main) {
                onComplete(importedCount, skippedCount)
            }
        }
    }

    private fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private suspend fun checkBudgetThreshold(category: String) {
        val totalSpent = dao.getTotalSpentForCategory(category) ?: 0.0
        val budgetList = budgets.value
        val limit = budgetList.find { it.category.equals(category, ignoreCase = true) }?.monthlyLimit ?: return
        if (limit > 0 && totalSpent >= limit * 0.8) {
            NotificationHelper.sendBudgetWarning(getApplication(), category, totalSpent, limit)
        }
    }
}
