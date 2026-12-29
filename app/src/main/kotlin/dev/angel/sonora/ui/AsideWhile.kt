package dev.angel.sonora.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

/**
 * Con Surco en la ventana flotante del teléfono ([floating]) solo se ve el video. Lo demás se queda como estaba: ni se
 * dibuja ni se acomoda a ese tamaño, y al volver a la app sigue igual.
 */
internal fun Modifier.asideWhile(floating: Boolean): Modifier = this then AsideElement(floating)

private data class AsideElement(val aside: Boolean) : ModifierNodeElement<AsideNode>() {
    override fun create() = AsideNode(aside)

    override fun update(node: AsideNode) {
        node.aside = aside
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "asideWhile"
        value = aside
    }
}

private class AsideNode(var aside: Boolean) :
    Modifier.Node(),
    LayoutModifierNode {

    /** El tamaño que tenía a la vista. */
    private var usual: Constraints? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        if (!aside) usual = constraints
        val placeable = measurable.measure(usual ?: constraints)
        return layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height)) {
            if (!aside) placeable.place(0, 0)
        }
    }
}
