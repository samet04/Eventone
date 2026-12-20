package com.example.equalizer.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs

/*
 * The controls of the app. Each is the Material one, or its counterpart of glass while that look
 * is on, with the same behavior and semantics.
 */

private const val DISABLED_ALPHA = 0.4f

/** A white, slightly domed knob. [clear] from 0 to 1 lets what is below shine through. */
internal fun DrawScope.drawGlassKnob(topLeft: Offset, size: Size, clear: Float = 0f) {
    val corner = CornerRadius(size.minDimension / 2f)
    // A soft shadow in steps, so that the knob stands out on white as well.
    for (step in 1..3) {
        val spread = step * 0.8.dp.toPx()
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.11f),
            topLeft = topLeft + Offset(-spread, -spread + 0.6.dp.toPx()),
            size = Size(size.width + 2 * spread, size.height + 2 * spread),
            cornerRadius = CornerRadius(size.minDimension / 2f + spread),
        )
    }
    drawRoundRect(Color.White.copy(alpha = 1f - 0.6f * clear), topLeft, size, corner)
    drawRoundRect(Color.White, topLeft, size, corner, style = Stroke(1.dp.toPx()))
}

// ---------------------------------------------------------------------------------------------
// Switch and slider

@Composable
internal fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val position by animateFloatAsState(if (checked) 1f else 0f, spring(0.72f, 420f), label = "switch")
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(0.6f, 500f), label = "press")
    val input = if (onCheckedChange == null) {
        Modifier
    } else {
        Modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
    }
    Spacer(
        modifier
            .then(input)
            .size(width = 58.dp, height = 30.dp)
            .drawBehind {
                val on = position.coerceIn(0f, 1f)
                drawRoundRect(lerp(glass.track, glass.accent, on), cornerRadius = CornerRadius(size.height / 2f))
                val margin = 3.dp.toPx()
                // The knob stretches on its way, like a drop.
                val stretch = maxOf(1f - abs(2f * on - 1f), press) * 7.dp.toPx()
                val knob = Size(32.dp.toPx() + stretch, size.height - 2 * margin)
                val x = margin + position * (size.width - 2 * margin - knob.width)
                drawGlassKnob(Offset(x, margin), knob, clear = press)
            },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        Slider(value, onValueChange, modifier, enabled, valueRange)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val press by animateFloatAsState(if (pressed || dragged) 1f else 0f, spring(0.6f, 450f), label = "press")
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        interactionSource = interaction,
        thumb = {
            Spacer(
                Modifier
                    .size(KNOB_WIDTH, KNOB_HEIGHT)
                    .graphicsLayer {
                        scaleX = 1f + 0.28f * press
                        scaleY = 1f + 0.28f * press
                        alpha = if (enabled) 1f else if (glass.dark) 0.55f else 0.8f
                        // Drawn directly: a buffer of its own would cut off the shadow.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawBehind { drawGlassKnob(Offset.Zero, size, clear = press) },
            )
        },
        track = { state ->
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .drawBehind {
                        // The track ends where the middle of the knob does; it should end at its edge.
                        val extra = KNOB_WIDTH.toPx() / 2f
                        val span = state.valueRange.endInclusive - state.valueRange.start
                        val fraction = if (span > 0f) (state.value - state.valueRange.start) / span else 0f
                        val corner = CornerRadius(size.height / 2f)
                        val start = Offset(-extra, 0f)
                        drawRoundRect(glass.track, start, Size(size.width + 2 * extra, size.height), corner)
                        drawRoundRect(
                            color = if (enabled) glass.accent else glass.track,
                            topLeft = start,
                            size = Size(extra + fraction * size.width, size.height),
                            cornerRadius = corner,
                        )
                    },
            )
        },
    )
}

private val KNOB_WIDTH = 36.dp
private val KNOB_HEIGHT = 22.dp

// ---------------------------------------------------------------------------------------------
// Buttons

/** The most important action of a section. */
@Composable
internal fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        Button(onClick, modifier, enabled, content = content)
    } else {
        GlassButton(glass, onClick, modifier, enabled, filled = true, content = content)
    }
}

@Composable
internal fun AppOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        OutlinedButton(onClick, modifier, enabled, content = content)
    } else {
        GlassButton(glass, onClick, modifier, enabled, content = content)
    }
}

@Composable
internal fun AppTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        TextButton(onClick, modifier, enabled, content = content)
    } else {
        GlassButton(glass, onClick, modifier, enabled, height = 34.dp, sidePadding = 14.dp, content = content)
    }
}

