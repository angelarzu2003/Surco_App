package dev.angel.sonora.core.domain.model

/** Dónde está una carpeta elegida. */
enum class FolderVolume { INTERNAL, SD_CARD, OTHER }

/**
 * Carpeta que el usuario le abrió a Sonora con el selector del sistema: la app solo ve lo que hay dentro. [uri] es el
 * URI de árbol con el permiso guardado. [accessLost]: ahora no se puede leer (Android retiró el permiso, se sacó la
 * tarjeta, se borró la carpeta…): se arregla poniendo la tarjeta o volviendo a elegirla; sus canciones no se borran de
 * la biblioteca mientras tanto.
 */
data class MusicFolder(val uri: String, val name: String, val volume: FolderVolume, val trackCount: Int, val accessLost: Boolean = false)

/** Avance del escaneo de las carpetas: leer las etiquetas de muchos archivos la primera vez tarda. */
data class ScanProgress(val done: Int, val total: Int)

/** Una carpeta en el árbol de la biblioteca. [path] es relativa y termina en "/" ("Music/Rock/"). */
data class FolderNode(
    val path: String,
    val name: String,
    /** Canciones justo en esta carpeta. */
    val directCount: Int,
    /** Canciones aquí y en todas sus subcarpetas. */
    val totalCount: Int,
    val artworkUri: String?,
    val children: List<FolderNode>,
) {
    val isLeaf: Boolean get() = children.isEmpty()
}

/**
 * Convierte la lista plana de carpetas con música en un árbol para navegarlo: "Music/Rock/" y "Music/Pop/" quedan dentro
 * de "Music". Una carpeta sin canciones propias y con una sola subcarpeta no aporta nada al navegar, así que se funde con
 * ella ("Music/Discos/2020"), y si todo cuelga de una sola carpeta se empieza directo en su contenido.
 */
object FolderTree {
    private class Draft(val path: String, val name: String) {
        var count = 0
        var artwork: String? = null
        val children = LinkedHashMap<String, Draft>()
    }

    fun build(folders: List<FolderSummary>): List<FolderNode> {
        val root = Draft("", "")
        folders.forEach { folder ->
            var node = root
            var path = ""
            folder.path.split('/').filter { it.isNotEmpty() }.forEach { segment ->
                path += "$segment/"
                node = node.children.getOrPut(segment) { Draft(path, segment) }
            }
            node.count += folder.trackCount
            if (node.artwork == null) node.artwork = folder.artworkUri
        }
        val top = root.children.values.map { it.toNode() }.sortedBy { it.name.lowercase() }
        return top.singleOrNull()?.takeIf { it.directCount == 0 && it.children.isNotEmpty() }?.children ?: top
    }

    fun find(nodes: List<FolderNode>, path: String): FolderNode? {
        nodes.forEach { node ->
            if (node.path == path) return node
            if (path.startsWith(node.path)) find(node.children, path)?.let { return it }
        }
        return null
    }

    /** La cadena de carpetas desde arriba hasta [path], para las migas de pan. */
    fun trail(nodes: List<FolderNode>, path: String): List<FolderNode> {
        nodes.forEach { node ->
            if (node.path == path) return listOf(node)
            if (path.startsWith(node.path)) trail(node.children, path).takeIf { it.isNotEmpty() }?.let { return listOf(node) + it }
        }
        return emptyList()
    }

    private fun Draft.toNode(): FolderNode {
        val nodes = children.values.map { it.toNode() }.sortedBy { it.name.lowercase() }
        val only = nodes.singleOrNull()
        return if (count == 0 && only != null) {
            only.copy(name = "$name/${only.name}")
        } else {
            FolderNode(
                path = path,
                name = name,
                directCount = count,
                totalCount = count + nodes.sumOf { it.totalCount },
                artworkUri = artwork ?: nodes.firstNotNullOfOrNull { it.artworkUri },
                children = nodes,
            )
        }
    }
}
