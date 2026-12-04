package com.fintech.moneymanager.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fintech.moneymanager.BANK_ACCOUNTS_ONLY
import com.fintech.moneymanager.data.AppDatabase
import java.util.Calendar

class DailyReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val dao = AppDatabase.getDatabase(applicationContext).appDao()
        val prefs = applicationContext.getSharedPreferences("money_manager_balances", Context.MODE_PRIVATE)

        val allApproved = dao.getApprovedTransactionsSnapshot()
        val bankTx = allApproved.filter { it.bankName in BANK_ACCOUNTS_ONLY }

        val baseBalanceSum = BANK_ACCOUNTS_ONLY.sumOf { acc ->
            prefs.getFloat("base_$acc", 0f).toDouble()
        }

        val netBankTx = bankTx.filter { it.type == "INCOME" }.sumOf { it.amount } -
            bankTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }
        val currentDayBalance = baseBalanceSum + netBankTx

        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val todayBankTx = bankTx.filter { it.timestamp >= todayStart }
        val todayBankIncome = todayBankTx.filter { it.type == "INCOME" }.sumOf { it.amount }
        val todayBankExpense = todayBankTx.filter { it.type == "EXPENSE" }.sumOf { it.amount }

        val previousDayBalance = currentDayBalance - todayBankIncome + todayBankExpense

        val totalTodaySpend = allApproved
            .filter { it.type == "EXPENSE" && it.timestamp >= todayStart && !it.category.contains("Repayment", true) }
            .sumOf { it.amount }

        NotificationHelper.sendDailyBalanceSummaryNotification(
            context = applicationContext,
            previousDayBalance = previousDayBalance,
            currentDayBalance = currentDayBalance,
            todaySpend = totalTodaySpend,
            todayIncome = todayBankIncome
        )
        return Result.success()
    }
}
