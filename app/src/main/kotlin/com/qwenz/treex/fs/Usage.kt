package com.qwenz.treex.fs

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.PriorityQueue
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.ForkJoinTask
import java.util.concurrent.RecursiveAction
import java.util.concurrent.RecursiveTask

/** One file or folder with the space it takes; children are sorted biggest first. */
class Node(val name: String, val path: String, val size: Long, val children: List<Node>?) {
    val isDirectory get() = children != null

    fun find(target: String): Node? {
        if (target == path) return this
        return children?.firstOrNull { target == it.path || target.startsWith(it.path + "/") }?.find(target)
    }
}

/**
 * Sizes of everything under [root]. Every entry is asked for its attributes once, and folders
 * are walked in parallel: on Android each question to the storage is slow, not the arithmetic.
 * [partial] receives the root with the top folders finished so far.
 */
fun measure(
    root: File,
    checkActive: () -> Unit = {},
    report: (String) -> Unit = {},
    partial: (Node) -> Unit = {},
): Node {
    val done = ArrayList<Node>()

    fun nodeOf(folder: File, children: List<Node>) =
        children.sortedByDescending { it.size }.let { sorted -> Node(folder.name, folder.path, sorted.sumOf { it.size }, sorted) }

    class Walk(val folder: File, val top: Boolean) : RecursiveTask<Node>() {
        override fun compute(): Node {
            checkActive()
            report(folder.name)
            val files = ArrayList<Node>()
            val folders = ArrayList<Walk>()
            for (name in folder.list().orEmpty()) {
                checkActive()
                val child = File(folder, name)
                val attributes = attributesOf(child) ?: continue
                when {
                    attributes.isDirectory -> folders += Walk(child, false)
                    else -> files += Node(name, child.path, if (attributes.isSymbolicLink) 0 else attributes.size(), null)
                }
            }
            if (top) {
                synchronized(done) { done += files }
                folders.map { walk ->
                    object : RecursiveAction() {
                        override fun compute() {
                            val node = walk.invoke()
                            synchronized(done) {
                                done += node
                                partial(nodeOf(folder, done))
                            }
                        }
                    }
                }.let { ForkJoinTask.invokeAll(it) }
                return synchronized(done) { nodeOf(folder, done) }
            }
            ForkJoinTask.invokeAll(folders)
            folders.forEach { files += it.join() }
            return nodeOf(folder, files)
        }
    }

    checkActive()
    val attributes = attributesOf(root)
    if (attributes?.isDirectory != true) return Node(root.name, root.path, attributes?.size() ?: 0, null)
    val pool = ForkJoinPool(16)
    try {
        return pool.invoke(Walk(root, true))
    } finally {
        pool.shutdownNow()
    }
}

/** Keeps a finished map, so the next visit does not start from nothing. */
fun saveUsage(node: Node, target: File) {
    runCatching {
        DataOutputStream(target.outputStream().buffered()).use { out ->
            out.writeUTF(node.path)
            fun write(node: Node) {
                out.writeUTF(node.name)
                out.writeLong(node.size)
                out.writeInt(node.children?.size ?: -1)
                node.children?.forEach(::write)
            }
            write(node)
        }
    }.onFailure { target.delete() }
}

fun loadUsage(source: File): Node? = runCatching {
    DataInputStream(source.inputStream().buffered()).use { input ->
        val root = input.readUTF()
        fun read(path: String?): Node {
            val name = input.readUTF()
            val size = input.readLong()
            val count = input.readInt()
            val own = path?.let { "${it.trimEnd('/')}/$name" } ?: root
            return Node(name, own, size, if (count < 0) null else List(count) { read(own) })
        }
        read(null)
    }
}.getOrNull()

private fun attributesOf(file: File): BasicFileAttributes? = try {
    Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
} catch (_: IOException) {
    null
}

/** The biggest files anywhere under this node, biggest first. */
fun Node.largest(count: Int): List<Node> {
    val smallestFirst = PriorityQueue<Node>(compareBy { it.size })
    fun visit(node: Node) {
        val children = node.children
        if (children != null) return children.forEach(::visit)
        smallestFirst.add(node)
        if (smallestFirst.size > count) smallestFirst.poll()
    }
    visit(this)
    return smallestFirst.sortedByDescending { it.size }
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
