package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

enum class PdaPillKind { Default, Green, Red, Amber, Blue, Violet }

@Composable
fun PdaPill(
    text: String,
    modifier: Modifier = Modifier,
    kind: PdaPillKind = PdaPillKind.Default,
    showDot: Boolean = false,
) {
    val c = pdaColors()
    val (bg, fg) = when (kind) {
        PdaPillKind.Default -> c.bg2 to c.ink3
        PdaPillKind.Green -> c.greenSoft to c.green
        PdaPillKind.Red -> c.redSoft to c.red
        PdaPillKind.Amber -> c.amberSoft to c.amber
        PdaPillKind.Blue -> c.blueSoft to c.blue
        PdaPillKind.Violet -> c.accentSoft to c.accentText
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .let { m -> if (kind == PdaPillKind.Default) m.border(1.dp, c.hairline, RoundedCornerShape(999.dp)) else m }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            Box(
                Modifier.size(6.dp).clip(CircleShape).background(fg),
            )
        }
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

enum class PdaTagKind { Emv, App, Issuer, Private, Template }

@Composable
fun PdaTag(
    text: String,
    modifier: Modifier = Modifier,
    kind: PdaTagKind = PdaTagKind.Emv,
) {
    val c = pdaColors()
    val (bg, fg) = when (kind) {
        PdaTagKind.Emv -> c.tagEmvBg to c.tagEmv
        PdaTagKind.App -> c.tagAppBg to c.tagApp
        PdaTagKind.Issuer -> c.tagIssuerBg to c.tagIssuer
        PdaTagKind.Private -> c.tagPrivateBg to c.tagPrivate
        PdaTagKind.Template -> c.tagTemplateBg to c.tagTemplate
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontFamily = pdaFonts().mono,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Inline status dot used in the status bar. */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color),
    )
}
