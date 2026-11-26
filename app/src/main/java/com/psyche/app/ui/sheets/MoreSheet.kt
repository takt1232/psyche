package com.psyche.app.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.psyche.app.R
import com.psyche.app.ui.components.MonoText
import com.psyche.app.ui.components.SectionHeading
import com.psyche.app.ui.components.SheetHeader
import com.psyche.app.ui.theme.LocalPsychePalette
import com.psyche.app.ui.theme.PassType
import com.psyche.app.util.Money

@Composable
fun MoreSheet(
    unpaidCents: Long,
    unpaidCount: Int,
    onOpenWork: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPsychePalette.current
    SheetFrame(onDismiss = onDismiss) {
        SheetHeader(
            eyebrow = "Psyche \u00B7 modules",
            title = "MORE",
            onClose = onDismiss,
        )
        Spacer(Modifier.height(18.dp))
        SectionHeading(title = "Your modules")
        Spacer(Modifier.height(8.dp))
        ModuleTile(
            icon = R.drawable.ic_work,
            eyebrow = "WORK LOG",
            title = "DTR",
            body = "Record shifts, derive the hourly rate from your day rate, and receive salary.",
            onClick = onOpenWork,
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = Money.formatPeso(unpaidCents),
                        style = PassType.monoData.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (unpaidCents > 0) palette.accentText else palette.onGround,
                    )
                    Spacer(Modifier.height(2.dp))
                    MonoText(
                        text = if (unpaidCount == 0) "NO UNPAID" else "$unpaidCount UNPAID",
                        color = palette.faint,
                        style = PassType.monoMicro.copy(fontSize = 7.sp),
                    )
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        ModuleTile(
            icon = R.drawable.ic_tune,
            eyebrow = "PREFERENCES",
            title = "Settings",
            body = "Appearance, one-tap actions, reminders, the standard work day, and privacy.",
            onClick = onOpenSettings,
        )
        Spacer(Modifier.height(18.dp))
        MonoText(
            text = "MORE MODULES WILL LIVE HERE AS PSYCHE GROWS.",
            color = palette.faint,
            style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.sp),
        )
    }
}

@Composable
private fun ModuleTile(
    icon: Int,
    eyebrow: String,
    title: String,
    body: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalPsychePalette.current
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.boardRow,
        border = BorderStroke(1.dp, palette.boardLine),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(34.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = palette.accentText,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                MonoText(
                    text = eyebrow,
                    color = palette.faint,
                    style = PassType.monoMicro.copy(fontSize = 7.sp, letterSpacing = 1.1.sp),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = title,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = palette.onGround,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = body,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 2,
                )
            }
            trailing?.invoke()
        }
    }
}
