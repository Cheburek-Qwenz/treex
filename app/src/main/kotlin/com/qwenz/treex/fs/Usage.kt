package com.qwenz.treex.fs

import java.io.File
import java.nio.file.Files

/** One file or folder with the space it takes; children are sorted biggest first. */
class Node(val name: String, val path: String, val size: Long, val children: List<Node>?) {
    val isDirectory get() = children != null

    fun find(target: String): Node? {
        if (target == path) return this
        return children?.firstOrNull { target == it.path || target.startsWith(it.path + "/") }?.find(target)
    }
}

fun measure(file: File, checkActive: () -> Unit = {}, report: (String) -> Unit = {}): Node {
    checkActive()
    if (Files.isSymbolicLink(file.toPath())) return Node(file.name, file.path, 0, null)
    if (!file.isDirectory) return Node(file.name, file.path, file.length(), null)
    report(file.name)
    val children = file.list().orEmpty().map { measure(File(file, it), checkActive, report) }
        .sortedByDescending { it.size }
    return Node(file.name, file.path, children.sumOf { it.size }, children)
}

/** A rectangle in the unit square. */
data class Block(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * Squarified treemap: areas are proportional to [sizes] (positive, biggest first)
 * inside a [width] × [height] box, keeping blocks close to squares.
 */
fun treemap(sizes: List<Long>, width: Float, height: Float): List<Block> {
    val total = sizes.sumOf { it }.toDouble()
    if (total <= 0) return emptyList()
    val areas = sizes.map { it / total * width * height }
    val blocks = ArrayList<Block>(sizes.size)
    var x = 0.0
    var y = 0.0
    var w = width.toDouble()
    var h = height.toDouble()
    var start = 0
    while (start < areas.size) {
        val side = minOf(w, h)
        fun worst(end: Int): Double {
            val row = areas.subList(start, end)
            val sum = row.sum()
            return maxOf(side * side * row.first() / (sum * sum), sum * sum / (side * side * row.last()))
        }
        var end = start + 1
        while (end < areas.size && worst(end + 1) <= worst(end)) end++
        val sum = areas.subList(start, end).sum()
        val thickness = sum / side
        var offset = 0.0
        for (index in start until end) {
            val length = areas[index] / thickness
            blocks += if (w >= h) {
                Block(x.toFloat(), (y + offset).toFloat(), thickness.toFloat(), length.toFloat())
            } else {
                Block((x + offset).toFloat(), y.toFloat(), length.toFloat(), thickness.toFloat())
            }
            offset += length
        }
        if (w >= h) {
            x += thickness
            w -= thickness
        } else {
            y += thickness
            h -= thickness
        }
        start = end
    }
    return blocks
}
