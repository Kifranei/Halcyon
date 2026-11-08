package com.ella.music.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ella.music.R
import com.ella.music.ui.listmodel.SortDirection
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text

internal data class SortDropdownItem(
    val text: String,
    val selected: Boolean,
    val summary: String? = null,
    val onClick: () -> Unit,
    val onReshuffle: (() -> Unit)? = null,
    val direction: SortDirection? = null,
    val onSelectAscending: (() -> Unit)? = null,
    val onSelectDescending: (() -> Unit)? = null,
    /**
     * 选中条目再次点击时是否切换方向。#836 跟随模式下「随机 · 升序」要求点击仅关闭菜单、
     * 维持原顺序，此时传 false——方向只能通过升降序按钮切换。
     */
    val togglesDirectionOnRowClick: Boolean = true
)

internal data class DirectionalSortField<T>(
    val field: T,
    val text: String,
    val defaultDirection: SortDirection = SortDirection.Ascending,
    val supportsAscending: Boolean = true,
    val supportsDescending: Boolean = true
)

/**
 * Adapts screens which still persist their sort selection as an enum with separate ascending and
 * descending entries. Keeping that persisted representation avoids a settings migration, while
 * presenting every such pair as one Miuix row with the direction controls on the right.
 */
internal data class DirectionalSortModeField<M>(
    val text: String,
    val ascendingMode: M? = null,
    val descendingMode: M? = null
)

internal fun <T> directionalSortDropdownItems(
    fields: List<DirectionalSortField<T>>,
    selectedField: T,
    selectedDirection: SortDirection,
    ascendingSummary: String,
    descendingSummary: String,
    onSelect: (field: T, direction: SortDirection) -> Unit
): List<SortDropdownItem> =
    fields.map { option ->
        val selected = option.field == selectedField
        SortDropdownItem(
            text = option.text,
            selected = selected,
            summary = if (selected) {
                if (selectedDirection == SortDirection.Descending) descendingSummary else ascendingSummary
            } else {
                null
            },
            direction = if (selected) selectedDirection else option.defaultDirection,
            onSelectAscending = option.supportsAscending.takeIf { it }?.let {
                { onSelect(option.field, SortDirection.Ascending) }
            },
            onSelectDescending = option.supportsDescending.takeIf { it }?.let {
                { onSelect(option.field, SortDirection.Descending) }
            },
            onClick = {
                onSelect(option.field, if (selected) selectedDirection else option.defaultDirection)
            }
        )
    }

internal fun <M> directionalSortModeDropdownItems(
    fields: List<DirectionalSortModeField<M>>,
    selectedMode: M,
    onSelect: (M) -> Unit
): List<SortDropdownItem> =
    fields.mapNotNull { option ->
        val ascendingMode = option.ascendingMode
        val descendingMode = option.descendingMode
        if (ascendingMode == null && descendingMode == null) return@mapNotNull null
        val selectedDirection = when (selectedMode) {
            descendingMode -> SortDirection.Descending
            else -> SortDirection.Ascending
        }
        val selected = selectedMode == ascendingMode || selectedMode == descendingMode
        val defaultMode = ascendingMode ?: descendingMode!!
        SortDropdownItem(
            text = option.text,
            selected = selected,
            direction = if (selected) selectedDirection else {
                if (ascendingMode != null) SortDirection.Ascending else SortDirection.Descending
            },
            onSelectAscending = ascendingMode?.let { mode -> { onSelect(mode) } },
            onSelectDescending = descendingMode?.let { mode -> { onSelect(mode) } },
            onClick = { onSelect(if (selected) selectedMode else defaultMode) }
        )
    }

