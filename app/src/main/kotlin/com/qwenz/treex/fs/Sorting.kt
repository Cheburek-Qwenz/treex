package com.qwenz.treex.fs

enum class Sort { Name, Newest, Largest, Type }

/** Case-insensitive order where "file 2" comes before "file 10". Does not allocate. */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val x = a[i]
        val y = b[j]
        if (x.isDigit() && y.isDigit()) {
            var startA = i
            var startB = j
            while (i < a.length && a[i].isDigit()) i++
            while (j < b.length && b[j].isDigit()) j++
            while (startA < i - 1 && a[startA] == '0') startA++
            while (startB < j - 1 && b[startB] == '0') startB++
            val lengths = (i - startA) - (j - startB)
            if (lengths != 0) return lengths
            while (startA < i) {
                val digits = a[startA++] - b[startB++]
                if (digits != 0) return digits
            }
        } else {
            val diff = x.lowercaseChar().compareTo(y.lowercaseChar())
            if (diff != 0) return diff
            i++
            j++
        }
    }
    val rest = (a.length - i) - (b.length - j)
    return if (rest != 0) rest else a.compareTo(b)
}

fun comparatorFor(sort: Sort, reversed: Boolean = false): Comparator<Entry> {
    val byName = Comparator<Entry> { a, b -> naturalCompare(a.name, b.name) }
    val within: Comparator<Entry> = when (sort) {
        Sort.Name -> byName
        Sort.Newest -> compareByDescending<Entry> { it.modified }.then(byName)
        Sort.Largest -> compareByDescending<Entry> { it.size }.then(byName)
        Sort.Type -> compareBy<Entry> { it.name.substringAfterLast('.', "").lowercase() }.then(byName)
    }
    // Folders stay on top either way.
    return compareByDescending<Entry> { it.isDirectory }.then(if (reversed) within.reversed() else within)
}
