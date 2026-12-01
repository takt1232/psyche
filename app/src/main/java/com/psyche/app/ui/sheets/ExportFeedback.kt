package com.psyche.app.ui.sheets

import java.util.Locale

/** Human-readable messages for the local JSON export flow. */
internal object ExportFeedback {

    fun savedMessage(fileName: String, bytes: Int, rows: Int): String {
        val file = fileName.takeIf { it.isNotBlank() } ?: "export.json"
        val rowLabel = if (rows == 1) "1 row" else "$rows rows"
        return "Export saved \u00B7 $file \u00B7 ${sizeLabel(bytes)} \u00B7 $rowLabel"
    }

    fun cancelledMessage(): String = "Export cancelled \u2014 nothing was saved"

    fun failedMessage(reason: String?): String {
        val detail = reason?.trim()?.takeIf { it.isNotEmpty() }
        return if (detail == null) "Export failed" else "Export failed: $detail"
    }

    fun sizeLabel(bytes: Int): String {
        val safe = bytes.coerceAtLeast(0)
        return when {
            safe < 1024 -> "$safe B"
            safe < 1024 * 1024 -> String.format(Locale.US, "%.1f kB", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        }
    }
}