@Composable
internal fun AppIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val glass = LocalGlass.current
    if (glass == null) {
        IconButton(onClick = onClick, modifier = modifier, content = content)
    } else {
        GlassButton(glass, onClick, modifier, enabled = true, sidePadding = 0.dp) { content() }
    }
}

/** Can be switched on and off. */
@Composable
internal fun AppChip(
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    label: @Composable () -> Unit,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        FilterChip(selected = selected, onClick = onClick, enabled = enabled, label = label)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    GlassCapsule(
        glass = glass,
        interaction = interaction,
        modifier = Modifier,
        input = Modifier.toggleable(
            value = selected,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        ),
        enabled = enabled,
        filled = selected,
        height = 34.dp,
        sidePadding = 14.dp,
        content = { label() },
    )
}

@Composable
private fun GlassButton(
    glass: GlassStyle,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    filled: Boolean = false,
    height: Dp = 40.dp,
    sidePadding: Dp = 18.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassCapsule(
        glass = glass,
        interaction = interaction,
        input = Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        modifier = modifier,
        enabled = enabled,
        filled = filled,
        height = height,
        sidePadding = sidePadding,
        content = content,
    )
}

@Composable
private fun GlassCapsule(
    glass: GlassStyle,
    interaction: MutableInteractionSource,
    modifier: Modifier,
    input: Modifier,
    enabled: Boolean,
    filled: Boolean,
    height: Dp,
    sidePadding: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(0.5f, 600f), label = "press")
    val fill by animateFloatAsState(if (filled) 1f else 0f, spring(stiffness = Spring.StiffnessMedium), label = "fill")
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = 1f + 0.05f * press
                scaleY = 1f + 0.05f * press
            }
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(CircleShape)
            .drawBehind {
                drawRect(lerp(glass.control, glass.accent, fill.coerceIn(0f, 1f)))
                drawRect(Color.White.copy(alpha = 0.18f * press.coerceIn(0f, 1f)))
            }
            .border(1.dp, glass.rim, CircleShape)
            .then(input)
            .height(height)
            .defaultMinSize(minWidth = height)
            .padding(horizontal = sidePadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (filled) glass.onAccent else MaterialTheme.colorScheme.onSurface,
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) {
            content()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// One of several

/** Labels side by side; a lighter drop glides to the chosen one. */
@Composable
internal fun GlassSegments(
    glass: GlassStyle,
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
    label: @Composable (Int) -> Unit,
) {
    val position by animateFloatAsState(selected.toFloat(), spring(0.74f, 320f), label = "segment")
    Row(
        modifier
            .height(height)
            .selectableGroup()
            .drawBehind {
                val margin = 4.dp.toPx()
                val slot = (size.width - 2 * margin) / count
                // Longer and flatter while it moves.
                val motion = abs(selected - position).coerceAtMost(1f)
                val width = slot * (1f + 0.22f * motion)
                val knobHeight = (size.height - 2 * margin) * (1f - 0.12f * motion)
                val x = (margin + position * slot + (slot - width) / 2f)
                    .coerceIn(margin, maxOf(margin, size.width - margin - width))
                val topLeft = Offset(x, (size.height - knobHeight) / 2f)
                val corner = CornerRadius(knobHeight / 2f)
                drawRoundRect(glass.selected, topLeft, Size(width, knobHeight), corner)
                drawRoundRect(glass.rim, topLeft, Size(width, knobHeight), corner, style = Stroke(1.dp.toPx()))
            }
            .padding(horizontal = 4.dp),
    ) {
        repeat(count) { index ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .selectable(
                        selected = index == selected,
                        interactionSource = null,
                        indication = null,
                        enabled = enabled,
                        role = role,
                        onClick = { onSelect(index) },
                    ),
            ) {
                label(index)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Windows

@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    properties: DialogProperties = DialogProperties(),
) {
    val glass = LocalGlass.current
    if (glass == null) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text,
            properties = properties,
        )
    } else {
        val shape = RoundedCornerShape(32.dp)
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = title,
            text = text,
            properties = properties,
            shape = shape,
            containerColor = glass.popup,
            tonalElevation = 0.dp,
            modifier = Modifier.border(1.dp, glass.rim, shape),
        )
    }
}

@Composable
internal fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalGlass.current
    if (glass == null) {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, content = content)
    } else {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            shape = RoundedCornerShape(22.dp),
            containerColor = glass.popup,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, glass.rim),
            content = content,
        )
    }
}

/** Shape of text fields. */
@Composable
internal fun fieldShape(): Shape =
    if (LocalGlass.current == null) OutlinedTextFieldDefaults.shape else RoundedCornerShape(18.dp)
