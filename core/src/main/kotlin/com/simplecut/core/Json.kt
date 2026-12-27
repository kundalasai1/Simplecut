package com.simplecut.core

/** Small JSON reader/writer, so the engine needs no plugins or third-party libraries. */
object Json {
    fun write(v: Any?): String = StringBuilder().also { append(it, v) }.toString()

    private fun append(out: StringBuilder, v: Any?) {
        when (v) {
            null -> out.append("null")
            is Boolean, is Int, is Long -> out.append(v.toString())
            is Number -> out.append(v.toDouble().let { if (it.isFinite()) it else 0.0 })
            is String -> {
                out.append('"')
                for (c in v) when {
                    c == '"' || c == '\\' -> out.append('\\').append(c)
                    c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    else -> out.append(c)
                }
                out.append('"')
            }
            is Map<*, *> -> {
                out.append('{')
                v.entries.forEachIndexed { i, e ->
                    if (i > 0) out.append(',')
                    append(out, e.key.toString()); out.append(':'); append(out, e.value)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                v.forEachIndexed { i, x -> if (i > 0) out.append(','); append(out, x) }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Cannot write ${v::class}")
        }
    }

    /** Throws IllegalArgumentException on malformed or truncated input. */
    fun read(text: String): Any? {
        val r = Reader(text)
        val v = r.value()
        r.ws()
        require(r.i == text.length) { "Trailing data" }
        return v
    }

    private class Reader(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun peek(): Char { ws(); require(i < s.length) { "Unexpected end" }; return s[i] }
        fun expect(c: Char) { require(peek() == c) { "Expected $c at $i" }; i++ }

        fun value(): Any? = when (peek()) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> word("true", true)
            'f' -> word("false", false)
            'n' -> word("null", null)
            else -> num()
        }

        fun word(w: String, v: Any?): Any? { require(s.startsWith(w, i)) { "Bad value at $i" }; i += w.length; return v }

        fun num(): Any {
            val from = i
            while (i < s.length && s[i] in "-+.eE0123456789") i++
            val t = s.substring(from, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: throw IllegalArgumentException("Bad number at $from")
        }

        fun str(): String {
            expect('"')
            val b = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                val c = s[i++]
                if (c == '"') return b.toString()
                if (c != '\\') { b.append(c); continue }
                require(i < s.length) { "Unterminated escape" }
                when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                    'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                    'u' -> { require(i + 4 <= s.length) { "Bad escape" }; b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> b.append(e)
                }
            }
        }

        fun obj(): Map<String, Any?> {
            expect('{')
            val m = LinkedHashMap<String, Any?>()
            if (peek() == '}') { i++; return m }
            while (true) {
                val k = str()
                expect(':')
                m[k] = value()
                if (peek() == ',') { i++; ws(); continue }
                expect('}')
                return m
            }
        }

        fun arr(): List<Any?> {
            expect('[')
            val l = ArrayList<Any?>()
            if (peek() == ']') { i++; return l }
            while (true) {
                l.add(value())
                if (peek() == ',') { i++; continue }
                expect(']')
                return l
            }
        }
    }
}
