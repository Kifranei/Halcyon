package com.ella.music.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import com.ella.music.ui.components.topBarScrollReporter
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.LocalBottomDockHeight
import com.ella.music.ui.components.EllaMiuixDialogActions
import top.yukonga.miuix.kmp.basic.TextField
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal object SettingsRememberedValues {
    private val values = mutableMapOf<String, Any?>()

    @Suppress("UNCHECKED_CAST")
    fun <T> read(key: String, fallback: T): T = (values[key] as? T) ?: fallback

    fun <T> write(key: String, value: T) {
        values[key] = value
    }
}

@Composable
internal fun <T> kotlinx.coroutines.flow.Flow<T>.collectCachedAsState(
    key: String,
    initial: T
): androidx.compose.runtime.State<T> {
    val state = collectAsState(initial = SettingsRememberedValues.read(key, initial))
    SettingsRememberedValues.write(key, state.value)
    return state
}

@Composable
internal fun rememberSettingsScrollState(key: String, backdrop: LayerBackdrop? = null): ScrollState {
    // The navigation entry owns this saved state: opening a child preserves the viewport, while
    // popping this page and entering it again creates a fresh state at the top (#161, #473).
    val state = rememberSaveable(key, saver = ScrollState.Saver) { ScrollState(0) }
    // A restored scroll position emits no nested-scroll deltas, so the top-bar reporter would
    // still think the page is at the top after coming back from a child page — feed the real
    // offset whenever it changes instead.
    if (backdrop != null) {
        val reporter = topBarScrollReporter(backdrop)
        LaunchedEffect(reporter) {
            snapshotFlow { state.value }.collect { reporter.reportScrollPosition(it.toFloat()) }
        }
    }
    return state
}

@Composable
internal fun rememberSettingsLazyListState(key: String, backdrop: LayerBackdrop? = null): LazyListState {
    val state = rememberSaveable(key, saver = LazyListState.Saver) { LazyListState(0, 0) }
    if (backdrop != null) {
        val reporter = topBarScrollReporter(backdrop)
        LaunchedEffect(reporter) {
            snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    // Only the 56dp fade threshold matters: once item 0 is gone the bar is
                    // fully revealed, so an index-based sentinel is exact enough.
                    reporter.reportScrollPosition(index * 100_000f + offset)
                }
        }
    }
    return state
}

internal typealias SettingsCardFrosting = com.ella.music.ui.components.SettingsCardFrosting
internal val LocalSettingsCardFrosting get() = com.ella.music.ui.components.LocalSettingsCardFrosting

@Composable
internal fun SettingsCardGroup(
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val frosting = LocalSettingsCardFrosting.current
    val cardModifier = com.ella.music.ui.components.frostedCardModifier(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        cornerRadius = 16.dp,
        frosting = frosting
    )
    val cardColor = if (frosting != null) {
        com.ella.music.ui.components.frostedCardColor(frosting = frosting, defaultAlpha = 0.42f)
    } else {
        com.ella.music.ui.components.ellaOverlayCardColor()
    }
    Card(
        modifier = cardModifier,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = cardColor)
    ) {
        // Search jumps target [SettingsFocusAnchor] so a match lands on the preference
        // itself instead of flashing/scrolling the whole surrounding card (#410).
        if (highlight) {
            SettingsFocusAnchor(active = true, content = content)
        } else {
            content()
        }
    }
}

/**
 * Gives a search result an anchor inside a large settings card or sheet. The selected
 * preference is scrolled into view and flashed, without lighting sibling items.
 */
