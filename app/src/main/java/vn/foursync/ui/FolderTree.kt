package vn.foursync.ui

import vn.foursync.sync.Folder

/** Arranges folders that hold photos so that they can be browsed level by level. */
class FolderTree(private val folders: List<Folder>) {

    /** One line on screen. [inside] is every photo folder at or below [path]. */
    data class Entry(val name: String, val path: String, val inside: List<Folder>, val canOpen: Boolean) {
        val files get() = inside.sumOf { it.count }
    }

    /** What to show at [path]; an empty path is the top. */
    fun entries(path: String): List<Entry> {
        val own = folders.filter { it.path == path }
        val below = folders.filter { it.path != path && (path.isEmpty() || it.path.startsWith("$path/")) }
        val children = below
            .groupBy { it.path.removePrefix(path).removePrefix("/").substringBefore("/") }
            .map { (name, inside) ->
                val childPath = if (path.isEmpty()) name else "$path/$name"
                Entry(name, childPath, inside, canOpen = inside.any { it.path != childPath })
            }
            .sortedBy { it.name.lowercase() }
        return if (own.isEmpty()) children else listOf(Entry("Ảnh nằm ngay tại đây", path, own, canOpen = false)) + children
    }

    companion object {
        fun parent(path: String): String = path.substringBeforeLast("/", "")
    }
}
