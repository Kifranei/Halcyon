package com.ella.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Sheet header delegates to GlassBottomSheet's slots so the close/save buttons ride the
 * same scroll-linked glass treatment as the Miuix demo (bare at rest, glass circles +
 * progressive blur once content scrolls under the header).
 */
@Composable
fun SettingsEditSheet(
    show: Boolean,
    title: String,
    subtitle: String? = null,
    saveEnabled: Boolean = true,
    closeEnabled: Boolean = true,
    onDismissRequest: () -> Unit,
    onSave: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!show) return
    EllaMiuixBottomSheet(
        show = true,
        title = title,
        enableNestedScroll = false,
        onDismissRequest = { if (closeEnabled) onDismissRequest() },
        startAction = {
            GlassIconButton(onClick = { if (closeEnabled) onDismissRequest() }) {
                Icon(EllaIcons.Close, stringResource(R.string.common_cancel),
                    Modifier.size(24.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
        },
        endAction = {
            GlassIconButton(onClick = { if (saveEnabled) onSave() }) {
                Icon(EllaIcons.Ok, stringResource(R.string.common_save), Modifier.size(24.dp),
                    tint = MiuixTheme.colorScheme.primary.copy(alpha = if (saveEnabled) 1f else .35f))
            }
        },
        headerBottomContent = {
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false)) { content() }
        }
    }
}
