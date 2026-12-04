package com.fintech.moneymanager

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.fintech.moneymanager.data.AppDatabase
import com.fintech.moneymanager.data.BudgetEntity
import com.fintech.moneymanager.data.TransactionEntity
import com.fintech.moneymanager.notifications.DailyReminderWorker
import com.fintech.moneymanager.notifications.NotificationHelper
import com.fintech.moneymanager.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

val DarkBg = Color(0xFF0B110E)
val CardBg = Color(0xFF15201B)
val CardElevated = Color(0xFF1E2E27)
val EmeraldGreen = Color(0xFF10B981)
val EmeraldDark = Color(0xFF064E3B)
val SlateGray = Color(0xFF94A3B8)
val DangerRed = Color(0xFFF43F5E)

val USER_ACCOUNTS = listOf(
    "Union Bank *0007",
    "ICICI Bank XX002",
    "Slice xx9448",
    "Credit Card xx1009",
    "ICICI Credit Card xx3008"
)

val BANK_ACCOUNTS_ONLY = listOf(
    "Union Bank *0007",
    "ICICI Bank XX002",
    "Slice xx9448"
)

val CREDIT_CARDS_ONLY = listOf(
    "Credit Card xx1009",
    "ICICI Credit Card xx3008"
)

enum class TimeFilterMode(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    ALL("All Time")
}

object LocalMathEvaluator {
    fun evaluate(expression: String): Double? {
        val clean = expression.replace(",", "").replace("₹", "").replace(" ", "")
        if (clean.isEmpty()) return null
        return try {
            val tokens = mutableListOf<String>()
            val currentNum = StringBuilder()
            for (ch in clean) {
                if (ch == '+' || ch == '-' || ch == '*' || ch == '/') {
                    if (currentNum.isNotEmpty()) {
                        tokens.add(currentNum.toString())
                        currentNum.clear()
                    }
                    tokens.add(ch.toString())
                } else {
                    currentNum.append(ch)
                }
            }
            if (currentNum.isNotEmpty()) {
                tokens.add(currentNum.toString())
            }
            if (tokens.isEmpty()) return null

            val values = mutableListOf<Double>()
            val ops = mutableListOf<String>()

            var i = 0
            while (i < tokens.size) {
                val t = tokens[i]
                if ((t == "+" || t == "-") && (i == 0 || tokens[i - 1] in listOf("+", "-", "*", "/"))) {
                    val nextVal = tokens.getOrNull(i + 1)?.toDoubleOrNull() ?: return null
                    values.add(if (t == "-") -nextVal else nextVal)
                    i += 2
                } else if (t in listOf("+", "-", "*", "/")) {
                    ops.add(t)
                    i++
                } else {
                    val v = t.toDoubleOrNull() ?: return null
                    if (ops.isNotEmpty() && (ops.last() == "*" || ops.last() == "/")) {
                        val op = ops.removeAt(ops.lastIndex)
                        val prev = values.removeAt(values.lastIndex)
                        values.add(if (op == "*") prev * v else if (v != 0.0) prev / v else 0.0)
                    } else {
                        values.add(v)
                    }
                    i++
                }
            }

            var result = values.firstOrNull() ?: return null
            var opIdx = 0
            for (vIdx in 1 until values.size) {
                val op = ops.getOrNull(opIdx++) ?: break
                if (op == "+") result += values[vIdx]
                else if (op == "-") result -= values[vIdx]
            }
            result
        } catch (e: Exception) {
            null
        }
    }
}

object LocalCategoryCatalog {
    val map: Map<String, List<String>> = linkedMapOf(
        "Food & Dining" to listOf("Zomato", "Swiggy", "Dineout", "Order", "Bought", "Cafe & Tea", "Street Food", "Snacks"),
        "Groceries" to listOf("Blinkit", "Zepto", "Instamart", "BigBasket", "DMart / Store", "Milk & Dairy", "Veggies & Fruits"),
        "Shopping" to listOf("Amazon", "Flipkart", "Myntra", "Ajio", "Electronics", "Clothing", "Footwear", "Home & Kitchen"),
        "Transport & Fuel" to listOf("Uber", "Ola", "Rapido", "Namma Yatri", "Petrol / Fuel", "Metro / Bus", "FASTag / Toll", "Parking"),
        "Bills & Utilities" to listOf("Mobile Recharge", "WiFi / Broadband", "Electricity", "Water / Gas", "DTH", "Subscriptions"),
        "Housing & Rent" to listOf("House Rent", "Maintenance", "Maid / Cook", "Laundry", "Repairs & Plumbing"),
        "Entertainment" to listOf("Movies / BookMyShow", "Netflix / OTT", "Spotify / YouTube", "Gaming", "Events & Outing"),
        "Investments" to listOf("IPO", "Mutual Funds / SIP", "Stocks / Equity", "Gold / SGB", "FD / RD", "Crypto"),
        "Health & Fitness" to listOf("Pharmacy / Meds", "Doctor Visit", "Lab Tests", "Gym / Cult", "Sports"),
        "Travel & Trips" to listOf("IRCTC / Trains", "Flights", "Hotels / Stay", "RedBus / Bus", "Holiday Spend"),
        "Personal Care" to listOf("Salon / Haircut", "Grooming / Skincare", "Spa & Wellness"),
        "Education & Work" to listOf("Online Courses", "Books", "Software / AI Tools", "Stationery"),
        "Gifts & Family" to listOf("Sent to Family", "Friends Split", "Gift / Festival", "Charity / Temple"),
        "EMI & Loans" to listOf("Credit Card EMI", "Personal Loan", "Vehicle EMI", "Slice / BNPL"),
        "Income / Credits" to listOf("Salary", "Cashback", "Friend Refund", "IPO / Stock Profit", "Interest / Dividend", "Bonus"),
        "Self Transfer" to listOf("CC Bill Repayment", "Bank to Bank", "ATM Cash Withdrawal", "UPI Lite / Wallet")
    )

    val allCategories: List<String> = map.keys.toList()

