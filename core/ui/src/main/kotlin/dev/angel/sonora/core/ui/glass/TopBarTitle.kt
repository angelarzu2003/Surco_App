package dev.angel.sonora.core.ui.glass

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * Título de [SonoraTopBar]: siempre en una línea. Si no cabe (botones a la derecha, letra grande del sistema) primero
 * se achica un poco y, si aun así no cabe, termina en "…". Sin esto el texto se partía letra por letra hacia abajo
 * ("1 / selecc / ionada").
 */
@Composable
fun TopBarTitle(text: String, modifier: Modifier = Modifier, fontWeight: FontWeight? = null) {
    val style = LocalTextStyle.current
    val max = if (style.fontSize.isSpecified) style.fontSize else DEFAULT_MAX.sp
    Text(
        text = text,
        modifier = modifier,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = MIN_SIZE.sp, maxFontSize = max, stepSize = 1.sp),
    )
}

private const val MIN_SIZE = 15
private const val DEFAULT_MAX = 22
