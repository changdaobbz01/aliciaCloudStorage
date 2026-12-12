package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.R

internal data class AddControlStyle(
    val ink: Color,
    val hint: Color,
    val outline: Color,
    val action: Color,
    val secondary: Color,
    val disabledSurface: Color,
    val disabledInk: Color = hint,
    val outlineWidth: Dp = 1.5.dp,
    val fieldHeight: Dp = 54.dp,
    val secondaryInk: Color = ink,
)

internal fun Modifier.addCardChrome(shape: RoundedCornerShape): Modifier =
    border(1.dp, SoftLine, shape)

internal val LoginControlStyle = AddControlStyle(
    ink = Ink,
    hint = AliciaDesign.FormHint,
    outline = AliciaDesign.FormOutline,
    action = PrimaryBlue,
    secondary = AliciaDesign.OutlinedSelection,
    disabledSurface = AliciaDesign.Neutral,
    disabledInk = AliciaDesign.DisabledInk,
    outlineWidth = 1.dp,
)

internal val OutlinedAliciaChipColors = AliciaChipColors(
    selectedFill = AliciaDesign.OutlinedSelection,
    selectedOutline = AliciaDesign.OutlinedSelectionLine,
    unselectedFill = AliciaDesign.Neutral,
    unselectedInk = Muted,
)

internal data class AliciaChipColors(
    val selectedFill: Color,
    val selectedOutline: Color,
    val unselectedFill: Color,
    val unselectedInk: Color,
)

private val DefaultAliciaChipColors = AliciaChipColors(
    selectedFill = SoftBlue,
    selectedOutline = PrimaryBlueDeep.copy(alpha = .55f),
    unselectedFill = Color(0xFFF4F6FA),
    unselectedInk = Ink,
)

@Composable
internal fun AliciaChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AliciaChipColors = DefaultAliciaChipColors,
) {
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(14.dp))
            .noRippleClickable(onClick = onClick)
            .border(
                width = 1.dp,
                color = if (selected) colors.selectedOutline else Color.Transparent,
                shape = RoundedCornerShape(14.dp),
            ),
        color = if (selected) colors.selectedFill else colors.unselectedFill,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (selected) PrimaryBlueDeep else colors.unselectedInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private val DefaultAddControlStyle = AddControlStyle(
    ink = Color(0xFF111827),
    hint = Color(0xFF8993A6),
    outline = Color(0xFFE4E8F1),
    action = Color(0xFF0B6BFF),
    secondary = Color(0xFFEAF2FF),
    disabledSurface = Color(0xFFF0F2F7),
)

@Composable
internal fun AddTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    style: AddControlStyle = DefaultAddControlStyle,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        !enabled -> style.outline.copy(alpha = 0.7f)
        focused -> style.action
        else -> style.outline
    }

    Column(modifier = modifier) {
        Text(
            text = label,
            color = style.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Box(modifier = Modifier.height(9.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                color = style.ink,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(style.action),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            decorationBox = { innerTextField ->
                AddTextFieldDecoration(
                    empty = value.isEmpty(),
                    placeholder = placeholder,
                    enabled = enabled,
                    borderColor = borderColor,
                    trailingContent = trailingContent,
                    style = style,
                    innerTextField = innerTextField,
                )
            },
        )
    }
}

@Composable
internal fun AddTextFieldValue(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val style = DefaultAddControlStyle
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        !enabled -> style.outline.copy(alpha = 0.7f)
        focused -> style.action
        else -> style.outline
    }

    Column(modifier = modifier) {
        Text(
            text = label,
            color = style.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Box(modifier = Modifier.height(9.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                color = style.ink,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(style.action),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            decorationBox = { innerTextField ->
                AddTextFieldDecoration(
                    empty = value.text.isEmpty(),
                    placeholder = placeholder,
                    enabled = enabled,
                    borderColor = borderColor,
                    trailingContent = null,
                    style = style,
                    innerTextField = innerTextField,
                )
            },
        )
    }
}

@Composable
private fun AddTextFieldDecoration(
    empty: Boolean,
    placeholder: String,
    enabled: Boolean,
    borderColor: Color,
    trailingContent: (@Composable () -> Unit)?,
    style: AddControlStyle,
    innerTextField: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(style.fieldHeight)
            .clip(RoundedCornerShape(15.dp))
            .background(if (enabled) Color.White else style.disabledSurface)
            .border(style.outlineWidth, borderColor, RoundedCornerShape(15.dp)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .alpha(if (enabled) 1f else 0.62f),
        ) {
            if (empty) {
                Text(
                    text = placeholder,
                    color = style.hint,
                    fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = if (trailingContent == null) 0.dp else 40.dp)
                    .align(Alignment.CenterStart),
            ) {
                innerTextField()
            }
            if (trailingContent != null) {
                Box(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    contentAlignment = Alignment.Center,
                ) {
                    trailingContent()
                }
            }
        }
    }
}

@Composable
internal fun AddActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean,
    enabled: Boolean = true,
    style: AddControlStyle = DefaultAddControlStyle,
) {
    val backgroundColor = when {
        !enabled -> style.disabledSurface
        primary -> style.action
        else -> style.secondary
    }
    val contentColor = when {
        !enabled -> style.disabledInk
        primary -> Color.White
        else -> style.secondaryInk
    }

    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(backgroundColor)
            .noRippleClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun AddTopBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .noRippleClickable(
                role = Role.Button,
                onClickLabel = "返回",
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_add_back_black),
            contentDescription = "返回",
            modifier = Modifier
                .size(32.dp)
                .scale(1.55f),
        )
    }
}
