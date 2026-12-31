package com.keylink.core

/** Minimal strict JSON for flat messages of strings and integers. */
object Json {
    fun write(map: Map<String, Any>): String = map.entries.joinToString(",", "{", "}") { (k, v) ->
        quote(k) + ":" + if (v is Number) v.toString() else quote(v.toString())
    }

    private fun quote(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' || c.code > 126 -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    /** Returns null for anything that is not a flat object. */
    fun read(text: String): Map<String, Any>? = try {
        Reader(text).obj()
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IndexOutOfBoundsException) {
        null
    }

    private class Reader(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun expect(c: Char) { ws(); require(s[i] == c); i++ }
        fun peek(): Char { ws(); return s[i] }

        fun obj(): Map<String, Any> {
            val out = LinkedHashMap<String, Any>()
            expect('{')
            if (peek() == '}') i++ else while (true) {
                val key = str()
                expect(':')
                out[key] = if (peek() == '"') str() else num()
                if (peek() == ',') { i++; continue }
                expect('}')
                break
            }
            ws(); require(i == s.length)
            return out
        }

        fun str(): String {
            expect('"')
            val b = StringBuilder()
            while (s[i] != '"') {
                if (s[i] == '\\') {
                    i++
                    when (val e = s[i]) {
                        'u' -> { b.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        'n' -> b.append('\n')
                        't' -> b.append('\t')
                        'r' -> b.append('\r')
                        '"', '\\', '/' -> b.append(e)
                        else -> throw IllegalArgumentException()
                    }
                } else b.append(s[i])
                i++
            }
            i++
            return b.toString()
        }

        fun num(): Long {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i].isDigit()) i++
            return s.substring(start, i).toLong()
        }
    }
}
