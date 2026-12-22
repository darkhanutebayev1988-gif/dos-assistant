package kz.utebayev.offlineassistant.core.llm

/**
 * Tiny strict JSON reader (pure Kotlin, works in JVM unit tests). Only used for the local model's output, which is
 * untrusted data: any syntax problem returns null, never throws to the caller.
 */
object LlmJson {
    fun parse(s: String): Any? = try {
        val p = P(s); p.ws(); val v = p.value(0); p.ws(); if (p.i != s.length) null else v
    } catch (_: Exception) { null }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(depth: Int): Any? {
            require(depth < 8)
            ws(); require(i < s.length)
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException()
            }
        }
        fun lit(w: String, v: Any?): Any? { require(s.startsWith(w, i)); i += w.length; return v }
        fun num(): Long {
            val st = i; if (s[i] == '-') i++
            while (i < s.length && s[i].isDigit()) i++
            require(i < s.length || i > st)
            require(i == s.length || (s[i] != '.' && s[i] != 'e' && s[i] != 'E'))
            require(i - st <= 12)
            return s.substring(st, i).toLong()
        }
        fun str(): String {
            require(s[i] == '"'); i++
            val b = StringBuilder()
            while (true) {
                require(i < s.length)
                val c = s[i++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        val e = s[i++]
                        when (e) {
                            '"', '\\', '/' -> b.append(e)
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                            'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> throw IllegalArgumentException()
                        }
                    }
                    c < ' ' -> throw IllegalArgumentException()
                    else -> b.append(c)
                }
                require(b.length <= 2000)
            }
        }
        fun arr(depth: Int): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (s[i] == ']') { i++; return out }
            while (true) {
                out += value(depth + 1); ws()
                when (s[i++]) { ',' -> continue; ']' -> return out; else -> throw IllegalArgumentException() }
            }
        }
        fun obj(depth: Int): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (s[i] == '}') { i++; return out }
            while (true) {
                ws(); val k = str(); ws(); require(s[i++] == ':')
                require(k !in out)
                out[k] = value(depth + 1); ws()
                when (s[i++]) { ',' -> continue; '}' -> return out; else -> throw IllegalArgumentException() }
            }
        }
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append(' ')
            else -> append(c)
        }
        append('"')
    }
}
