package com.cutedog.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun CreamSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Switch(checked, onCheckedChange, modifier, colors = SwitchDefaults.colors(
        uncheckedTrackColor = c.outlineVariant, uncheckedBorderColor = Color.Transparent,
        uncheckedThumbColor = c.surfaceBright, checkedTrackColor = c.primary,
        checkedThumbColor = c.onPrimary))
}

/** The surrounding row owns the accessible checkbox action and its full touch area. */
@Composable
internal fun CheckMark(checked: Boolean) {
    val c = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (checked) 1f else 0f,
        tween(if (LocalQuietMotion.current) 0 else 190), label = "勾选进度")
    val top = lerp(c.outlineVariant, c.primary, progress)
    val base = lerp(c.surfaceVariant, c.secondary, progress)
    Box(Modifier.size(24.dp).background(Brush.verticalGradient(listOf(top, base)), RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center) {
        if (progress > 0f) Box(Modifier.graphicsLayer { scaleX = progress; scaleY = progress; alpha = progress }) {
            MemoGlyph(MemoIcon.TICK, 18.dp, c.onPrimary)
        }
    }
}

/** Keep the native editing semantics, IME, selection and password masking on the actual TextField. */
@Composable
internal fun CreamField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val progress by animateFloatAsState(if (focused || isError) 1f else 0f,
        tween(if (LocalQuietMotion.current) 0 else 180), label = "输入焦点")
    val ink = if (isError) c.error else c.primary
    val dark = c.surface.luminance() < .35f
    val fill = if (dark) c.surfaceContainerLowest else lerp(c.surfaceVariant, c.surface, .24f)
    TextField(value, onValueChange, modifier = modifier.clip(shape)
        .drawWithCache {
            val base = Brush.verticalGradient(
                0f to lerp(fill, c.onSurface, if (dark) .02f else .075f),
                .14f to fill, 1f to lerp(fill, c.surface, .33f))
            onDrawBehind {
                drawRect(base)
                drawRect(ink.copy(alpha = .065f * progress))
                if (progress > 0f) {
                    val h = size.height * .48f * progress
                    drawRoundRect(ink, Offset(4.dp.toPx(), (size.height - h) / 2),
                        Size(3.dp.toPx(), h), CornerRadius(2.dp.toPx()))
                }
            }
        }, enabled = enabled, shape = shape, label = label, placeholder = placeholder,
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, supportingText = supportingText,
        isError = isError, interactionSource = source, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = singleLine, maxLines = maxLines, minLines = minLines,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent, errorContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
            focusedLabelColor = c.primary, unfocusedLabelColor = c.onSurfaceVariant,
            focusedLeadingIconColor = c.primary, unfocusedLeadingIconColor = c.secondary,
        ))
}

@Composable
internal fun CreamChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, shape: Shape = CircleShape,
) {
    val c = MaterialTheme.colorScheme
    val duration = if (LocalQuietMotion.current) 0 else 150
    val fill by animateColorAsState(if (selected) c.primary else c.surfaceVariant, tween(duration), label = "选项底色")
    val text by animateColorAsState(if (selected) c.onPrimary else c.onSurface, tween(duration), label = "选项文字")
    FilterChip(selected, onClick, label, modifier, enabled = enabled, shape = shape, border = null,
        colors = FilterChipDefaults.filterChipColors(containerColor = fill, selectedContainerColor = fill,
            selectedLabelColor = text, labelColor = text))
}

@Composable
internal fun CreamButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp), content: @Composable RowScope.() -> Unit
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val elevation by animateDpAsState(if (!enabled || pressed) 0.dp else 3.dp,
        tween(if (LocalQuietMotion.current) 0 else 120), label = "按钮按压")
    val glaze = Brush.linearGradient(listOf(lerp(c.surface, c.primaryContainer, .54f), c.secondaryContainer))
    FilledTonalButton(onClick, modifier.heightIn(min = 48.dp)
        .shadow(elevation, shape, ambientColor = c.secondary.copy(alpha = .33f), spotColor = c.secondary.copy(alpha = .3f))
        .background(glaze, shape), enabled = enabled, shape = shape, interactionSource = source,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.Transparent, contentColor = c.onSecondaryContainer),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), content = content)
}
