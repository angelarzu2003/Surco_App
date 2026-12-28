package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.glass.GlassDefaults
import dev.angel.sonora.core.ui.glass.LiquidButton
import dev.angel.sonora.core.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/*
 * Los componentes de Sonora con un mismo lenguaje visual: esquinas de vidrio (Dimens.GlassCorner), el fondo elevado
 * del tema (se ve bien en Claro, Oscuro, Rosa y "Tu color") y sin la sombra tonal de Material. Las pantallas usan
 * estos y no los de Material directamente.
 * Botones, de más a menos importante: PrimaryButton (la acción principal, una por pantalla), SecondaryButton y
 * TextButton de Material (acciones de diálogo y enlaces).
 */

/** La acción principal de la pantalla: vidrio con el color de acento. */
@Composable
fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val shown = GlassDefaults.tinted(accent)
    // El velo del vidrio cambia el acento: con tema oscuro, la letra oscura de "onPrimary" no se leía (V2547A, 22/12), y con
    // tema claro queda pálido y la blanca tampoco (24/12): se usa la que más se distinga.
    val colors = MaterialTheme.colorScheme
    val ink = listOf(colors.onPrimary, Color.White, colors.onBackground).maxBy { contrast(it, shown) }
    LiquidButton(
        onClick = onClick,
        modifier = modifier,
        tint = accent,
        contentColor = ink,
        enabled = enabled,
        content = content,
    )
}

/** Contraste WCAG entre dos colores opacos (1 a 21). */
internal fun contrast(a: Color, b: Color): Float {
    val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
    return (light + CONTRAST_OFFSET) / (dark + CONTRAST_OFFSET)
}

private const val CONTRAST_OFFSET = 0.05f

/** Una acción que acompaña a la principal (p. ej. "Aleatorio" junto a "Reproducir"): vidrio sin color. */
@Composable
fun SecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    LiquidButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
}

@Composable
fun SonoraDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = RoundedCornerShape(Dimens.GlassCorner),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
    )
}

/**
 * La hoja que sube desde abajo. Abierta del todo termina justo debajo de la barra de estado: si la cubre, Material le va sumando
 * el alto de esa barra mientras sube, la hoja cambia de tamaño en pleno movimiento y se queda sin responder ([ReleaseWhenStill]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonoraSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ReleaseWhenStill(sheetState)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier.windowInsetsPadding(BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top)),
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = Dimens.GlassCorner, topEnd = Dimens.GlassCorner),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        content = content,
    )
}

/**
 * Si el contenido cambia de alto mientras la hoja se acomoda (llega un resultado, aparece una opción), Material3 1.5.0 la deja «en
 * movimiento» para siempre y toma cada toque como un arrastre: nada de adentro responde hasta cerrarla (visto el 27/12/2026). Cuando
 * lleva un momento quieta se la lleva a donde ya iba, y eso termina el movimiento.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReleaseWhenStill(sheetState: SheetState) {
    LaunchedEffect(sheetState) {
        snapshotFlow { if (sheetState.isAnimationRunning) sheetState.requireOffset() else null }.collectLatest { moving ->
            if (moving == null) return@collectLatest
            delay(STILL_MS)
            // Aparte: moverla cambia su posición, y collectLatest cortaría su propio arreglo a la mitad.
            launch {
                when (sheetState.targetValue) {
                    SheetValue.Expanded -> sheetState.expand()
                    SheetValue.PartiallyExpanded -> sheetState.partialExpand()
                    SheetValue.Hidden -> Unit
                }
            }
        }
    }
}

private const val STILL_MS = 150L

@Composable
fun SonoraTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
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
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(MAX_FIELD_LENGTH)) },
        modifier = modifier,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        shape = RoundedCornerShape(FIELD_CORNER),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        ),
    )
}

private val FIELD_CORNER = 16.dp

/** Nadie escribe tanto: pegar un texto enorme por accidente trababa la pantalla y cerraba la app al salir de ella. */
private const val MAX_FIELD_LENGTH = 5_000
