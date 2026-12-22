package kz.utebayev.offlineassistant.core.voice

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream

/**
 * The word list of a Vosk model. Small dynamic-graph models (graph/HCLr.fst + Gr.fst) have no graph/words.txt: the words live
 * in the symbol table embedded in Gr.fst (OpenFst binary). Words that are not in this list are silently dropped by Vosk's
 * runtime grammar, so the vocabulary must be filtered through it.
 */
object VoskLexicon {
    private const val FST_MAGIC = 0x7eb2fdd6
    private const val SYM_MAGIC = 0x7eb2fb74
    private const val HAS_ISYMBOLS = 1

    fun load(modelDir: File): Set<String>? {
        val words = File(modelDir, "graph/words.txt")
        if (words.isFile) return runCatching { words.useLines { it.map { l -> l.substringBefore(' ').trim() }.filter { w -> w.isNotEmpty() }.toHashSet() } }.getOrNull()
        val gr = File(modelDir, "graph/Gr.fst")
        if (!gr.isFile) return null
        return runCatching { gr.inputStream().use { readFstSymbols(it) }?.toHashSet() }.getOrNull()
    }

    private fun DataInputStream.i32(): Int { val b = ByteArray(4); readFully(b); return (b[0].toInt() and 255) or ((b[1].toInt() and 255) shl 8) or ((b[2].toInt() and 255) shl 16) or ((b[3].toInt() and 255) shl 24) }
    private fun DataInputStream.i64(): Long { val lo = i32().toLong() and 0xffffffffL; val hi = i32().toLong(); return lo or (hi shl 32) }
    private fun DataInputStream.str(): String { val n = i32(); require(n in 0..1_000_000); val b = ByteArray(n); readFully(b); return String(b, Charsets.UTF_8) }

    /** Reads the input-symbol table that follows the OpenFst header; null when the file has none. Reads only the head of the file. */
    fun readFstSymbols(input: InputStream): List<String>? {
        val d = DataInputStream(BufferedInputStream(input, 1 shl 16))
        try {
            if (d.i32() != FST_MAGIC) return null
            d.str(); d.str()           // fst type, arc type
            d.i32()                    // version
            val flags = d.i32()
            d.i64(); d.i64(); d.i64(); d.i64() // properties, start, numstates, numarcs
            if (flags and HAS_ISYMBOLS == 0) return null
            if (d.i32() != SYM_MAGIC) return null
            d.str()                    // table name
            d.i64()                    // available key
            val size = d.i64()
            require(size in 0..5_000_000)
            val out = ArrayList<String>(size.toInt())
            for (k in 0 until size) { out += d.str(); d.i64() }
            return out
        } catch (e: EOFException) { return null }
    }
}
