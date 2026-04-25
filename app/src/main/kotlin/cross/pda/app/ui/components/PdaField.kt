package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/** Form field wrapper: small label above, content below. */
@Composable
fun PdaField(
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    required: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = pdaColors()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = label,
                fontSize = 11.sp,
                color = c.ink3,
                fontWeight = FontWeight.Medium,
            )
            if (required) Text("*", color = c.red, fontSize = 11.sp)
            if (hint != null) Text(hint, fontSize = 11.sp, color = c.ink4, fontWeight = FontWeight.Normal)
        }
        content()
    }
}

@Composable
fun PdaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    mono: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    height: Dp = 30.dp,
) {
    val c = pdaColors()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor = if (focused) c.accent else c.hairlineStrong
    val style = LocalTextStyle.current.copy(
        fontFamily = if (mono) pdaFonts().mono else pdaFonts().sans,
        fontSize = if (mono) 12.sp else 12.5f.sp,
        color = if (enabled) c.ink else c.ink3,
    )
    Box(
        modifier
            .height(height)
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) c.surface else c.bg2)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            readOnly = readOnly,
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(c.accent),
            interactionSource = interaction,
            modifier = Modifier.fillMaxSize(),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxSize()) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, color = c.ink4, fontSize = style.fontSize, fontFamily = style.fontFamily)
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
fun PdaTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    placeholder: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    code: Boolean = false,
) {
    val c = pdaColors()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor = if (focused) c.accent else c.hairlineStrong
    val style = LocalTextStyle.current.copy(
        fontFamily = if (mono) pdaFonts().mono else pdaFonts().sans,
        fontSize = 12.sp,
        color = if (enabled) c.ink else c.ink3,
        lineHeight = (12 * 1.55f).sp,
    )
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (code) c.surface2 else if (enabled) c.surface else c.bg2)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = style,
            cursorBrush = SolidColor(c.accent),
            interactionSource = interaction,
            modifier = Modifier.fillMaxSize(),
            decorationBox = { inner ->
                Box(modifier = Modifier.fillMaxSize()) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, color = c.ink4, fontSize = 12.sp, fontFamily = style.fontFamily)
                    }
                    inner()
                }
            },
        )
    }
}

/** input-prefix: read-only label + editable input glued together. */
@Composable
fun PdaInputPrefix(
    prefix: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    height: Dp = 30.dp,
) {
    val c = pdaColors()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor = if (focused) c.accent else c.hairlineStrong
    Row(
        modifier
            .height(height)
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .background(c.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .background(c.surface2)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(prefix, fontSize = 11.5f.sp, color = c.ink3, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
        Box(
            Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = if (mono) pdaFonts().mono else pdaFonts().sans,
                    fontSize = 12.sp,
                    color = c.ink,
                ),
                cursorBrush = SolidColor(c.accent),
                interactionSource = interaction,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
