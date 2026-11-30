package com.linkstreamz.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Asks which mirror to download a highlight from.
 *
 * A highlight can carry several servers; picking one here is what keeps the
 * downloaded file reproducible instead of silently taking whatever mirror
 * happens to be recommended.
 */
@Composable
fun HighlightServerPickerDialog(
    servers: List<StreamServer>,
    onDismiss: () -> Unit,
    onPick: (StreamServer) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LsColor.Card,
        title = {
            Text(
                "Choose a server",
                color = LsColor.Text,
                fontFamily = BodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "This highlight is available on more than one server.",
                    color = LsColor.TextDim,
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                )
                servers.forEachIndexed { index, server ->
                    ServerRow(
                        label = serverLabel(server, index),
                        quality = server.quality,
                        recommended = server.recommended,
                        onClick = { onPick(server) },
                    )
                }
            }
        },
        confirmButton = {
            AppButton("Cancel", onDismiss, variant = AppButtonVariant.Secondary)
        },
    )
}

/** Falls back to a positional name so every row is tappable and readable. */
internal fun serverLabel(server: StreamServer, index: Int): String =
    server.name.ifBlank { "Server ${index + 1}" }

@Composable
private fun ServerRow(
    label: String,
    quality: String?,
    recommended: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LsColor.Surface)
            .border(
                1.dp,
                LsColor.Accent.copy(alpha = if (recommended) 0.55f else 0.16f),
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Icon(
            Icons.Default.Download,
            contentDescription = null,
            tint = LsColor.Accent,
            modifier = Modifier.size(16.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                label,
                color = LsColor.Text,
                fontFamily = BodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildList {
                quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (recommended) add("RECOMMENDED")
            }.joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = if (recommended) LsColor.Accent else LsColor.TextDim,
                    fontFamily = MonoFont,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