@Composable
internal fun SettingsFocusAnchor(
    active: Boolean,
    modifier: Modifier = Modifier,
    requestToken: Long? = null,
    content: @Composable () -> Unit
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val highlightColor = if (MiuixTheme.colorScheme.background.luminance() < 0.5f) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.28f)
    } else {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)
    }
    var lit by remember(active) { mutableStateOf(false) }
    val bottomDockHeight = LocalBottomDockHeight.current
    var reserveDockClearance by remember(active, requestToken) { mutableStateOf(active) }
    LaunchedEffect(active, requestToken) {
        if (!active) return@LaunchedEffect
        delay(180)
        bringIntoViewRequester.bringIntoView()
        reserveDockClearance = false
        repeat(2) {
            lit = true
            delay(280)
            lit = false
            delay(180)
        }
        bringIntoViewRequester.bringIntoView()
    }
    Column(
        modifier = modifier
            .background(if (lit) highlightColor else Color.Transparent)
            .bringIntoViewRequester(bringIntoViewRequester)
    ) {
        content()
        if (reserveDockClearance && bottomDockHeight > 0.dp) {
            Spacer(modifier = Modifier.height(bottomDockHeight + 20.dp))
        }
    }
}

@Composable
internal fun SplitSettingTextField(
    label: String,
    value: String,
    summary: String,
    singleLine: Boolean = false,
    isPassword: Boolean = false,
    endAction: @Composable (() -> Unit)? = null,
    onValueChange: (String) -> Unit
) {
    var localValue by remember(label) { mutableStateOf(value) }
    var pendingValue by remember(label) { mutableStateOf<String?>(null) }

    LaunchedEffect(value) {
        if (pendingValue == value) {
            pendingValue = null
            if (localValue != value) localValue = value
        } else if (pendingValue == null && value != localValue) {
            localValue = value
        }
    }

    LaunchedEffect(localValue) {
        if (pendingValue == localValue || localValue == value) return@LaunchedEffect
        delay(360)
        if (localValue != value) {
            pendingValue = localValue
            onValueChange(localValue)
        }
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = localValue,
                onValueChange = {
                    localValue = it
                },
                label = label,
                useLabelAsPlaceholder = false,
                singleLine = singleLine,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.weight(1f)
            )
            endAction?.invoke()
        }
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 4.dp)
            )
        }
    }
}

@Composable
internal fun SettingsIntSliderPreference(
    title: String,
    summary: String,
    value: Int,
    valueRange: IntRange,
    valueText: String,
    enabled: Boolean = true,
    steps: Int = 0,
    showKeyPoints: Boolean = steps > 0,
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
    onValueChange: (Int) -> Unit
) {
    val safeRange = valueRange.first.toFloat()..valueRange.last.toFloat()
    var showInput by rememberSaveable { mutableStateOf(false) }
    SliderPreference(
        title = title,
        summary = summary.takeIf { it.isNotBlank() },
        valueText = valueText,
        value = value.coerceIn(valueRange).toFloat(),
        valueRange = safeRange,
        steps = steps,
        showKeyPoints = showKeyPoints,
        enabled = enabled,
        onClick = onClick ?: { showInput = true },
        holdDownState = holdDownState || showInput,
        onValueChange = { next ->
            onValueChange(next.toInt().coerceIn(valueRange))
        }
    )
    SettingsNumberInputDialog(
        show = showInput && enabled,
        title = title,
        value = value.toFloat(),
        valueRange = safeRange,
        decimalPlaces = 0,
        onDismissRequest = { showInput = false },
        onSave = { onValueChange(it.roundToInt().coerceIn(valueRange)) }
    )
}

@Composable
internal fun SettingsFloatSliderPreference(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
    summary: String? = null,
    steps: Int = 0,
    decimalPlaces: Int = 2,
    inputScale: Float = 1f,
    onManualValue: ((Float) -> Unit)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    manualValueRange: ClosedFloatingPointRange<Float> = valueRange
) {
    var showInput by rememberSaveable { mutableStateOf(false) }
    SliderPreference(
        title = title, summary = summary, value = value.coerceIn(valueRange),
        valueRange = valueRange, valueText = valueText, steps = steps,
        onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished,
        onClick = { showInput = true }, holdDownState = showInput
    )
    SettingsNumberInputDialog(
        show = showInput, title = title, value = value * inputScale,
        valueRange = manualValueRange.start * inputScale..manualValueRange.endInclusive * inputScale,
        decimalPlaces = decimalPlaces, onDismissRequest = { showInput = false },
        onSave = {
            val next = (it / inputScale).coerceIn(manualValueRange)
            if (onManualValue != null) onManualValue(next) else {
                onValueChange(next)
                onValueChangeFinished?.invoke()
            }
        }
    )
}

