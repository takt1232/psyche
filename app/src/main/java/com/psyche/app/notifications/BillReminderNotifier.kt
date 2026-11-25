package com.psyche.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.psyche.app.MainActivity
import com.psyche.app.R
import com.psyche.app.util.BillStatus
import com.psyche.app.util.Money
import com.psyche.app.util.RecurringSummary

object BillReminderNotifier {
    private const val CHANNEL_ID = "bills_due"
    private const val NOTIFICATION_ID = 4_201

    fun notify(context: Context, due: List<RecurringSummary>) {
        if (due.isEmpty()) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val overdue = due.count { it.status == BillStatus.OVERDUE }
        val total = due.sumOf { it.payment.amountCents }
        val title = if (overdue > 0) {
            "Bills due \u00B7 $overdue overdue"
        } else {
            "Bills due"
        }
        val summary = "${due.size} ${if (due.size == 1) "bill" else "bills"} \u00B7 " +
            Money.formatPeso(total)
        val lines = due.take(6).joinToString("\n") { item ->
            "${item.payment.name} \u00B7 ${Money.formatPeso(item.payment.amountCents)} \u00B7 ${item.dueLabel}"
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_TAB, "BILLS")
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bills)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n$lines"))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Bills due",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Local reminders for recurring bills. No network is used."
        }
        manager.createNotificationChannel(channel)
    }
}
