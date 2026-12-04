package com.fintech.moneymanager.sms

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.fintech.moneymanager.data.AppDatabase
import com.fintech.moneymanager.data.CategoryCatalog
import com.fintech.moneymanager.data.TransactionEntity
import com.fintech.moneymanager.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BankNotificationListener : NotificationListenerService() {

    companion object {
        private val recentMessages = mutableMapOf<String, Long>()
        private const val DEDUPE_WINDOW_MS = 15_000L
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val packageName = sbn?.packageName ?: return
        if (packageName == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Bank"
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: return

        val parsed = BankSmsParser.parse(title, text) ?: return

        val dedupeKey = "${parsed.bankName}_${parsed.amount}_${text.trim()}"
        val now = System.currentTimeMillis()
        synchronized(recentMessages) {
            recentMessages.entries.removeIf { now - it.value > DEDUPE_WINDOW_MS }
            if (recentMessages.containsKey(dedupeKey)) return
            recentMessages[dedupeKey] = now
        }

        val settingsPrefs = applicationContext.getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)
        val autoApprove = settingsPrefs.getBoolean("auto_approve_sms", false)
        val (autoCat, autoSub) = CategoryCatalog.autoDetectCategory(text, parsed.type)

        CoroutineScope(Dispatchers.IO).launch {
            val db = AppDatabase.getDatabase(applicationContext)
            db.appDao().insertTransaction(
                TransactionEntity(
                    amount = parsed.amount,
                    type = parsed.type,
                    category = autoCat,
                    subCategory = autoSub,
                    paymentMode = parsed.paymentMode,
                    merchantOrNote = if (autoApprove) "[$autoSub] ${parsed.merchant}" else parsed.merchant,
                    bankName = parsed.bankName,
                    isPendingApproval = !autoApprove,
                    rawSms = text
                )
            )
            NotificationHelper.sendSmsDetectedNotification(
                context = applicationContext,
                amount = parsed.amount,
                type = parsed.type,
                merchant = parsed.merchant,
                bank = parsed.bankName,
                autoApproved = autoApprove
            )
        }
    }
}
