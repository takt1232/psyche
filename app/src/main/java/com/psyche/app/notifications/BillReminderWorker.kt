package com.psyche.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.psyche.app.PsycheApplication
import com.psyche.app.util.RecurringMath
import java.time.LocalDate
import kotlinx.coroutines.flow.first

class BillReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PsycheApplication ?: return Result.success()
        return runCatching {
            val snapshot = app.financeRepository.snapshot.first()
            val settings = snapshot.settings
            if (!settings.billRemindersEnabled) return Result.success()
            val due = RecurringMath.summarizeAll(
                payments = snapshot.activeRecurringPayments,
                today = LocalDate.now(),
            ).filter { it.daysUntil <= settings.billReminderDays }
            if (due.isNotEmpty()) {
                BillReminderNotifier.notify(applicationContext, due)
            } else {
                BillReminderNotifier.cancel(applicationContext)
            }
            Result.success()
        }.getOrDefault(Result.success())
    }
}
