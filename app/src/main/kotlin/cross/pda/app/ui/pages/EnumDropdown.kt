package cross.pda.app.ui.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Generic enum dropdown selector. Used by the Des and Mac pages for
 * algorithm / mode / padding picks. The button displays the currently
 * selected value; tapping opens a menu listing every enum entry.
 */
@Composable
fun <T : Enum<T>> EnumDropdown(
    label: String,
    current: T,
    values: List<T>,
    onSelect: (T) -> Unit,
) {
    // `expanded` is hoisted inside the component. Safe here because the
    // dropdowns live in a fixed Column, not a LazyList, so there is no
    // recycling hazard. If this helper is ever reused inside LazyColumn,
    // hoist `expanded` to the caller and pass it in.
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = !expanded }) {
            Text("$label: ${current.name}")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { value ->
                DropdownMenuItem(
                    text = { Text(value.name) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}
