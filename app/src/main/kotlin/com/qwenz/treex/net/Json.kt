package com.qwenz.treex.net

import java.io.IOException

/** Just enough JSON for JSON-RPC: maps, lists, strings, numbers, booleans and null. */
object Json {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value(0)
        parser.space()
        if (parser.at < text.length) throw IOException("Лишнее после JSON")
        return value
    }

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean, is Int, is Long -> out.append(value)
            is Double -> if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) out.append(value.toLong()) else out.append(value)
            is Map<*, *> -> {
                out.append('{')
                value.entries.forEachIndexed { index, (key, item) ->
                    if (index > 0) out.append(',')
                    quote(out, key.toString())
                    out.append(':')
                    append(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    append(out, item)
                }
                out.append(']')
            }
            else -> quote(out, value.toString())
        }
    }

    private fun quote(out: StringBuilder, text: String) {
        out.append('"')
        for (char in text) {
            when (char) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (char < ' ') out.append("\\u%04x".format(char.code)) else out.append(char)
            }
        }
        out.append('"')
    }

    private class Parser(private val text: String) {
        var at = 0

        fun space() {
            while (at < text.length && text[at] in " \t\r\n") at++
        }

        private fun next(): Char = if (at < text.length) text[at++] else throw IOException("JSON оборван")

        private fun expect(word: String) {
            if (!text.startsWith(word, at)) throw IOException("Неверный JSON")
            at += word.length
        }

        fun value(depth: Int): Any? {
            // Deeply nested input must not overflow the stack.
            if (depth > 64) throw IOException("Слишком глубокий JSON")
            space()
            return when (text.getOrNull(at)) {
                '{' -> {
                    at++
                    val map = LinkedHashMap<String, Any?>()
                    space()
                    if (text.getOrNull(at) == '}') {
                        at++
                        return map
                    }
                    while (true) {
                        space()
                        expect("\"")
                        val key = string()
                        space()
                        expect(":")
                        map[key] = value(depth + 1)
                        space()
                        when (next()) {
                            ',' -> continue
                            '}' -> return map
                            else -> throw IOException("Неверный JSON")
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") map
                }
                '[' -> {
                    at++
                    val list = ArrayList<Any?>()
                    space()
                    if (text.getOrNull(at) == ']') {
                        at++
                        return list
                    }
                    while (true) {
                        list += value(depth + 1)
                        space()
                        when (next()) {
                            ',' -> continue
                            ']' -> return list
                            else -> throw IOException("Неверный JSON")
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") list
                }
                '"' -> {
                    at++
                    string()
                }
                't' -> expect("true").let { true }
                'f' -> expect("false").let { false }
                'n' -> expect("null").let { null }
                else -> number()
            }
        }

        private fun string(): String {
            val out = StringBuilder()
            while (true) {
                val char = next()
                when (char) {
                    '"' -> return out.toString()
                    '\\' -> when (val escaped = next()) {
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'u' -> {
                            if (at + 4 > text.length) throw IOException("JSON оборван")
                            out.append(text.substring(at, at + 4).toIntOrNull(16)?.toChar() ?: throw IOException("Неверный JSON"))
                            at += 4
                        }
                        else -> out.append(escaped)
                    }
                    else -> out.append(char)
                }
            }
        }

        private fun number(): Any {
            val start = at
            while (at < text.length && text[at] in "+-0123456789.eE") at++
            val word = text.substring(start, at)
            return word.toLongOrNull() ?: word.toDoubleOrNull() ?: throw IOException("Неверный JSON")
        }
    }
}
