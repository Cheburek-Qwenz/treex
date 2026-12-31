package com.qwenz.treex.fs

enum class Token { Comment, Text, Number, Keyword, Name }

class Span(val start: Int, val end: Int, val token: Token)

/**
 * What a language looks like, as far as colouring goes. [keys] are the signs after which the word
 * before them is a key, [markup] colours tags the XML way.
 */
class Language(
    val lineComments: List<String> = emptyList(),
    val blockComment: Pair<String, String>? = null,
    val quotes: String = "\"'",
    val keywords: Set<String> = emptySet(),
    val keys: String = "",
    val markup: Boolean = false,
)

private fun words(list: String) = list.split(' ').toSet()

private val cLike = Language(
    listOf("//"), "/*" to "*/", "\"'`",
    words(
        "abstract as async auto await bool boolean break byte case catch char class companion const continue data def " +
            "default defer do double else enum export extends extern false final finally float fn for from fun func function " +
            "go goto if implements import in inline int interface internal is let long match mod mut namespace new nil null " +
            "object open operator override package private protected pub public return sealed short signed sizeof static " +
            "struct super suspend switch template this throw throws trait true try type typedef typeof unsigned use using " +
            "val var virtual void volatile when where while yield",
    ),
)

private val shell = Language(
    listOf("#"), quotes = "\"'",
    keywords = words("case do done elif else esac exit export fi for function if in local read return set shift then trap unset until while su echo cd"),
)

private val python = Language(
    listOf("#"),
    keywords = words(
        "and as assert async await break class continue def del elif else except False finally for from global if import in is " +
            "lambda None nonlocal not or pass raise return True try while with yield self",
    ),
)

private val settings = Language(listOf("#", ";", "!"), quotes = "\"", keywords = words("true false yes no on off null"), keys = "=:")

private val languages: Map<String, Language> = buildMap {
    fun add(language: Language, extensions: String) = extensions.split(' ').forEach { put(it, language) }
    add(cLike, "kt kts java c h cpp hpp cc cs js mjs ts tsx jsx go rs swift gradle dart php scss")
    add(shell, "sh bash zsh rc env")
    add(python, "py")
    add(settings, "ini properties prop conf cfg toml yml yaml list")
    add(Language(quotes = "\"", keywords = words("true false null"), keys = ":"), "json")
    add(Language(blockComment = "<!--" to "-->", markup = true), "xml html htm svg")
    add(Language(blockComment = "/*" to "*/", keys = ":"), "css")
    add(Language(listOf("#"), quotes = "\"", keys = ""), "smali")
    add(Language(listOf("--"), "--[[" to "]]", keywords = words("and break do else elseif end false for function if in local nil not or repeat return then true until while")), "lua")
}

/** Null for plain text. */
fun languageOf(name: String): Language? = languages[name.substringAfterLast('.', "").lowercase()]

/** The coloured stretches of [text], in order and not overlapping. */
fun highlight(text: CharSequence, language: Language): List<Span> {
    val spans = ArrayList<Span>()
    val length = text.length
    var at = 0
    var inTag = false
    fun starts(prefix: String) = text.startsWith(prefix, at)
    fun add(end: Int, token: Token) {
        spans += Span(at, end, token)
        at = end
    }
    while (at < length) {
        val char = text[at]
        val block = language.blockComment
        if (block != null && starts(block.first)) {
            val end = text.indexOf(block.second, at + block.first.length)
            add(if (end < 0) length else end + block.second.length, Token.Comment)
            continue
        }
        // A # inside a word, as in ${'$'}{#list} or a colour, starts no comment.
        if (language.lineComments.any(::starts) && (at == 0 || text[at - 1].isWhitespace() || char == '/')) {
            val end = text.indexOf('\n', at)
            add(if (end < 0) length else end, Token.Comment)
            continue
        }
        if (language.markup) {
            when {
                char == '<' -> {
                    var end = at + 1
                    while (end < length && (text[end].isLetterOrDigit() || text[end] in "/!?:-_.")) end++
                    inTag = true
                    add(end, Token.Keyword)
                }
                char == '>' && inTag -> {
                    inTag = false
                    add(at + 1, Token.Keyword)
                }
                inTag && char in "\"'" -> add(closing(text, at), Token.Text)
                inTag && char.isLetter() -> {
                    var end = at + 1
                    while (end < length && (text[end].isLetterOrDigit() || text[end] in ":-_.")) end++
                    add(end, Token.Name)
                }
                else -> at++
            }
            continue
        }
        when {
            char in language.quotes -> {
                val end = closing(text, at)
                var after = end
                while (after < length && text[after] == ' ') after++
                add(end, if (after < length && text[after] in language.keys) Token.Name else Token.Text)
            }
            char.isLetter() || char == '_' -> {
                var end = at + 1
                while (end < length && (text[end].isLetterOrDigit() || text[end] == '_' || (language.keys.isNotEmpty() && text[end] in ".-"))) end++
                val word = text.substring(at, end)
                var after = end
                while (after < length && text[after] == ' ') after++
                // A key stands first on its line.
                var before = at - 1
                while (before >= 0 && text[before] in " \t-") before--
                val key = after < length && text[after] in language.keys && (before < 0 || text[before] in "\n{,;")
                when {
                    key -> add(end, Token.Name)
                    word in language.keywords -> add(end, Token.Keyword)
                    else -> at = end
                }
            }
            char.isDigit() -> {
                var end = at + 1
                while (end < length && (text[end].isLetterOrDigit() || text[end] == '.')) end++
                add(end, Token.Number)
            }
            else -> at++
        }
    }
    return spans
}

/** Where the string opened at [start] ends; an unclosed one ends with its line. */
private fun closing(text: CharSequence, start: Int): Int {
    var at = start + 1
    while (at < text.length) {
        when (text[at]) {
            '\\' -> at++
            text[start] -> return at + 1
            '\n' -> return at
        }
        at++
    }
    return text.length
}

/** Every place [query] stands in [text], ignoring case. */
fun occurrences(text: CharSequence, query: String, limit: Int = 5000): List<Int> {
    if (query.isEmpty()) return emptyList()
    val found = ArrayList<Int>()
    var at = text.indexOf(query, ignoreCase = true)
    while (at >= 0 && found.size < limit) {
        found += at
        at = text.indexOf(query, at + query.length, ignoreCase = true)
    }
    return found
}
