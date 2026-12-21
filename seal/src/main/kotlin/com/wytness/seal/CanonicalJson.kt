package com.wytness.seal

/**
 * The one exact way Wytness writes JSON that gets signed (a subset of RFC 8785).
 * Keys sorted, no spaces, whole numbers only. Same input always gives the same bytes.
 */
object CanonicalJson {
    private const val MAX_SAFE = (1L shl 53) - 1
    private const val MAX_DEPTH = 32

    fun write(value: Any?): String = StringBuilder().also { put(it, value) }.toString()

    private fun put(out: StringBuilder, v: Any?) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(v)
            is Int -> out.append(v)
            is Long -> { require(v in -MAX_SAFE..MAX_SAFE) { "integer too large" }; out.append(v) }
            is String -> putString(out, v)
            is List<*> -> {
                out.append('[')
                v.forEachIndexed { i, x -> if (i > 0) out.append(','); put(out, x) }
                out.append(']')
            }
            is Map<*, *> -> {
                out.append('{')
                v.keys.map { it as String }.sorted().forEachIndexed { i, k ->
                    if (i > 0) out.append(',')
                    putString(out, k); out.append(':'); put(out, v[k])
                }
                out.append('}')
            }
            else -> throw IllegalArgumentException("cannot sign a ${v::class.simpleName}")
        }
    }

    private fun putString(out: StringBuilder, s: String) {
        checkSurrogates(s)
        out.append('"')
        for (c in s) when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\b' -> out.append("\\b")
            c == '\t' -> out.append("\\t")
            c == '\n' -> out.append("\\n")
            c == '\u000c' -> out.append("\\f")
            c == '\r' -> out.append("\\r")
            c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> out.append(c)
        }
        out.append('"')
    }

    private fun checkSurrogates(s: String) {
        var i = 0
        while (i < s.length) {
            if (s[i].isHighSurrogate()) { require(i + 1 < s.length && s[i + 1].isLowSurrogate()) { "broken text" }; i++ }
            else require(!s[i].isLowSurrogate()) { "broken text" }
            i++
        }
    }

    /** Strict: refuses duplicate keys, fractions, and anything else two readers could disagree on. */
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value(0)
        p.space()
        require(p.i == text.length) { "unexpected text after JSON" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun space() { while (i < s.length && s[i] in " \t\r\n") i++ }
        private fun fail(): Nothing = throw IllegalArgumentException("bad JSON at $i")
        private fun take(c: Char) { if (i < s.length && s[i] == c) i++ else fail() }
        private fun tryTake(c: Char) = (i < s.length && s[i] == c).also { if (it) i++ }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail()
            space()
            if (i >= s.length) fail()
            return when (s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> num()
            }
        }

        private fun word(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) fail(); i += w.length; return v }

        private fun num(): Long {
            val m = NUMBER.matchAt(s, i) ?: fail()
            i = m.range.last + 1
            if (i < s.length && s[i] in ".eE0123456789") fail()
            val n = m.value.toLongOrNull() ?: fail()
            if (n !in -MAX_SAFE..MAX_SAFE || m.value == "-0") fail()
            return n
        }

        private fun str(): String {
            take('"')
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail()
                val c = s[i++]
                when {
                    c == '"' -> { checkSurrogates(b.toString()); return b.toString() }
                    c < ' ' -> fail()
                    c != '\\' -> b.append(c)
                    else -> when (if (i < s.length) s[i++] else fail()) {
                        '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                        'b' -> b.append('\b'); 'f' -> b.append('\u000c'); 'n' -> b.append('\n')
                        'r' -> b.append('\r'); 't' -> b.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) fail()
                            val h = s.substring(i, i + 4)
                            if (!h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail()
                            b.append(h.toInt(16).toChar()); i += 4
                        }
                        else -> fail()
                    }
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            take('['); space()
            val out = mutableListOf<Any?>()
            if (tryTake(']')) return out
            while (true) { out += value(depth + 1); space(); if (tryTake(']')) return out; take(',') }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            take('{'); space()
            val out = linkedMapOf<String, Any?>()
            if (tryTake('}')) return out
            while (true) {
                space()
                val k = str()
                if (k in out) fail()
                space(); take(':')
                out[k] = value(depth + 1)
                space(); if (tryTake('}')) return out; take(',')
            }
        }
    }

    private val NUMBER = Regex("-?(0|[1-9][0-9]*)")
}