    fun getSubCategories(category: String): List<String> {
        return map[category] ?: listOf("General", "Order", "Bought", "Online", "Offline")
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.createChannels(this)
        scheduleDailyReminder()

        val openFromWidget = intent?.getBooleanExtra("OPEN_QUICK_ADD", false) ?: false
        val widgetCategory = intent?.getStringExtra("PRESET_CATEGORY") ?: "Food & Dining"

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = EmeraldGreen,
                    background = DarkBg,
                    surface = CardBg
                )
            ) {
                MoneyManagerApp(
                    initialOpenQuickAdd = openFromWidget,
                    initialPresetCategory = widgetCategory
                )
            }
        }
    }

    private fun scheduleDailyReminder() {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (before(now)) {
                add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        val initialDelayMs = (target.timeInMillis - now.timeInMillis).coerceAtLeast(0L)

        val workRequest = PeriodicWorkRequestBuilder<DailyReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "daily_spending_reminder",
            ExistingPeriodicWorkPolicy.UPDATE,
            workRequest
        )
    }
}

// Reusable Interactive Calendar Date + HH:mm Time Picker Selector
@Composable
fun DateTimePickerRow(
    timestampMillis: Long,
    onTimestampChange: (Long) -> Unit
) {
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm (hh:mm a)", Locale.getDefault()) }

    val formattedDate = remember(timestampMillis) { dateFormat.format(Date(timestampMillis)) }
    val formattedTime = remember(timestampMillis) { timeFormat.format(Date(timestampMillis)) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Transaction Date & Time (Calendar & HH:mm)", color = SlateGray, fontSize = 12.sp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Calendar Date Button
            OutlinedButton(
                onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            val updatedCal = Calendar.getInstance().apply {
                                timeInMillis = timestampMillis
                                set(Calendar.YEAR, year)
                                set(Calendar.MONTH, month)
                                set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            }
                            onTimestampChange(updatedCal.timeInMillis)
                        },
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH),
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.CalendarToday, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(formattedDate, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            // HH:mm Time Picker Button
            OutlinedButton(
                onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                    TimePickerDialog(
                        context,
                        { _, hourOfDay, minute ->
                            val updatedCal = Calendar.getInstance().apply {
                                timeInMillis = timestampMillis
                                set(Calendar.HOUR_OF_DAY, hourOfDay)
                                set(Calendar.MINUTE, minute)
                            }
                            onTimestampChange(updatedCal.timeInMillis)
                        },
                        cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE),
                        true // 24-hour HH:mm format enabled
                    ).show()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(formattedTime, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun CalculatorAmountField(
    expression: String,
    onExpressionChange: (String) -> Unit,
    label: String = "Amount or Math (e.g. 500+120-30)"
) {
    val evaluated = remember(expression) { LocalMathEvaluator.evaluate(expression) }
    val hasOperators = expression.any { it in listOf('+', '-', '*', '/') }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = expression,
            onValueChange = onExpressionChange,
            label = { Text(label) },
            trailingIcon = {
                if (hasOperators && evaluated != null) {
                    Surface(
                        color = EmeraldDark,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            "= ₹${String.format("%,.2f", evaluated)}",
                            color = EmeraldGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("+", "-", "*", "/").forEach { op ->
                val displayOp = when (op) {
                    "*" -> "×"
                    "/" -> "÷"
                    else -> op
                }
                OutlinedButton(
                    onClick = { onExpressionChange(expression + op) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Text(displayOp, color = EmeraldGreen, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Button(
                onClick = {
                    if (evaluated != null) {
                        val formatted = if (evaluated % 1.0 == 0.0) evaluated.toLong().toString() else String.format(Locale.US, "%.2f", evaluated)
                        onExpressionChange(formatted)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                Text("=", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            }
            OutlinedButton(
                onClick = { onExpressionChange("") },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                Text("C", color = DangerRed, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyManagerApp(
    initialOpenQuickAdd: Boolean = false,
    initialPresetCategory: String = "Food & Dining",
    vm: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.getDatabase(context).appDao() }
    val prefs = remember { context.getSharedPreferences("money_manager_balances", Context.MODE_PRIVATE) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddSheet by remember { mutableStateOf(initialOpenQuickAdd) }
    var presetCategory by remember { mutableStateOf(initialPresetCategory) }
    var editingTransaction by remember { mutableStateOf<TransactionEntity?>(null) }

    var baseBalances by remember {
        mutableStateOf(
            BANK_ACCOUNTS_ONLY.associateWith { acc ->
                prefs.getFloat("base_$acc", 0f).toDouble()
            }
        )
    }

    fun updateCurrentBankBalance(accountName: String, desiredCurrentBalance: Double, allTx: List<TransactionEntity>) {
        val accTx = allTx.filter { it.bankName == accountName }
        val txIncome = accTx.filter { it.type == "INCOME" }.sumOf { it.amount }
        val txExpense = accTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }
        val newBase = desiredCurrentBalance - (txIncome - txExpense)
        prefs.edit().putFloat("base_$accountName", newBase.toFloat()).apply()
        baseBalances = baseBalances.toMutableMap().apply { put(accountName, newBase) }
    }

    val transactions by vm.transactions.collectAsState()
    val pendingSms by vm.pendingTransactions.collectAsState()
    val budgets by vm.budgets.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    // 1. AUTO-DETECTED SMS TRANSACTION POP-UP DIALOG
    if (pendingSms.isNotEmpty()) {
        val currentPending = pendingSms.first()
        TransactionApprovalPopupDialog(
            item = currentPending,
            pendingCount = pendingSms.size,
            onApprove = { chosenType, cat, subCat, acc, note, chosenTimestamp ->
                val finalNote = if (note.startsWith("[")) note else "[$subCat] $note"
                scope.launch(Dispatchers.IO) {
                    dao.updateTransaction(
                        currentPending.copy(
                            type = chosenType,
                            category = cat,
                            subCategory = subCat,
                            bankName = acc,
                            merchantOrNote = finalNote,
                            timestamp = chosenTimestamp,
                            isPendingApproval = false
                        )
                    )
                }
            },
            onDismiss = {
                vm.dismissPendingTransaction(currentPending)
            }
        )
    }

    // 2. EDIT / DELETE EXISTING TRANSACTION DIALOG (with Date & HH:mm Picker)
    editingTransaction?.let { txToEdit ->
        EditTransactionDialog(
            tx = txToEdit,
            onSave = { updatedTx ->
                scope.launch(Dispatchers.IO) {
                    dao.updateTransaction(updatedTx)
                }
                editingTransaction = null
            },
            onDelete = {
                scope.launch(Dispatchers.IO) {
                    dao.deleteTransaction(txToEdit)
                }
                editingTransaction = null
            },
            onDismiss = { editingTransaction = null }
        )
    }

    Scaffold(
        containerColor = DarkBg,
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(Color.Transparent)
            ) {
                Surface(
                    color = CardBg,
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .align(Alignment.BottomCenter)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BottomNavItem("Transactions", Icons.Default.ReceiptLong, selectedTab == 0) { selectedTab = 0 }
                        BottomNavItem("Analytics", Icons.Default.PieChart, selectedTab == 1) { selectedTab = 1 }
                        Spacer(modifier = Modifier.width(64.dp))
                        BottomNavItem("Budget & A/c", Icons.Default.AccountBalanceWallet, selectedTab == 2) { selectedTab = 2 }
                        BottomNavItem("Settings", Icons.Default.Settings, selectedTab == 3) { selectedTab = 3 }
                    }
                }

                FloatingActionButton(
                    onClick = {
                        presetCategory = "Food & Dining"
                        showAddSheet = true
                    },
                    containerColor = EmeraldGreen,
                    contentColor = Color.Black,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(64.dp)
                        .align(Alignment.TopCenter)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Transaction", modifier = Modifier.size(32.dp))
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (selectedTab) {
                0 -> TransactionsScreen(
                    transactions = transactions,
                    baseBalances = baseBalances,
                    onUpdateBalance = { acc, newBal -> updateCurrentBankBalance(acc, newBal, transactions) },
                    onEditClick = { editingTransaction = it },
                    onDeleteClick = { tx ->
                        scope.launch(Dispatchers.IO) { dao.deleteTransaction(tx) }
                    }
                )
                1 -> AnalyticsScreen(transactions)
                2 -> BudgetScreen(
                    transactions = transactions,
                    budgets = budgets,
                    baseBalances = baseBalances,
                    onUpdateBalance = { acc, newBal -> updateCurrentBankBalance(acc, newBal, transactions) },
                    vm = vm
                )
                3 -> SettingsScreen(
                    transactions = transactions,
                    vm = vm,
                    onClearAll = {
                        scope.launch(Dispatchers.IO) {
                            transactions.forEach { dao.deleteTransaction(it) }
                        }
                    }
                )
            }
        }

        if (showAddSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAddSheet = false },
                containerColor = CardBg
            ) {
                QuickAddTransactionSheet(
                    initialCategory = presetCategory,
                    onSave = { amount, type, category, subCategory, mode, account, note, chosenTimestamp ->
                        val formattedNote = if (note.isBlank()) "[$subCategory] $category" else "[$subCategory] $note"
                        scope.launch(Dispatchers.IO) {
                            dao.insertTransaction(
                                TransactionEntity(
                                    amount = amount,
                                    type = type,
                                    category = category,
                                    paymentMode = mode,
                                    merchantOrNote = formattedNote,
                                    bankName = account,
                                    timestamp = chosenTimestamp,
                                    isPendingApproval = false
                                )
                            )
                        }
                        showAddSheet = false
                    }
                )
            }
        }
    }
}

@Composable
fun EditCurrentBalanceDialog(
    initialAccount: String,
    transactions: List<TransactionEntity>,
    baseBalances: Map<String, Double>,
    onSaveBalance: (String, Double) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedAcc by remember {
        mutableStateOf(if (initialAccount in BANK_ACCOUNTS_ONLY) initialAccount else BANK_ACCOUNTS_ONLY.first())
    }

    val currentCalculatedBalance = remember(selectedAcc, transactions, baseBalances) {
        val base = baseBalances[selectedAcc] ?: 0.0
        val inc = transactions.filter { it.bankName == selectedAcc && it.type == "INCOME" }.sumOf { it.amount }
        val exp = transactions.filter { it.bankName == selectedAcc && it.type == "EXPENSE" }.sumOf { it.amount }
        base + inc - exp
    }

    var balanceExpr by remember(selectedAcc) {
        mutableStateOf(
            if (currentCalculatedBalance == 0.0) "" else String.format(Locale.US, "%.2f", currentCalculatedBalance)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = {
            Text("Set Current Bank Balance", color = EmeraldGreen, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Select your bank account and enter its actual balance right now. Future transactions will automatically add or subtract from this amount!",
                    color = SlateGray,
                    fontSize = 12.sp
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BANK_ACCOUNTS_ONLY.forEach { acc ->
                        FilterChip(
                            selected = selectedAcc == acc,
                            onClick = { selectedAcc = acc },
                            label = { Text(acc, fontSize = 11.sp) }
                        )
                    }
                }

                CalculatorAmountField(
                    expression = balanceExpr,
                    onExpressionChange = { balanceExpr = it },
                    label = "Current Balance for $selectedAcc (₹)"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalBal = LocalMathEvaluator.evaluate(balanceExpr) ?: 0.0
                    onSaveBalance(selectedAcc, finalBal)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black)
            ) {
                Text("Update Balance", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = SlateGray)
            }
        }
    )
}

@Composable
fun TransactionApprovalPopupDialog(
    item: TransactionEntity,
    pendingCount: Int,
    onApprove: (String, String, String, String, String, Long) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember(item.id) { mutableStateOf(item.type) }
    var selectedCat by remember(item.id) {
        mutableStateOf(
            if (item.category in LocalCategoryCatalog.allCategories) item.category else LocalCategoryCatalog.allCategories.first()
        )
    }
    val subCatList = LocalCategoryCatalog.getSubCategories(selectedCat)
    var selectedSubCat by remember(item.id, selectedCat) { mutableStateOf(subCatList.first()) }
    var selectedAcc by remember(item.id) { mutableStateOf(item.bankName) }
    var note by remember(item.id) { mutableStateOf(item.merchantOrNote) }
    var txTimestamp by remember(item.id) { mutableLongStateOf(item.timestamp) }

    AlertDialog(
        onDismissRequest = { },
        containerColor = CardBg,
        title = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-Detected SMS!", color = EmeraldGreen, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (pendingCount > 1) {
                        Text("1 of $pendingCount", color = SlateGray, fontSize = 12.sp)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                val sign = if (selectedType == "INCOME") "+" else "-"
                val amtColor = if (selectedType == "INCOME") EmeraldGreen else DangerRed
                Text("$sign₹${String.format("%,.2f", item.amount)}", color = amtColor, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item.rawSms?.let {
                    Surface(color = DarkBg, shape = RoundedCornerShape(8.dp)) {
                        Text(it, color = SlateGray, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                    }
                }

                // Quick Debit / Credit toggle
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedType == "EXPENSE",
                        onClick = { selectedType = "EXPENSE" },
                        label = { Text("Expense (Debit)", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = selectedType == "INCOME",
                        onClick = {
                            selectedType = "INCOME"
                            selectedCat = "Income / Credits"
                        },
                        label = { Text("Income (Credit)", fontSize = 12.sp) }
                    )
                }

                DateTimePickerRow(
                    timestampMillis = txTimestamp,
                    onTimestampChange = { txTimestamp = it }
                )

                Text("Account:", color = SlateGray, fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    USER_ACCOUNTS.forEach { acc ->
                        FilterChip(
                            selected = selectedAcc == acc,
                            onClick = { selectedAcc = acc },
                            label = { Text(acc, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Main Category (16):", color = SlateGray, fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LocalCategoryCatalog.allCategories.forEach { cat ->
                        FilterChip(
                            selected = selectedCat == cat,
                            onClick = { selectedCat = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Sub-Category ($selectedCat):", color = EmeraldGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    subCatList.forEach { sub ->
                        FilterChip(
                            selected = selectedSubCat == sub,
                            onClick = { selectedSubCat = sub },
                            label = { Text(sub, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Merchant / Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApprove(selectedType, selectedCat, selectedSubCat, selectedAcc, note, txTimestamp) },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black)
            ) {
                Text("Save Transaction", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Dismiss", color = SlateGray)
            }
        }
    )
}

@Composable
fun EditTransactionDialog(
    tx: TransactionEntity,
    onSave: (TransactionEntity) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var amountText by remember { mutableStateOf(tx.amount.toString()) }
    var type by remember { mutableStateOf(tx.type) }
    var selectedAcc by remember { mutableStateOf(tx.bankName) }
    var selectedCat by remember {
        mutableStateOf(
            if (tx.category in LocalCategoryCatalog.allCategories) tx.category else LocalCategoryCatalog.allCategories.first()
        )
    }
    val subCatList = LocalCategoryCatalog.getSubCategories(selectedCat)
    var selectedSubCat by remember(selectedCat) { mutableStateOf(subCatList.first()) }
    var paymentMode by remember { mutableStateOf(tx.paymentMode) }
    var note by remember { mutableStateOf(tx.merchantOrNote.replace(Regex("""^\[.*?\]\s*"""), "")) }
    var txTimestamp by remember { mutableLongStateOf(tx.timestamp) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Edit Transaction", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(selected = type == "EXPENSE", onClick = { type = "EXPENSE" }, label = { Text("Expense") })
                    FilterChip(selected = type == "INCOME", onClick = { type = "INCOME" }, label = { Text("Income") })
                }

                CalculatorAmountField(
                    expression = amountText,
                    onExpressionChange = { amountText = it }
                )

                // Interactive Calendar Date & HH:mm Time Picker
                DateTimePickerRow(
                    timestampMillis = txTimestamp,
                    onTimestampChange = { txTimestamp = it }
                )

                Text("Account:", color = SlateGray, fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    USER_ACCOUNTS.forEach { acc ->
                        FilterChip(
                            selected = selectedAcc == acc,
                            onClick = { selectedAcc = acc },
                            label = { Text(acc, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Category:", color = SlateGray, fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LocalCategoryCatalog.allCategories.forEach { cat ->
                        FilterChip(
                            selected = selectedCat == cat,
                            onClick = { selectedCat = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Sub-Category:", color = EmeraldGreen, fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    subCatList.forEach { sub ->
                        FilterChip(
                            selected = selectedSubCat == sub,
                            onClick = { selectedSubCat = sub },
                            label = { Text(sub, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note / Merchant") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val newAmt = LocalMathEvaluator.evaluate(amountText) ?: tx.amount
                    val updatedNote = if (note.isBlank()) "[$selectedSubCat] $selectedCat" else "[$selectedSubCat] $note"
                    onSave(
                        tx.copy(
                            amount = newAmt,
                            type = type,
                            bankName = selectedAcc,
                            category = selectedCat,
                            paymentMode = paymentMode,
                            merchantOrNote = updatedNote,
                            timestamp = txTimestamp
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black)
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = SlateGray)
            }
        }
    )
}

@Composable
fun BottomNavItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) EmeraldGreen else SlateGray
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun TransactionsScreen(
    transactions: List<TransactionEntity>,
    baseBalances: Map<String, Double>,
    onUpdateBalance: (String, Double) -> Unit,
    onEditClick: (TransactionEntity) -> Unit,
    onDeleteClick: (TransactionEntity) -> Unit
) {
    val context = LocalContext.current
    var selectedAccountFilter by remember { mutableStateOf("All Accounts") }
    var selectedTimeFilter by remember { mutableStateOf(TimeFilterMode.DAILY) }
    var selectedDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedCategoryFilter by remember { mutableStateOf("All Categories") }
    var searchQuery by remember { mutableStateOf("") }
    var showEditBalanceModal by remember { mutableStateOf(false) }

    // Compute [startMillis, endMillis] for the active time filter & selected date
    val (rangeStart, rangeEnd, periodLabel) = remember(selectedTimeFilter, selectedDateMillis) {
        val cal = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
        when (selectedTimeFilter) {
            TimeFilterMode.DAILY -> {
                val start = (cal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                val end = (cal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }.timeInMillis
                val lbl = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(start))
                Triple(start, end, lbl)
            }
            TimeFilterMode.WEEKLY -> {
                val startCal = (cal.clone() as Calendar).apply {
                    firstDayOfWeek = Calendar.MONDAY
                    set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val endCal = (startCal.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_MONTH, 6)
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }
                val fmt = SimpleDateFormat("dd MMM", Locale.getDefault())
                Triple(startCal.timeInMillis, endCal.timeInMillis, "${fmt.format(startCal.time)} – ${fmt.format(endCal.time)}")
            }
            TimeFilterMode.MONTHLY -> {
                val startCal = (cal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val endCal = (startCal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }
                val lbl = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(startCal.time)
                Triple(startCal.timeInMillis, endCal.timeInMillis, lbl)
            }
            TimeFilterMode.ALL -> {
                Triple(0L, Long.MAX_VALUE, "All Time")
            }
        }
    }

    fun shiftSelectedDate(direction: Int) {
        val cal = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
        when (selectedTimeFilter) {
            TimeFilterMode.DAILY -> cal.add(Calendar.DAY_OF_MONTH, direction)
            TimeFilterMode.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, direction)
            TimeFilterMode.MONTHLY -> cal.add(Calendar.MONTH, direction)
            TimeFilterMode.ALL -> Unit
        }
        selectedDateMillis = cal.timeInMillis
    }

    val filteredTx = transactions.filter { tx ->
        val matchesAcc = selectedAccountFilter == "All Accounts" || tx.bankName == selectedAccountFilter
        val matchesTime = selectedTimeFilter == TimeFilterMode.ALL || (tx.timestamp in rangeStart..rangeEnd)
        val matchesCat = selectedCategoryFilter == "All Categories" || tx.category.equals(selectedCategoryFilter, ignoreCase = true)
        val matchesSearch = searchQuery.isBlank() ||
            tx.merchantOrNote.contains(searchQuery, true) ||
            tx.category.contains(searchQuery, true) ||
            tx.subCategory.contains(searchQuery, true) ||
            tx.bankName.contains(searchQuery, true) ||
            tx.amount.toString().contains(searchQuery)
        matchesAcc && matchesTime && matchesCat && matchesSearch
    }

    // Real-time Available Balance is always computed from ALL transactions for the selected account(s)
    val baseBalanceSum = if (selectedAccountFilter == "All Accounts") {
        BANK_ACCOUNTS_ONLY.sumOf { baseBalances[it] ?: 0.0 }
    } else if (selectedAccountFilter in BANK_ACCOUNTS_ONLY) {
        baseBalances[selectedAccountFilter] ?: 0.0
    } else {
        0.0
    }

    val bankTxNet = if (selectedAccountFilter == "All Accounts") {
        val bankOnlyTx = transactions.filter { it.bankName in BANK_ACCOUNTS_ONLY }
        bankOnlyTx.filter { it.type == "INCOME" }.sumOf { it.amount } -
            bankOnlyTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    } else {
        val accAllTx = transactions.filter { it.bankName == selectedAccountFilter }
        accAllTx.filter { it.type == "INCOME" }.sumOf { it.amount } -
            accAllTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    }
    val liveBalance = baseBalanceSum + bankTxNet

    // Period & Category filtered totals
    val periodIncome = filteredTx.filter { it.type == "INCOME" && !it.category.contains("Repayment", true) }.sumOf { it.amount }
    val periodExpense = filteredTx.filter { it.type == "EXPENSE" && !it.category.contains("Repayment", true) }.sumOf { it.amount }

    // Today's Spend (for quick glance regardless of filter)
    val todayStart = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val todaySpend = transactions
        .filter { tx ->
            (selectedAccountFilter == "All Accounts" || tx.bankName == selectedAccountFilter) &&
                tx.type == "EXPENSE" &&
                !tx.category.contains("Repayment", true) &&
                tx.timestamp >= todayStart
        }
        .sumOf { it.amount }

    if (showEditBalanceModal) {
        EditCurrentBalanceDialog(
            initialAccount = selectedAccountFilter,
            transactions = transactions,
            baseBalances = baseBalances,
            onSaveBalance = onUpdateBalance,
            onDismiss = { showEditBalanceModal = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(EmeraldDark),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("₹", color = EmeraldGreen, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Money Manager", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Smart Multi-Account Tracker", color = SlateGray, fontSize = 11.sp)
                    }
                }
                FilledTonalButton(
                    onClick = { showEditBalanceModal = true },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = CardElevated)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Set Balance", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        // 1. Account Filter Chips (All 5 Accounts)
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (listOf("All Accounts") + USER_ACCOUNTS).forEach { acc ->
                    FilterChip(
                        selected = selectedAccountFilter == acc,
                        onClick = { selectedAccountFilter = acc },
                        label = { Text(acc, fontSize = 12.sp) }
                    )
                }
            }
        }

        // 2. Gradient Balance Card + Filtered Period Spend Summary
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditBalanceModal = true }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF065F46), Color(0xFF111C18))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Available Balance ($selectedAccountFilter)", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                            Surface(
                                color = Color.Black.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    "Edit Balance ✎",
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("₹${String.format("%,.2f", liveBalance)}", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(modifier = Modifier.height(16.dp))

                        val spendHeading = when (selectedTimeFilter) {
                            TimeFilterMode.DAILY -> "Day Spent"
                            TimeFilterMode.WEEKLY -> "Week Spent"
                            TimeFilterMode.MONTHLY -> "Month Spent"
                            TimeFilterMode.ALL -> "Total Spent"
                        }
                        val creditHeading = when (selectedTimeFilter) {
                            TimeFilterMode.DAILY -> "Day Credited"
                            TimeFilterMode.WEEKLY -> "Week Credited"
                            TimeFilterMode.MONTHLY -> "Month Credited"
                            TimeFilterMode.ALL -> "Total Credited"
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Today's Spend", color = SlateGray, fontSize = 11.sp)
                                Text("₹${String.format("%,.0f", todaySpend)}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Column {
                                Text(creditHeading, color = EmeraldGreen, fontSize = 11.sp)
                                Text("+₹${String.format("%,.0f", periodIncome)}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(spendHeading, color = Color(0xFFF87171), fontSize = 11.sp)
                                Text("-₹${String.format("%,.0f", periodExpense)}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }

        // 3. Daily / Weekly / Monthly / All Filter + Interactive Date Navigator
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TimeFilterMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedTimeFilter == mode,
                                onClick = { selectedTimeFilter = mode },
                                label = { Text(mode.label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (selectedTimeFilter != TimeFilterMode.ALL) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { shiftSelectedDate(-1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous", tint = EmeraldGreen)
                            }

                            Surface(
                                color = CardElevated,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable {
                                    val cal = Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
                                    DatePickerDialog(
                                        context,
                                        { _, year, month, day ->
                                            val picked = Calendar.getInstance().apply {
                                                set(year, month, day, 12, 0, 0)
                                            }
                                            selectedDateMillis = picked.timeInMillis
                                        },
                                        cal.get(Calendar.YEAR),
                                        cal.get(Calendar.MONTH),
                                        cal.get(Calendar.DAY_OF_MONTH)
                                    ).show()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                                    Text(periodLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { selectedDateMillis = System.currentTimeMillis() },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Today", color = EmeraldGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                IconButton(
                                    onClick = { shiftSelectedDate(1) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Next", tint = EmeraldGreen)
                                }
                            }
                        }

                        // Highlight bar showing exact Spend & Credits for the chosen Date / Week / Month
                        Surface(
                            color = DarkBg,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Spent ($periodLabel): ₹${String.format("%,.2f", periodExpense)}",
                                    color = Color(0xFFF87171),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "+₹${String.format("%,.0f", periodIncome)}",
                                    color = EmeraldGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Category Filter Chips
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (listOf("All Categories") + LocalCategoryCatalog.allCategories).forEach { cat ->
                    FilterChip(
                        selected = selectedCategoryFilter == cat,
                        onClick = { selectedCategoryFilter = cat },
                        label = { Text(cat, fontSize = 11.sp) }
                    )
                }
            }
        }

        // 5. Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Zomato, Swiggy, UPI, amount...", color = SlateGray, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = EmeraldGreen) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear", tint = SlateGray)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val heading = if (selectedTimeFilter == TimeFilterMode.ALL) "All Activity" else "Activity • $periodLabel"
                Text(heading, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${filteredTx.size} transactions", color = SlateGray, fontSize = 12.sp)
            }
        }

        if (filteredTx.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.ReceiptLong, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(40.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No Transactions Found", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "No records match your selected date, account, or category filter.",
                            color = SlateGray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(filteredTx, key = { it.id }) { tx ->
                TransactionRow(
                    tx = tx,
                    onEdit = { onEditClick(tx) },
                    onDelete = { onDeleteClick(tx) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
fun TransactionRow(
    tx: TransactionEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(tx.timestamp) {
        SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.getDefault()).format(Date(tx.timestamp))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Friendly Category Avatar Badge
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardElevated),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    tx.category.take(2).uppercase(),
                    color = EmeraldGreen,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(tx.category, color = EmeraldGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(2.dp))
                Text(tx.merchantOrNote, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("${tx.bankName} • ${tx.paymentMode}", color = SlateGray, fontSize = 11.sp)
                Text(dateStr, color = SlateGray.copy(alpha = 0.8f), fontSize = 11.sp)
            }

            Column(horizontalAlignment = Alignment.End) {
                val sign = if (tx.type == "INCOME") "+" else "-"
                val color = if (tx.type == "INCOME") EmeraldGreen else Color.White
                Text("$sign₹${String.format("%,.2f", tx.amount)}", color = color, fontWeight = FontWeight.Bold, fontSize = 15.sp)

                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = SlateGray, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun AnalyticsScreen(transactions: List<TransactionEntity>) {
    val expenses = transactions.filter { it.type == "EXPENSE" && !it.category.contains("Repayment", true) }
    val totalSpend = expenses.sumOf { it.amount }.coerceAtLeast(1.0)
    val byCategory = expenses.groupBy { it.category }.mapValues { it.value.sumOf { tx -> tx.amount } }
        .entries.sortedByDescending { it.value }
    val byAccount = expenses.groupBy { it.bankName }.mapValues { it.value.sumOf { tx -> tx.amount } }

    val chartColors = listOf(
        EmeraldGreen, Color(0xFF38BDF8), Color(0xFFF59E0B),
        Color(0xFFA855F7), Color(0xFFF43F5E), Color(0xFFEC4899), Color(0xFF14B8A6)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Spending Analytics", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(190.dp)) {
                        Canvas(modifier = Modifier.size(170.dp)) {
                            var startAngle = -90f
                            if (byCategory.isEmpty()) {
                                drawArc(
                                    color = SlateGray.copy(alpha = 0.2f),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = 34f)
                                )
                            } else {
                                byCategory.forEachIndexed { idx, entry ->
                                    val sweep = ((entry.value / totalSpend) * 360f).toFloat()
                                    drawArc(
                                        color = chartColors[idx % chartColors.size],
                                        startAngle = startAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        style = Stroke(width = 34f, cap = StrokeCap.Round)
                                    )
                                    startAngle += sweep
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Total Spend", color = SlateGray, fontSize = 12.sp)
                            Text("₹${String.format("%,.0f", expenses.sumOf { it.amount })}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            Text("Spend by Category", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        items(byCategory) { entry ->
            val pct = ((entry.value / totalSpend) * 100).toInt()
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(entry.key, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("₹${String.format("%,.2f", entry.value)} ($pct%)", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        item {
            Text("Spend by Bank Account", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        items(byAccount.entries.toList()) { entry ->
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(entry.key, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("₹${String.format("%,.2f", entry.value)}", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
fun BudgetScreen(
    transactions: List<TransactionEntity>,
    budgets: List<BudgetEntity>,
    baseBalances: Map<String, Double>,
    onUpdateBalance: (String, Double) -> Unit,
    vm: MainViewModel
) {
    var repayCreditCardName by remember { mutableStateOf<String?>(null) }
    var editingBudgetItem by remember { mutableStateOf<BudgetEntity?>(null) }
    var editingBalanceForAccount by remember { mutableStateOf<String?>(null) }

    editingBalanceForAccount?.let { accName ->
        EditCurrentBalanceDialog(
            initialAccount = accName,
            transactions = transactions,
            baseBalances = baseBalances,
            onSaveBalance = onUpdateBalance,
            onDismiss = { editingBalanceForAccount = null }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Accounts & Budgets", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Tap 'Bal ✎' to set your current bank balance, or tap any limit to edit", color = SlateGray, fontSize = 12.sp)
        }

        items(CREDIT_CARDS_ONLY) { cardName ->
            val cardSpent = transactions.filter { it.bankName == cardName && it.type == "EXPENSE" }.sumOf { it.amount }
            val cardRepaid = transactions.filter { it.bankName == cardName && it.type == "INCOME" }.sumOf { it.amount }
            val cardOutstanding = (cardSpent - cardRepaid).coerceAtLeast(0.0)
            val cardBg = if (cardName.contains("3008")) Color(0xFF1E2235) else Color(0xFF2E1A29)
            val cardAccent = if (cardName.contains("3008")) Color(0xFF38BDF8) else Color(0xFFF472B6)

            Card(
                colors = CardDefaults.cardColors(containerColor = cardBg),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(cardName, color = cardAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Total Spent: ₹${String.format("%,.2f", cardSpent)}", color = SlateGray, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Outstanding Due: ₹${String.format("%,.2f", cardOutstanding)}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { repayCreditCardName = cardName },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay $cardName Bill", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Text("Bank Account Balances & Monthly Limits", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        items(BANK_ACCOUNTS_ONLY) { accName ->
            val baseBal = baseBalances[accName] ?: 0.0
            val accIncome = transactions.filter { it.bankName == accName && it.type == "INCOME" }.sumOf { it.amount }
            val accExpense = transactions.filter { it.bankName == accName && it.type == "EXPENSE" }.sumOf { it.amount }
            val accBalance = baseBal + accIncome - accExpense
            val accBudgetObj = budgets.find { it.category == accName } ?: BudgetEntity(accName, 20000.0)
            val progress = (accExpense / accBudgetObj.monthlyLimit).toFloat().coerceIn(0f, 1f)

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(accName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Surface(
                            color = EmeraldDark,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { editingBalanceForAccount = accName }
                        ) {
                            Text(
                                "Bal: ₹${String.format("%,.2f", accBalance)} ✎",
                                color = EmeraldGreen,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingBudgetItem = accBudgetObj },
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("In: +₹${accIncome.toInt()}  |  Out: -₹${accExpense.toInt()}", color = SlateGray, fontSize = 12.sp)
                        Text("Spend Limit: ₹${accBudgetObj.monthlyLimit.toInt()} ✎", color = SlateGray, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = if (progress >= 0.8f) DangerRed else EmeraldGreen,
                        trackColor = DarkBg,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        item {
            Text("Category Monthly Budgets", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        val categoryBudgets = budgets.filter { it.category !in USER_ACCOUNTS }
        items(categoryBudgets) { budget ->
            val spent = transactions.filter { it.type == "EXPENSE" && it.category.equals(budget.category, true) }.sumOf { it.amount }
            val progress = (spent / budget.monthlyLimit).toFloat().coerceIn(0f, 1f)
            val barColor = if (progress >= 0.8f) DangerRed else EmeraldGreen

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editingBudgetItem = budget }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(budget.category, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("₹${spent.toInt()} / ₹${budget.monthlyLimit.toInt()} ✎", color = SlateGray, fontSize = 13.sp)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = barColor,
                        trackColor = DarkBg,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    editingBudgetItem?.let { bItem ->
        var newLimitText by remember(bItem) { mutableStateOf(bItem.monthlyLimit.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { editingBudgetItem = null },
            containerColor = CardBg,
            title = { Text("Edit Monthly Limit: ${bItem.category}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                CalculatorAmountField(
                    expression = newLimitText,
                    onExpressionChange = { newLimitText = it },
                    label = "Monthly Limit (₹)"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lim = LocalMathEvaluator.evaluate(newLimitText) ?: bItem.monthlyLimit
                        vm.updateBudget(bItem.category, lim)
                        editingBudgetItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black)
                ) {
                    Text("Save Limit", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { editingBudgetItem = null }) {
                    Text("Cancel", color = SlateGray)
                }
            }
        )
    }

    repayCreditCardName?.let { activeCard ->
        val cardSpent = transactions.filter { it.bankName == activeCard && it.type == "EXPENSE" }.sumOf { it.amount }
        val cardRepaid = transactions.filter { it.bankName == activeCard && it.type == "INCOME" }.sumOf { it.amount }
        val cardOutstanding = (cardSpent - cardRepaid).coerceAtLeast(0.0)

        var repayAmount by remember(activeCard) { mutableStateOf(if (cardOutstanding > 0) cardOutstanding.toString() else "") }
        var fromAccount by remember(activeCard) { mutableStateOf(BANK_ACCOUNTS_ONLY.first()) }

        AlertDialog(
            onDismissRequest = { repayCreditCardName = null },
            containerColor = CardBg,
            title = { Text("$activeCard Repayment", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Select which bank account you are paying from:", color = SlateGray, fontSize = 13.sp)
                    BANK_ACCOUNTS_ONLY.forEach { acc ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { fromAccount = acc }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(selected = fromAccount == acc, onClick = { fromAccount = acc })
                            Text(acc, color = Color.White, fontSize = 14.sp)
                        }
                    }
                    CalculatorAmountField(
                        expression = repayAmount,
                        onExpressionChange = { repayAmount = it },
                        label = "Repayment Amount (₹)"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = LocalMathEvaluator.evaluate(repayAmount) ?: 0.0
                        if (amt > 0) {
                            vm.recordCreditCardRepayment(amt, fromAccount, activeCard)
                            repayCreditCardName = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black)
                ) {
                    Text("Confirm Repayment", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { repayCreditCardName = null }) {
                    Text("Cancel", color = SlateGray)
                }
            }
        )
    }
}

@Composable
fun SettingsScreen(
    transactions: List<TransactionEntity>,
    vm: MainViewModel,
    onClearAll: () -> Unit
) {
    val context = LocalContext.current
    val settingsPrefs = remember { context.getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE) }
    var autoApproveSms by remember { mutableStateOf(settingsPrefs.getBoolean("auto_approve_sms", false)) }

    val csvImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            vm.importCsvFromUri(it) { imported, skipped ->
                val msg = if (skipped > 0) {
                    "Imported $imported transactions ($skipped duplicates skipped)"
                } else {
                    "Imported $imported transactions from CSV backup"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val userSampleMessages = listOf(
        "SB A/c *0007 Credited for Rs:8000.00",
        "Union Bank of India A/c*0007 Dr Rs100.00 on 01-12-26 17:50 by MB 633571154657 Fv.MODAL, Bal Rs116.15",
        "ICICI Bank Acct XX002 debited for Rs 9445.00 on 30-Oct-26",
        "Dear Customer, Acct XX002 is credited with Rs 450.00 on 25-Oct-26 from UPI",
        "Rs. 1,250.00 spent on your ICICI Bank Credit Card XX3008 at Amazon",
        "Rs. 3,015.85 spent on your credit card xx1009 at Flipkart",
        "Rs. 18,000 received in slice A/c xx9448 on 20-Oct-26",
        "Rs.100 wallet cash credited! Enjoy additonal Flat 10% off +10% Cashback* on fresh Meats and Seafood."
    )
    var sampleSms by remember { mutableStateOf(userSampleMessages[0]) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Settings & Tools", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }

        // 1. Notification Access + Auto-Approve vs Approve/Dismiss Mode
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Bank SMS & Notification Auto-Detection (5 Accounts)", color = EmeraldGreen, fontWeight = FontWeight.Bold)
                    Text(
                        "Tracked accounts: Union Bank *0007, ICICI Bank XX002, Slice xx9448, Credit Card xx1009, ICICI Credit Card xx3008. Promotional/wallet cash alerts are blocked automatically.",
                        color = SlateGray,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Notification Access Settings", fontWeight = FontWeight.Bold)
                    }

                    HorizontalDivider(color = CardElevated)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Automatic Save Mode", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (autoApproveSms) "ON: Verified bank alerts save automatically."
                                else "OFF: Show Approve / Dismiss pop-up before saving.",
                                color = SlateGray,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = autoApproveSms,
                            onCheckedChange = { enabled ->
                                autoApproveSms = enabled
                                settingsPrefs.edit().putBoolean("auto_approve_sms", enabled).apply()
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = EmeraldGreen)
                        )
                    }
                }
            }
        }

        // 2. CSV Backup (Export & Import) + Wipe Data
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. CSV Backup (Export / Import) & Data", color = EmeraldGreen, fontWeight = FontWeight.Bold)
                    Text(
                        "Export your transactions as CSV or import a previous CSV backup (duplicates are skipped automatically).",
                        color = SlateGray,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val csvHeader = "Date_Time,Account,Type,Category,Mode,Amount,Note
"
                                val csvRows = transactions.joinToString("
") {
                                    "${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it.timestamp))},${it.bankName},${it.type},${it.category},${it.paymentMode},${it.amount},"${it.merchantOrNote.replace(""", """")}""
                                }
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_SUBJECT, "Money Manager Statement")
                                    putExtra(Intent.EXTRA_TEXT, csvHeader + csvRows)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Export CSV Statement"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldDark, contentColor = Color.White),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Export CSV", fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                csvImportLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain", "*/*"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Import CSV", fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = onClearAll,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Wipe All Data", color = DangerRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 3. Test Bank Messages & Spam Filter
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBg),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("3. Test Bank Messages & Spam Filter", color = EmeraldGreen, fontWeight = FontWeight.Bold)
                    userSampleMessages.forEach { msg ->
                        Surface(
                            color = DarkBg,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { sampleSms = msg }
                        ) {
                            Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                        }
                    }

                    OutlinedTextField(
                        value = sampleSms,
                        onValueChange = { sampleSms = it },
                        label = { Text("Selected SMS") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            vm.simulateBankSms(sampleSms) { feedback ->
                                Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Test Parser Now", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
fun QuickAddTransactionSheet(
    initialCategory: String = "Food & Dining",
    onSave: (Double, String, String, String, String, String, String, Long) -> Unit
) {
    var amountExpr by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("EXPENSE") }
    var category by remember {
        mutableStateOf(
            if (initialCategory in LocalCategoryCatalog.allCategories) initialCategory else LocalCategoryCatalog.allCategories.first()
        )
    }
    val subCategories = LocalCategoryCatalog.getSubCategories(category)
    var subCategory by remember(category) { mutableStateOf(subCategories.first()) }
    var paymentMode by remember { mutableStateOf("UPI") }
    var selectedAccount by remember { mutableStateOf(USER_ACCOUNTS[0]) }
    var note by remember { mutableStateOf("") }
    var txTimestamp by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val modes = listOf("UPI", "Credit Card", "Cash", "Bank Transfer")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Quick Add Transaction", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(
                selected = type == "EXPENSE",
                onClick = { type = "EXPENSE" },
                label = { Text("Expense") }
            )
            FilterChip(
                selected = type == "INCOME",
                onClick = {
                    type = "INCOME"
                    category = "Income / Credits"
                },
                label = { Text("Income") }
            )
        }

        // Built-in Live Calculator Input Field
        CalculatorAmountField(
            expression = amountExpr,
            onExpressionChange = { amountExpr = it }
        )

        // Interactive Calendar Date & HH:mm Time Picker
        DateTimePickerRow(
            timestampMillis = txTimestamp,
            onTimestampChange = { txTimestamp = it }
        )

        Text("Select Account", color = SlateGray, fontSize = 12.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            USER_ACCOUNTS.forEach { acc ->
                FilterChip(
                    selected = selectedAccount == acc,
                    onClick = {
                        selectedAccount = acc
                        if (acc == "Credit Card xx1009") paymentMode = "Credit Card"
                    },
                    label = { Text(acc, fontSize = 12.sp) }
                )
            }
        }

        Text("Main Category (Swipe for 16 Categories)", color = SlateGray, fontSize = 12.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LocalCategoryCatalog.allCategories.forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat, fontSize = 12.sp) }
                )
            }
        }

        Text("Sub-Category ($category)", color = EmeraldGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            subCategories.forEach { sub ->
                FilterChip(
                    selected = subCategory == sub,
                    onClick = { subCategory = sub },
                    label = { Text(sub, fontSize = 12.sp) }
                )
            }
        }

        Text("Payment Mode", color = SlateGray, fontSize = 12.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            modes.forEach { mode ->
                FilterChip(
                    selected = paymentMode == mode,
                    onClick = { paymentMode = mode },
                    label = { Text(mode, fontSize = 12.sp) }
                )
            }
        }

        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("Merchant / Note (Optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                val amt = LocalMathEvaluator.evaluate(amountExpr) ?: 0.0
                if (amt > 0) {
                    onSave(amt, type, category, subCategory, paymentMode, selectedAccount, note, txTimestamp)
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            val preview = LocalMathEvaluator.evaluate(amountExpr)
            val btnLabel = if (preview != null && preview > 0) {
                "Save Transaction (₹${String.format("%,.2f", preview)})"
            } else {
                "Save Transaction"
            }
            Text(btnLabel, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