internal fun parseSettingsNumberInput(
    text: String,
    range: ClosedFloatingPointRange<Float>,
    decimalPlaces: Int
): Float? {
    val normalized = text.trim().replace(',', '.')
    if (!normalized.matches(Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)"))) return null
    val next = normalized.toFloatOrNull() ?: return null
    if (!next.isFinite() || next !in range) return null
    if (decimalPlaces == 0 && next != next.roundToInt().toFloat()) return null
    return java.math.BigDecimal(normalized).setScale(decimalPlaces, java.math.RoundingMode.HALF_UP)
        .toFloat().takeIf { it in range }
}

private fun formatSettingsNumberInput(value: Float, decimalPlaces: Int): String =
    java.math.BigDecimal(value.toString()).setScale(decimalPlaces, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros().toPlainString()

@Composable
internal fun SettingsNumberInputDialog(
    show: Boolean,
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    decimalPlaces: Int = 0,
    onDismissRequest: () -> Unit,
    onSave: (Float) -> Unit
) {
    var text by remember(show, value) { mutableStateOf(formatSettingsNumberInput(value, decimalPlaces)) }
    val parsed = parseSettingsNumberInput(text, valueRange, decimalPlaces)
    EllaMiuixDialog(
        show = show, title = title,
        summary = stringResource(R.string.settings_number_input_range,
            formatSettingsNumberInput(valueRange.start, decimalPlaces),
            formatSettingsNumberInput(valueRange.endInclusive, decimalPlaces)),
        onDismissRequest = onDismissRequest
    ) {
        Column(Modifier.fillMaxWidth()) {
            TextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = when {
                    valueRange.start < 0f -> KeyboardType.Text
                    decimalPlaces == 0 -> KeyboardType.Number
                    else -> KeyboardType.Decimal
                }),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
            )
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.common_confirm),
                confirmEnabled = parsed != null, onCancel = onDismissRequest,
                onConfirm = {
                    parsed?.let { onSave(it); onDismissRequest() }
                }
            )
        }
    }
}

internal fun formatMsAsSecondsInput(ms: Int): String =
    String.format(java.util.Locale.US, "%.2f", ms.coerceAtLeast(0) / 1_000f)

internal fun parseSecondsInputToMs(text: String, minMs: Int, maxMs: Int): Int? {
    val seconds = text.trim().replace(',', '.').toFloatOrNull() ?: return null
    val ms = (seconds * 1_000f).toInt()
    if (ms !in minMs..maxMs) return null
    return ms
}

@Composable
internal fun SettingsSecondsInputDialog(
    show: Boolean,
    title: String,
    valueMs: Int,
    minMs: Int,
    maxMs: Int,
    onDismissRequest: () -> Unit,
    onSave: (Int) -> Unit,
    summary: String? = null
) {
    var text by remember(show, valueMs) { mutableStateOf(formatMsAsSecondsInput(valueMs)) }
    val parsedMs = parseSecondsInputToMs(text, minMs, maxMs)
    EllaMiuixDialog(
        show = show,
        title = title,
        summary = summary,
        onDismissRequest = onDismissRequest
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            )
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.common_confirm),
                onCancel = onDismissRequest,
                onConfirm = {
                    val next = parsedMs ?: return@EllaMiuixDialogActions
                    onSave(next)
                    onDismissRequest()
                }
            )
        }
    }
}