@Composable
internal fun randomSortDropdownItem(
    selected: Boolean,
    onSelect: () -> Unit
): SortDropdownItem {
    val randomText = stringResource(R.string.common_sort_random)
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val sortMenuStyle by settingsManager.sortMenuStyle.collectAsState(initial = SettingsManager.SORT_MENU_STYLE_DROPDOWN)
    val followPlayback by settingsManager.randomSortFollowsPlayback.collectAsState(initial = false)
    val scope = rememberCoroutineScope()

    // #836 跟随模式：随机条目变成普通方向字段——升序=队列顺序、降序=队列逆序，
    // BottomSheet 显示升降序按钮（替代「重新随机」），点击已选中条目仅关闭菜单。
    if (followPlayback) {
        return SortDropdownItem(
            text = randomText,
            selected = selected,
            direction = if (com.ella.music.ui.LibrarySortUiState.randomSortDescending) {
                SortDirection.Descending
            } else {
                SortDirection.Ascending
            },
            togglesDirectionOnRowClick = false,
            onSelectAscending = {
                com.ella.music.ui.LibrarySortUiState.updateRandomSortDescending(false)
                if (!selected) onSelect()
            },
            onSelectDescending = {
                com.ella.music.ui.LibrarySortUiState.updateRandomSortDescending(true)
                if (!selected) onSelect()
            },
            onClick = { if (!selected) onSelect() }
        )
    }
    fun reshuffle() {
        val seed = com.ella.music.ui.LibrarySortUiState.reshuffleRandomSort()
        scope.launch { settingsManager.setRandomSortSeed(seed) }
    }
    return SortDropdownItem(
        text = randomText,
        selected = selected,
        summary = null,
        onClick = {
            if (sortMenuStyle == SettingsManager.SORT_MENU_STYLE_BOTTOM_SHEET) {
                // BottomSheet:
                // ① 从「随机」排序切换到其他排序，再切回「随机」，沿用切换前已生成的歌曲列表顺序。
                if (!selected) {
                    onSelect()
                }
            } else {
                // Miuix 下拉:
                // 回退 #633，每次点击随机排序条目均触发重新洗牌并选中
                reshuffle()
                onSelect()
            }
        },
        onReshuffle = {
            // ② 点击随机条目内的「重新随机」按钮，才执行重新洗牌。
            reshuffle()
            if (!selected) onSelect()
        }.takeIf { sortMenuStyle == SettingsManager.SORT_MENU_STYLE_BOTTOM_SHEET }
    )
}

@Composable
internal fun SortDropdownMenu(
    items: List<SortDropdownItem>,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    contentDescription: String = stringResource(R.string.common_sort)
) {
    if (items.isEmpty()) return
    var menuVisible by remember { mutableStateOf(false) }
    val view = LocalView.current
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val sortMenuStyle by settingsManager.sortMenuStyle.collectAsState(initial = SettingsManager.SORT_MENU_STYLE_DROPDOWN)

    // The icon morphs into the opened panel (GlassIconDropdownMenu), matching the miuix demo's
    // top-bar menus; the anchor modifiers report the button's circle and icon to the morph.
    val sortAnchor = rememberGlassPopupAnchor()
    val maxDropdownHeight = rememberDropdownMaxHeight()
    val ascendingLabel = stringResource(R.string.common_sort_ascending)
    val descendingLabel = stringResource(R.string.common_sort_descending)
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .glassPopupAnchor(anchor = sortAnchor, cornerRadius = 24.dp, floating = true)
                .clip(CircleShape)
                .clickable {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    menuVisible = true
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = EllaIcons.Sort,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(24.dp).glassPopupAnchorContent(sortAnchor)
            )
        }
        if (sortMenuStyle == SettingsManager.SORT_MENU_STYLE_BOTTOM_SHEET) {
            SortBottomSheet(
                show = menuVisible,
                items = items,
                onDismissRequest = { menuVisible = false }
            )
        } else {
            EllaIconDropdownMenu(
                show = menuVisible,
                onDismissRequest = { menuVisible = false },
                anchor = sortAnchor,
                anchorContent = {
                    Icon(
                        imageVector = EllaIcons.Sort,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(24.dp)
                    )
                },
                // collapseOnSelection stays false: item onClick decides dismissal so toggling
                // a selected field's direction keeps the panel open for the in-place flip.
                collapseOnSelection = false,
                maxHeight = maxDropdownHeight,
                entries = listOf(
                    DropdownEntry(
                        items = items.map { item ->
                            val hasDirectionChoices =
                                item.onSelectAscending != null || item.onSelectDescending != null
                            DropdownItem(
                                text = item.text,
                                summary = when {
                                    hasDirectionChoices ->
                                        if (item.direction == SortDirection.Descending) descendingLabel
                                        else ascendingLabel
                                    else -> item.summary
                                },
                                selected = item.selected,
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    val togglingSelectedField = item.selected &&
                                        item.togglesDirectionOnRowClick &&
                                        item.onSelectAscending != null &&
                                        item.onSelectDescending != null
                                    if (togglingSelectedField) {
                                        if (item.direction == SortDirection.Descending) {
                                            item.onSelectAscending()
                                        } else {
                                            item.onSelectDescending()
                                        }
                                    } else {
                                        item.onClick()
                                        menuVisible = false
                                    }
                                }
                            )
                        }
                    )
                ),
            )
        }
    }
}

/**
 * Keep the Miuix popup inside the current window while allowing the complete sort/rating list
 * to be measured on tall phones and tablets. The old fixed 360dp cap clipped the last options
 * (#636), especially when the popup was opened from the library toolbar.
 */
