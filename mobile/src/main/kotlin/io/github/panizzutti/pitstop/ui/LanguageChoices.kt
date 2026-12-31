package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun LanguageChoices(items: List<String>, selected: Int, choose: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        val rows =
            if (items.size % 2 == 1) listOf(listOf(0)) + items.indices.drop(1).chunked(2)
            else items.indices.chunked(2)
        for (ids in rows) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            for (i in ids) {
                val on = selected == i
                Row(
                    Modifier.weight(1f)
                        .clip(SmallRadius)
                        .background(if (on) Mint else Raised)
                        .selectable(on, role = Role.RadioButton) { choose(i) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement =
                        Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                ) {
                    if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = Ink)
                    Txt(items[i], 14, if (on) Ink else White, FontWeight.Bold)
                }
            }
        }
    }
}
