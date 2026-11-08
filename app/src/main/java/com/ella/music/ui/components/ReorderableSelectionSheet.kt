package com.ella.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.ui.playlist.ImmediateOrLongPressDragGestureDetector
import sh.calvin.reorderable.ReorderableItem
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.interaction.MutableInteractionSource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

data class ReorderableSelectionItem(
    val id: String,
    val title: String,
    val summary: String? = null,
    val enabled: Boolean = true
)

@Composable
fun XiaomiCircleCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val uncheckedColor = if (isDark) Color(0x28FFFFFF) else Color(0x18000000)
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (checked) MiuixTheme.colorScheme.primary else uncheckedColor)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = EllaIcons.Ok,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun ReorderableSelectionSheet(
    show: Boolean,
    title: String,
    subtitle: String? = stringResource(R.string.custom_sort_or_hide_summary),
    items: List<ReorderableSelectionItem>,
    defaultItems: List<ReorderableSelectionItem>? = null,
    maxSelectCount: Int? = null,
    minSelectCount: Int? = null,
    onExceedMaxSelect: (() -> Unit)? = null,
    onDismissRequest: () -> Unit,
    onSave: (List<ReorderableSelectionItem>) -> Unit,
    onReset: (() -> Unit)? = null,
    footerContent: (@Composable (List<ReorderableSelectionItem>) -> Unit)? = null
) {
    if (!show) return

    // Local draft. Only adopt a new `items` list when its content actually changed —
    // keyed-state on the list instance would wipe edits whenever the caller's flow
    // ("" then the stored value) re-emits an equal-content list mid-edit.
    var lastSeenItems by remember { mutableStateOf(items) }
    var localItems by remember { mutableStateOf(items) }
    LaunchedEffect(items, show) {
        if (show && items != lastSeenItems) {
            lastSeenItems = items
            localItems = items
        }
    }
    val cardColor = MiuixTheme.colorScheme.surfaceContainer
    val listState = rememberLazyListState()
    val reorderState = rememberEllaReorderableLazyListState(listState) { from, to ->
        if (from.index in localItems.indices && to.index in localItems.indices && from.index != to.index) {
            localItems = localItems.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }
    }

    fun toggleItem(id: String) {
        val item = localItems.firstOrNull { it.id == id } ?: return
        if (!item.enabled && maxSelectCount != null && localItems.count { it.enabled } >= maxSelectCount) {
            onExceedMaxSelect?.invoke()
        } else if (item.enabled && minSelectCount != null && localItems.count { it.enabled } <= minSelectCount) {
            return
        } else {
            localItems = localItems.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        }
    }

    fun applySelection(requested: Set<String>) {
        if (minSelectCount != null && requested.size < minSelectCount) return
        val allowed = if (maxSelectCount == null) requested else requested.take(maxSelectCount.coerceAtLeast(0)).toSet()
        localItems = localItems.map { it.copy(enabled = it.id in allowed) }
    }

    EllaMiuixBottomSheet(
        show = show,
        title = title,
        enableNestedScroll = false,
        onDismissRequest = onDismissRequest,
        // Header slots give the buttons the demo's scroll-linked glass circles + blur band.
        startAction = {
            GlassIconButton(onClick = onDismissRequest) {
                Icon(
                    imageVector = EllaIcons.Close,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        endAction = {
            GlassIconButton(
                onClick = {
                    onSave(localItems)
                    onDismissRequest()
                }
            ) {
                Icon(
                    imageVector = EllaIcons.Ok,
                    contentDescription = stringResource(R.string.common_save),
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        headerBottomContent = {
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        ) {

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                InvertSelectionButton({
                    val selected = localItems.filter { it.enabled }.mapTo(linkedSetOf()) { it.id }
                    val inverted = invertedSelection(localItems.map { it.id }, selected, maxSelectCount)
                    if (minSelectCount == null || inverted.size >= minSelectCount) {
                        localItems = localItems.map { it.copy(enabled = it.id in inverted) }
                    }
                })
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .dragSelectList(listState, true, remember(localItems) { localItems.map { it.id } },
                        localItems.filter { it.enabled }.mapTo(linkedSetOf()) { it.id },
                        onSelectionChange = ::applySelection,
                        onToggle = ::toggleItem, excludedStartWidth = 64.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(localItems, key = { it.id }) { item ->
                    ReorderableItem(state = reorderState, key = item.id) { isDragging ->
                        ReorderableSelectionCard(
                            item = item,
                            isDragging = isDragging,
                            cardColor = cardColor,
                            dragHandleModifier = Modifier.draggableHandle(dragGestureDetector = ImmediateOrLongPressDragGestureDetector),
                            onToggle = { toggleItem(item.id) }
                        )
                    }
                }

                if (defaultItems != null || onReset != null) {
                    item(key = "restore-default-order") {
                        Column {
                            Spacer(modifier = Modifier.height(2.dp))
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (defaultItems != null) localItems = defaultItems
                                        onReset?.invoke()
                                    },
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                colors = GlassCardDefaults.colors()
                            ) {
                                Text(
                                    text = stringResource(R.string.common_restore),
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (footerContent != null) {
                    item(key = "footer-content") {
                        footerContent(localItems)
                    }
                }

                item(key = "bottom-spacing") {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun ReorderableSelectionCard(
    item: ReorderableSelectionItem,
    isDragging: Boolean,
    cardColor: Color,
    dragHandleModifier: Modifier,
    onToggle: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        colors = GlassCardDefaults.colors()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = dragHandleModifier.size(32.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "☰",
                    fontSize = 18.sp,
                    color = if (isDragging) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggle
                    )
            ) {
                Text(
                    text = item.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface
                )
                if (!item.summary.isNullOrBlank()) {
                    Text(
                        text = item.summary,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            XiaomiCircleCheckbox(
                checked = item.enabled,
                onCheckedChange = { onToggle() }
            )
        }
    }
}
