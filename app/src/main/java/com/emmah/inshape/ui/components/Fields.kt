package com.emmah.inshape.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField as MaterialTextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.emmah.inshape.ui.theme.Dimens
import com.emmah.inshape.ui.theme.InShapeShapes
import com.emmah.inshape.ui.theme.InShapeTheme
import com.emmah.inshape.ui.theme.InShapeType
import com.emmah.inshape.ui.theme.decimalDisplay
import kotlinx.coroutines.channels.Channel

@Composable
private fun fieldColors(container: Color): TextFieldColors = TextFieldDefaults.colors(
    focusedContainerColor = container,
    unfocusedContainerColor = container,
    disabledContainerColor = container,
    errorContainerColor = container,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = Color.Transparent,
    focusedLabelColor = InShapeTheme.colors.textSecondary,
    unfocusedLabelColor = InShapeTheme.colors.textSecondary,
    cursorColor = InShapeTheme.colors.ink
)

@Composable
internal fun fieldBorder(focused: Boolean, isError: Boolean = false): BorderStroke {
    val colors = InShapeTheme.colors
    return BorderStroke(
        if (focused) Dimens.ring else Dimens.line,
        when {
            isError -> colors.error
            focused -> colors.ink
            else -> colors.fieldBorder
        }
    )
}

@Composable
private fun rememberControlledText(value: String, onChange: (String) -> Unit, observeText: Boolean = true): TextFieldState {
    val state = remember { TextFieldState(value) }
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onChange)
    if (observeText) {
        LaunchedEffect(state) {
            snapshotFlow { state.text.toString() }.collect { text ->
                if (text != currentValue) currentOnChange(text)
            }
        }
    }
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    return state
}

data class TextFieldKeyboard(val options: KeyboardOptions = KeyboardOptions.Default, val actions: KeyboardActions = KeyboardActions.Default)

@Composable
fun TextField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    error: String? = null,
    enabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboard: TextFieldKeyboard = TextFieldKeyboard()
) {
    val colors = InShapeTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.innerTiny)) {
        MaterialTextField(
            value,
            onChange,
            Modifier.fillMaxWidth()
                .border(fieldBorder(focused, isError = error != null), InShapeShapes.field)
                .semantics {
                    if (error != null) error(error)
                },
            label = label.takeUnless(String::isBlank)?.let { title -> { Text(title, style = MaterialTheme.typography.labelSmall) } },
            enabled = enabled,
            shape = InShapeShapes.field,
            singleLine = singleLine,
            isError = error != null,
            trailingIcon = trailingIcon,
            keyboardOptions = keyboard.options,
            keyboardActions = keyboard.actions,
            colors = fieldColors(colors.background),
            interactionSource = interaction
        )
        if (error != null) {
            Text(error, Modifier.padding(horizontal = Dimens.inner), style = MaterialTheme.typography.labelSmall, color = colors.error)
        }
    }
}

@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    readOnly: Boolean = false,
    compact: Boolean = false,
    highlighted: Boolean = false,
    setTable: Boolean = false
) {
    val colors = InShapeTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused && !readOnly) bringIntoView.bringIntoView()
    }
    val fieldModifier = modifier.bringIntoViewRequester(bringIntoView)
    val border = Modifier.border(
        if (highlighted && !focused) BorderStroke(Dimens.ring, colors.fieldBorder) else fieldBorder(focused),
        InShapeShapes.field
    )
    val fill = when {
        !setTable -> colors.background
        highlighted -> colors.surface
        else -> colors.surfaceStrong
    }
    val displayedValue = if (decimal) value.decimalDisplay() else value
    val keyboard =
        KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number)
    val state = if (compact || setTable) rememberControlledText(displayedValue, onValueChange, observeText = !setTable) else null
    val transformation = if (setTable) {
        val edits = remember { Channel<String>(Channel.CONFLATED) }
        val onEdit by rememberUpdatedState(onValueChange)
        LaunchedEffect(edits) {
            for (edit in edits) onEdit(edit)
        }
        remember(edits) {
            InputTransformation {
                // User replacement can confirm a suggestion without changing its displayed value.
                if (changes.changeCount > 0) edits.trySend(asCharSequence().toString())
            }
        }
    } else {
        null
    }
    if (compact) {
        Surface(
            fieldModifier.heightIn(min = Dimens.setField).then(border),
            color = fill,
            shape = InShapeShapes.field
        ) {
            Box(Modifier.padding(Dimens.innerSmall), contentAlignment = Alignment.Center) {
                BasicTextField(
                    checkNotNull(state),
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription =
                            label
                    },
                    readOnly = readOnly, lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = (if (highlighted) InShapeType.workoutValue else InShapeType.recordedValue).copy(
                        color = InShapeTheme.colors.text,
                        textAlign = TextAlign.Center
                    ),
                    keyboardOptions = keyboard, interactionSource = interaction, inputTransformation = transformation,
                    cursorBrush = SolidColor(
                        InShapeTheme.colors.ink
                    )
                )
            }
        }
    } else if (state != null) {
        MaterialTextField(
            state = state,
            modifier = fieldModifier.heightIn(min = Dimens.button).then(border),
            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            lineLimits = TextFieldLineLimits.SingleLine,
            readOnly = readOnly,
            textStyle = if (highlighted) InShapeType.workoutValue else InShapeType.recordedValue,
            colors = fieldColors(fill),
            shape = InShapeShapes.field,
            keyboardOptions = keyboard,
            interactionSource = interaction,
            inputTransformation = transformation
        )
    } else {
        MaterialTextField(
            displayedValue, onValueChange, fieldModifier.heightIn(min = Dimens.button).then(border),
            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            singleLine = true, readOnly = readOnly,
            textStyle = MaterialTheme.typography.titleLarge,
            colors = fieldColors(colors.background),
            shape = InShapeShapes.field,
            keyboardOptions = keyboard,
            interactionSource = interaction
        )
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val state = rememberControlledText(value, onChange)
    Surface(
        modifier.heightIn(min = Dimens.touch),
        color = InShapeTheme.colors.surface,
        border = fieldBorder(focused),
        shape = InShapeShapes.field
    ) {
        Row(
            Modifier.padding(Dimens.itemGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.innerSmall)
        ) {
            Icon(
                Icons.Outlined.Search,
                null,
                Modifier.size(Dimens.buttonIcon),
                tint = InShapeTheme.colors.textSecondary
            )
            BasicTextField(
                state,
                modifier = Modifier.weight(1f).semantics {
                    contentDescription =
                        placeholder
                },
                enabled = enabled,
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = interaction,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = InShapeTheme.colors.text
                ),
                cursorBrush = SolidColor(InShapeTheme.colors.ink),
                decorator = { field ->
                    if (state.text.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InShapeTheme.colors.textSecondary
                        )
                    }
                    field()
                }
            )
        }
    }
}
