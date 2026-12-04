package com.fintech.moneymanager.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.fintech.moneymanager.data.AppDatabase
import com.fintech.moneymanager.data.CategoryCatalog
import com.fintech.moneymanager.data.TransactionEntity
import com.fintech.moneymanager.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BankSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages[0].originatingAddress ?: "Bank"
        val fullBody = messages.joinToString(separator = "") { it.messageBody ?: "" }

        val parsed = BankSmsParser.parse(sender, fullBody) ?: return

        val settingsPrefs = context.getSharedPreferences("money_manager_settings", Context.MODE_PRIVATE)
        val autoApprove = settingsPrefs.getBoolean("auto_approve_sms", false)
        val (autoCat, autoSub) = CategoryCatalog.autoDetectCategory(fullBody, parsed.type)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val entity = TransactionEntity(
                    amount = parsed.amount,
                    type = parsed.type,
                    category = autoCat,
                    subCategory = autoSub,
                    paymentMode = parsed.paymentMode,
                    merchantOrNote = if (autoApprove) "[$autoSub] ${parsed.merchant}" else parsed.merchant,
                    bankName = parsed.bankName,
                    isPendingApproval = !autoApprove,
                    rawSms = fullBody
                )
                db.appDao().insertTransaction(entity)

                NotificationHelper.sendSmsDetectedNotification(
                    context = context,
                    amount = parsed.amount,
                    type = parsed.type,
                    merchant = parsed.merchant,
                    bank = parsed.bankName,
                    autoApproved = autoApprove
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
