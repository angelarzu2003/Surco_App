package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.glass.TopBarTitle

/**
 * Título de una barra de selección (Biblioteca, Descargas): "(3) seleccionadas" en una sola línea, el número en una
 * pastilla del color de acento y la palabra al lado.
 */
@Composable
fun SelectedCount(count: Int, modifier: Modifier = Modifier) {
    val spoken = pluralStringResource(R.plurals.count_selected, count, count)
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
        )
        ProvideTextStyle(MaterialTheme.typography.titleMedium) {
            TopBarTitle(pluralStringResource(R.plurals.selected_word, count))
        }
    }
}
