package com.qwenz.treex.fs

/**
 * One visible line of the tree.
 * [guides] has bit n set when the branch at depth n continues below this line.
 */
data class TreeRow(
    val entry: Entry,
    val depth: Int,
    val expanded: Boolean,
    val isLast: Boolean,
    val guides: Long,
)

private const val MAX_DEPTH = 62

/** Turns cached folder contents plus the set of open branches into a flat list for LazyColumn. */
fun flattenTree(
    root: String,
    children: Map<String, List<Entry>>,
    expanded: Set<String>,
    showHidden: Boolean,
): List<TreeRow> {
    val rows = ArrayList<TreeRow>()
    fun walk(directory: String, depth: Int, guides: Long) {
        val all = children[directory] ?: return
        val visible = if (showHidden) all else all.filterNot { it.isHidden }
        for ((index, entry) in visible.withIndex()) {
            val last = index == visible.lastIndex
            val open = entry.isDirectory && entry.path in expanded && depth < MAX_DEPTH
            rows += TreeRow(entry, depth, open, last, guides)
            if (open) walk(entry.path, depth + 1, if (last) guides else guides or (1L shl depth))
        }
    }
    walk(root, 0, 0L)
    return rows
}
