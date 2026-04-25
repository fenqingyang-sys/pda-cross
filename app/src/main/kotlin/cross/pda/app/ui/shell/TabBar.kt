package cross.pda.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.navigation.Tab
import cross.pda.app.ui.components.PdaIconButton
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

/** Top tab bar with brand on the left, tabs in the middle, and quick-action icons on the right. */
@Composable
fun PdaTabBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = pdaColors()
    val d = pdaDims()
    val scroll = rememberScrollState()
    Row(
        modifier
            .fillMaxWidth()
            .height(d.tabBarHeight)
            .background(c.surface)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Brand(Modifier.padding(end = 6.dp))
        Box(Modifier.width(1.dp).height(28.dp).background(c.hairline))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier
                    .fillMaxHeight()
                    .horizontalScroll(scroll)
                    .padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Tab.entries.forEach { tab ->
                    TabButton(tab, selected == tab) { onSelect(tab) }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            PdaIconButton(onClick = {}) { Icon(Icons.Outlined.Search, null, tint = c.ink3, modifier = Modifier.size(14.dp)) }
            PdaIconButton(onClick = {}) { Icon(Icons.Outlined.History, null, tint = c.ink3, modifier = Modifier.size(14.dp)) }
            PdaIconButton(onClick = {}) { Icon(Icons.Outlined.Settings, null, tint = c.ink3, modifier = Modifier.size(14.dp)) }
        }
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

@Composable
private fun Brand(modifier: Modifier = Modifier) {
    val c = pdaColors()
    Row(
        modifier.padding(start = 6.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.linearGradient(listOf(c.accent, c.accentStrong))),
            contentAlignment = Alignment.Center,
        ) {
            Text("P", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text("PDA", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
        Text("v1.0", fontSize = 11.sp, color = c.ink4, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TabButton(tab: Tab, active: Boolean, onClick: () -> Unit) {
    val c = pdaColors()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        active -> Color.Transparent
        hovered -> c.surface2
        else -> Color.Transparent
    }
    val fg = when {
        active -> c.ink
        hovered -> c.ink2
        else -> c.ink3
    }
    androidx.compose.foundation.layout.Column(
        Modifier
            .fillMaxHeight()
            .background(bg)
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier
                .weight(1f)
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = tab.icon(),
                contentDescription = null,
                tint = if (active) c.accent else fg,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = tab.label,
                fontSize = 12.5f.sp,
                color = fg,
                fontWeight = FontWeight.Medium,
            )
            if (tab.isPriority() && !active) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text("★", color = c.accentText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (active) c.accent else Color.Transparent),
        )
    }
}

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Des -> Icons.Outlined.Lock
    Tab.Mac -> Icons.Outlined.Numbers
    Tab.Xor -> Icons.Outlined.SwapHoriz
    Tab.Nac -> Icons.Outlined.Public
    Tab.Proxy -> Icons.Outlined.Dns
    Tab.Socket -> Icons.Outlined.Cable
    Tab.Bitmap -> Icons.Outlined.GridOn
    Tab.Icc -> Icons.Outlined.CreditCard
    Tab.File -> Icons.Outlined.InsertDriveFile
    Tab.SerMon -> Icons.Outlined.Terminal
    Tab.EmvFlow -> Icons.Outlined.Tune
    Tab.EmvTLV -> Icons.Outlined.AccountTree
}

/** Convenience to expose icons to other modules without re-importing. */
@Composable
fun Tab.iconVector(): ImageVector = this.icon()

/** Hint shown on hover (would surface as a tooltip in a future iteration). */
fun Tab.hint(): String = when (this) {
    Tab.Des -> "DES / 3DES / AES / SM4 / RSA"
    Tab.Mac -> "CBC-MAC / CMAC / X9.19"
    Tab.Xor -> "XOR / LRC / Hash"
    Tab.Nac -> "NAC packet builder"
    Tab.Proxy -> "TCP proxy / forwarder"
    Tab.Socket -> "TCP / UDP debugger"
    Tab.Bitmap -> "ISO 8583 bitmap"
    Tab.Icc -> "Smart card APDU"
    Tab.File -> "File / encoding tools"
    Tab.SerMon -> "Serial port monitor"
    Tab.EmvFlow -> "EMV transaction flow"
    Tab.EmvTLV -> "BER-TLV parser"
}

/** Whether this tab is the priority (default) screen. */
fun Tab.isPriority(): Boolean = this == Tab.Nac