@Composable
internal fun rememberDropdownMaxHeight(): androidx.compose.ui.unit.Dp {
    val configuration = LocalConfiguration.current
    return (configuration.screenHeightDp * 0.96f)
        .coerceAtLeast(560f)
        .dp
}

@Composable
private fun SortDirectionPill(
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val bg = if (active) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val fg = if (active) {
        MiuixTheme.colorScheme.onPrimary
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    }
    val view = LocalView.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            })
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = fg
        )
    }
}

@Composable
private fun SortBottomSheet(
    show: Boolean,
    items: List<SortDropdownItem>,
    onDismissRequest: () -> Unit
) {
    val view = LocalView.current
    val ascendingLabel = stringResource(R.string.common_sort_ascending)
    val descendingLabel = stringResource(R.string.common_sort_descending)
    val resortLabel = stringResource(R.string.common_sort_random_resort)
    EllaMiuixBottomSheet(
        show = show,
        title = stringResource(R.string.common_sort),
        onDismissRequest = onDismissRequest
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items.forEach { item ->
                val hasDirectionChoices = item.onSelectAscending != null || item.onSelectDescending != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            val togglingSelectedField = item.selected &&
                                item.togglesDirectionOnRowClick &&
                                item.onSelectAscending != null &&
                                item.onSelectDescending != null
                            if (togglingSelectedField) {
                                if (item.direction == SortDirection.Descending) {
                                    item.onSelectAscending.invoke()
                                } else {
                                    item.onSelectDescending.invoke()
                                }
                            } else {
                                item.onClick()
                            }
                            onDismissRequest()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = item.text,
                        fontSize = 16.sp,
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (item.selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasDirectionChoices) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SortDirectionPill(
                                text = ascendingLabel,
                                active = item.selected && item.direction != SortDirection.Descending,
                                onClick = {
                                    item.onSelectAscending?.invoke() ?: item.onClick()
                                    onDismissRequest()
                                }
                            )
                            SortDirectionPill(
                                text = descendingLabel,
                                active = item.selected && item.direction == SortDirection.Descending,
                                onClick = {
                                    item.onSelectDescending?.invoke() ?: item.onClick()
                                    onDismissRequest()
                                }
                            )
                        }
                    } else {
                        if (item.onReshuffle != null) {
                            Text(
                                text = resortLabel,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        item.onReshuffle.invoke()
                                        onDismissRequest()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        } else if (!item.summary.isNullOrBlank()) {
                            Text(
                                text = item.summary,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        if (item.selected) {
                            Icon(
                                imageVector = EllaIcons.Ok,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SortDropdownMenuContent(
    items: List<SortDropdownItem>,
    content: @Composable () -> Unit
) {
    if (items.isEmpty()) {
        content()
        return
    }
    var menuVisible by remember { mutableStateOf(false) }
    val view = LocalView.current
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val sortMenuStyle by settingsManager.sortMenuStyle.collectAsState(initial = SettingsManager.SORT_MENU_STYLE_DROPDOWN)

    Box(modifier = Modifier.clickable {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        menuVisible = true
    }) {
        content()
        if (sortMenuStyle == SettingsManager.SORT_MENU_STYLE_BOTTOM_SHEET) {
            SortBottomSheet(
                show = menuVisible,
                items = items,
                onDismissRequest = { menuVisible = false }
            )
        } else {
            EllaGlassListPopup(
                show = menuVisible,
                maxHeight = rememberDropdownMaxHeight(),
                onDismissRequest = { menuVisible = false }
            ) {
                val ascendingLabel = stringResource(R.string.common_sort_ascending)
                val descendingLabel = stringResource(R.string.common_sort_descending)
                items.forEach { item ->
                    val hasDirectionChoices = item.onSelectAscending != null || item.onSelectDescending != null
                    GlassPopupItem(
                        text = item.text,
                        summary = when {
                            hasDirectionChoices ->
                                if (item.direction == SortDirection.Descending) descendingLabel else ascendingLabel
                            else -> item.summary
                        },
                        selected = item.selected,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            val togglingSelectedField = item.selected &&
                                item.onSelectAscending != null &&
                                item.onSelectDescending != null
                            if (togglingSelectedField) {
                                if (item.direction == SortDirection.Descending) {
                                    item.onSelectAscending()
                                } else {
                                    item.onSelectDescending()
                                }
                            } else {
                                item.onClick()
                                menuVisible = false
                            }
                        }
                    )
                }
            }
        }
    }
}
