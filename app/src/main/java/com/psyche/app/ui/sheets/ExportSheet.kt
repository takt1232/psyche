package com.psyche.app.ui.sheets

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.export.ExportRange
import com.psyche.app.ui.FinanceUiState
import com.psyche.app.ui.FinanceViewModel
import com.psyche.app.ui.components.ChoiceChip
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.PrimaryAction
import com.psyche.app.ui.components.SectionHeading
import com.psyche.app.ui.components.SheetHeader
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.Formats
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Chooses an inclusive date range and hands the generated JSON to the system
 * file picker. The content is always JSON; the suggested name is only a hint.
 */
@Composable
fun ExportSheet(
    viewModel: FinanceViewModel,
    state: FinanceUiState,
    onDismiss: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }

    val earliestLocal = remember(state.snapshot) {
        sequenceOf(
            state.snapshot.entries.minOfOrNull { it.occurredAt },
            state.snapshot.workEntries.minOfOrNull { it.startAt },
            state.snapshot.workPayouts.minOfOrNull { it.paidAt },
        )
            .filterNotNull()
            .minOrNull()
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    }

    // null means "all time" for the start and "today" for the end, so a late
    // database load still resolves to the right defaults.
    var fromDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var toDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var building by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var pendingJson by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val from = fromDay?.let(LocalDate::ofEpochDay) ?: earliestLocal ?: state.today
    val to = toDay?.let(LocalDate::ofEpochDay) ?: state.today
    val range = runCatching { ExportRange(from, to, zone) }.getOrNull()
    val valid = range != null

    val entryCount = remember(state.snapshot, from, to) {
        range?.let { window ->
            state.snapshot.entries.count { window.contains(it.occurredAt) } +
                state.snapshot.workEntries.count { window.contains(it.startAt) } +
                state.snapshot.workPayouts.count { window.contains(it.paidAt) }
        } ?: 0
    }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingJson
        pendingJson = null
        if (uri == null || payload == null) {
            writing = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val failure = runCatching {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("The selected file could not be opened.")
                    stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(payload)
                    }
                }
            }.exceptionOrNull()
            writing = false
            if (failure == null) {
                viewModel.notify("Export saved as JSON")
                onDismiss()
            } else {
                error = failure.message ?: "The export could not be written."
            }
        }
    }

    fun export() {
        if (!valid || building || writing) return
        error = null
        scope.launch {
            building = true
            viewModel.buildExport(from, to)
                .onSuccess { document ->
                    pendingJson = document.json
                    writing = true
                    writeLauncher.launch(document.fileName)
                }
                .onFailure { failure ->
                    error = failure.message ?: "The export could not be built."
                }
            building = false
        }
    }

    fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit) {
        DatePickerDialog(
            context,
            { _, year, month, day -> onPicked(LocalDate.of(year, month + 1, day)) },
            current.year,
            current.monthValue - 1,
            current.dayOfMonth,
        ).show()
    }

    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = "Psyche \u00B7 local export",
            title = "EXPORT DATA",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Dated rows are filtered to this range. Accounts, categories, goals, bills, " +
                "debt terms, one-tap actions, settings, and the revision history are exported " +
                "so the file can be read without missing context.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted,
        )
        Spacer(Modifier.height(16.dp))

        SectionHeading(title = "Presets")
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ChoiceChip(
                label = "All time",
                selected = fromDay == null && toDay == null,
                onClick = {
                    fromDay = null
                    toDay = null
                },
            )
            ChoiceChip(
                label = "This month",
                selected = fromDay == YearMonth.from(state.today).atDay(1).toEpochDay() &&
                    toDay == state.today.toEpochDay(),
                onClick = {
                    fromDay = YearMonth.from(state.today).atDay(1).toEpochDay()
                    toDay = state.today.toEpochDay()
                },
            )
            ChoiceChip(
                label = "Last month",
                selected = run {
                    val last = YearMonth.from(state.today).minusMonths(1)
                    fromDay == last.atDay(1).toEpochDay() && toDay == last.atEndOfMonth().toEpochDay()
                },
                onClick = {
                    val last = YearMonth.from(state.today).minusMonths(1)
                    fromDay = last.atDay(1).toEpochDay()
                    toDay = last.atEndOfMonth().toEpochDay()
                },
            )
            ChoiceChip(
                label = "Last 90 days",
                selected = fromDay == state.today.minusDays(89).toEpochDay() &&
                    toDay == state.today.toEpochDay(),
                onClick = {
                    fromDay = state.today.minusDays(89).toEpochDay()
                    toDay = state.today.toEpochDay()
                },
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionHeading(title = "Custom range")
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RangeField(
                label = "From",
                value = Formats.fullDate(from),
                onClick = {
                    pickDate(from) {
                        fromDay = it.toEpochDay()
                        if (it.isAfter(to)) toDay = it.toEpochDay()
                    }
                },
            )
            RangeField(
                label = "To",
                value = Formats.fullDate(to),
                onClick = {
                    pickDate(to) {
                        toDay = it.toEpochDay()
                        if (it.isBefore(from)) fromDay = it.toEpochDay()
                    }
                },
            )
        }

        Spacer(Modifier.height(14.dp))
        MonoText(
            text = if (!valid) {
                "THE END DATE CANNOT BE BEFORE THE START DATE."
            } else {
                "$entryCount DATED ${if (entryCount == 1) "ROW" else "ROWS"} IN RANGE \u00B7 JSON ONLY"
            },
            color = if (!valid) palette.accentText else palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.sp),
        )

        error?.let { message ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = palette.accentText,
            )
        }

        Spacer(Modifier.height(18.dp))
        PrimaryAction(
            text = when {
                building -> "Building export\u2026"
                writing -> "Choose a file\u2026"
                else -> "Export JSON"
            },
            onClick = ::export,
            enabled = valid && !building && !writing,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        MonoText(
            text = "THE FILE IS PLAIN JSON EVEN IF YOU RENAME IT. NOTHING IS UPLOADED.",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.sp),
        )
    }
}

@Composable
private fun RangeField(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    SectionHeading(title = label)
    Spacer(Modifier.height(4.dp))
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = palette.boardRow,
        border = BorderStroke(1.dp, palette.boardLine),
    ) {
        Text(
            text = value,
            style = PassType.monoData.copy(fontSize = 14.sp),
            color = palette.onGround,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
        )
    }
}
