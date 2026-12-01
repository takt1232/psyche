package com.psyche.app.ui.sheets

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExportFeedbackTest {

    @Test
    fun `saved message names the file, size, and rows`() {
        assertThat(
            ExportFeedback.savedMessage(
                fileName = "psyche-export-2026-01-01-to-2026-01-31.json",
                bytes = 1_258_291,
                rows = 214,
            ),
        ).isEqualTo(
            "Export saved \u00B7 psyche-export-2026-01-01-to-2026-01-31.json \u00B7 1.2 MB \u00B7 214 rows",
        )
    }

    @Test
    fun `saved message uses singular row`() {
        assertThat(ExportFeedback.savedMessage("export.json", 512, 1))
            .isEqualTo("Export saved \u00B7 export.json \u00B7 512 B \u00B7 1 row")
    }

    @Test
    fun `size label covers bytes, kilobytes, and megabytes`() {
        assertThat(ExportFeedback.sizeLabel(0)).isEqualTo("0 B")
        assertThat(ExportFeedback.sizeLabel(1023)).isEqualTo("1023 B")
        assertThat(ExportFeedback.sizeLabel(1024)).isEqualTo("1.0 kB")
        assertThat(ExportFeedback.sizeLabel(1_048_576)).isEqualTo("1.0 MB")
    }

    @Test
    fun `failed message includes a reason when present`() {
        assertThat(ExportFeedback.failedMessage("disk full")).isEqualTo("Export failed: disk full")
        assertThat(ExportFeedback.failedMessage("  ")).isEqualTo("Export failed")
        assertThat(ExportFeedback.failedMessage(null)).isEqualTo("Export failed")
    }

    @Test
    fun `cancelled message says nothing was saved`() {
        assertThat(ExportFeedback.cancelledMessage())
            .isEqualTo("Export cancelled \u2014 nothing was saved")
    }
}
