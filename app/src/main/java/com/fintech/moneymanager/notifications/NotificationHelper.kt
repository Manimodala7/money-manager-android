package com.fintech.moneymanager.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.fintech.moneymanager.MainActivity

object NotificationHelper {
    private const val CHANNEL_SMS_ID = "bank_sms_auto_detect"
    private const val CHANNEL_BUDGET_ID = "budget_and_daily_alerts"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val smsChannel = NotificationChannel(
                CHANNEL_SMS_ID,
                "Auto-Detected Bank Transactions",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant alerts when a bank SMS transaction is detected"
            }

            val budgetChannel = NotificationChannel(
                CHANNEL_BUDGET_ID,
                "Budget & Daily Balance Summary",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Daily 11:30 PM balance summary and monthly budget warnings"
            }

            manager.createNotificationChannel(smsChannel)
            manager.createNotificationChannel(budgetChannel)
        }
    }

    fun sendSmsDetectedNotification(
        context: Context,
        amount: Double,
        type: String,
        merchant: String,
        bank: String,
        autoApproved: Boolean = false
    ) {
        createChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actionWord = if (type == "EXPENSE") "Debit" else "Credit"
        val title = if (autoApproved) {
            "Auto-Saved $actionWord: ₹${String.format("%,.2f", amount)}"
        } else {
            "Approve $actionWord: ₹${String.format("%,.2f", amount)}"
        }
        val body = if (autoApproved) {
            "$actionWord of ₹${String.format("%,.2f", amount)} at $merchant ($bank) added automatically."
        } else {
            "$actionWord of ₹${String.format("%,.2f", amount)} at $merchant ($bank). Tap to approve or dismiss!"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_SMS_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(System.currentTimeMillis().toInt(), notification)
    }

    fun sendDailyBalanceSummaryNotification(
        context: Context,
        previousDayBalance: Double,
        currentDayBalance: Double,
        todaySpend: Double,
        todayIncome: Double
    ) {
        createChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1130,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = "Prev Day Balance: ₹${String.format("%,.2f", previousDayBalance)}\n" +
            "Current Balance: ₹${String.format("%,.2f", currentDayBalance)}\n" +
            "Today Spent: ₹${String.format("%,.2f", todaySpend)} | Credited: +₹${String.format("%,.2f", todayIncome)}"

        val notification = NotificationCompat.Builder(context, CHANNEL_BUDGET_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Daily Balance Wrap-Up (11:30 PM)")
            .setContentText("Prev: ₹${String.format("%,.0f", previousDayBalance)} → Now: ₹${String.format("%,.0f", currentDayBalance)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(8888, notification)
    }

    fun sendBudgetWarning(context: Context, category: String, spent: Double, limit: Double) {
        createChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pct = ((spent / limit) * 100).toInt()

        val notification = NotificationCompat.Builder(context, CHANNEL_BUDGET_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Budget Alert: $category ($pct% used)")
            .setContentText("You have spent ₹${spent.toInt()} out of your ₹${limit.toInt()} monthly budget.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        manager.notify(category.hashCode(), notification)
    }
}
