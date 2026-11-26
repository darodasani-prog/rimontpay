package com.example.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

object NotificationHelper {

    const val CHANNEL_TRANSACTIONS = "channel_transactions"
    const val CHANNEL_SECURITY = "channel_security"
    const val CHANNEL_CASHBACK = "channel_cashback"
    const val CHANNEL_SYSTEM = "channel_system"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val txChannel = NotificationChannel(
                CHANNEL_TRANSACTIONS,
                "Transaction Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Immediate alerts for debit, credit, airtime, and bill payments"
                enableVibration(true)
            }

            val secChannel = NotificationChannel(
                CHANNEL_SECURITY,
                "Security & Login",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical alerts for sign-in, PIN resets, and device authorization"
                enableVibration(true)
            }

            val cashChannel = NotificationChannel(
                CHANNEL_CASHBACK,
                "Cashbacks & Rewards",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications for instant 2% cashback credited to your wallet"
            }

            val sysChannel = NotificationChannel(
                CHANNEL_SYSTEM,
                "General Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Service updates, receipts, and maintenance notifications"
            }

            notificationManager.createNotificationChannels(listOf(txChannel, secChannel, cashChannel, sysChannel))
        }
    }

    fun sendSystemNotification(
        context: Context,
        title: String,
        message: String,
        channelId: String = CHANNEL_TRANSACTIONS,
        notificationId: Int = (System.currentTimeMillis() % 100000).toInt()
    ): Boolean {
        createNotificationChannels(context)

        // Check POST_NOTIFICATIONS permission on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }

        return try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(
                    if (channelId == CHANNEL_SECURITY || channelId == CHANNEL_TRANSACTIONS)
                        NotificationCompat.PRIORITY_HIGH
                    else
                        NotificationCompat.PRIORITY_DEFAULT
                )
                .setAutoCancel(true)

            notificationManager.notify(notificationId, builder.build())
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Formats an authentic Nigerian banking SMS debit alert
     */
    fun formatSmsAlert(
        type: String,
        amount: Double,
        balance: Double,
        accountNumber: String,
        recipientOrService: String,
        reference: String,
        token: String? = null
    ): String {
        val maskedAcct = if (accountNumber.length >= 6) {
            "******" + accountNumber.takeLast(4)
        } else {
            accountNumber
        }
        val tokenSection = if (!token.isNullOrBlank()) " Token: $token." else ""
        return "Debit: NGN ${String.format("%,.2f", amount)} | Acct: $maskedAcct | Desc: RimontPay $type-$recipientOrService.$tokenSection Ref: $reference | Avail Bal: NGN ${String.format("%,.2f", balance)}"
    }

    /**
     * Formats a formal transactional email notification summary
     */
    fun formatEmailAlert(
        userEmail: String,
        type: String,
        amount: Double,
        reference: String,
        details: String,
        token: String? = null
    ): String {
        val tokenBlock = if (!token.isNullOrBlank()) " Electricity Token: $token\n" else ""
        return """
            To: $userEmail
            Subject: Transaction Receipt - $reference
            
            Dear RimontPay Customer,
            
            Your $type payment of ₦${String.format("%,.2f", amount)} was successful.
            Details: $details
            $tokenBlock
            Reference: $reference
            Status: SUCCESS
            
            Thank you for choosing RimontPay.
        """.trimIndent()
    }
}
