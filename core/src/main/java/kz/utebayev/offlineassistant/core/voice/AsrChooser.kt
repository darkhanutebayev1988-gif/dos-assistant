package kz.utebayev.offlineassistant.core.voice

import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.contacts.NameWords
import kz.utebayev.offlineassistant.core.policy.LocalIntent

/** Picks between the free recognizer and the grammar-assisted one (pure, unit-tested). */
object AsrChooser {
    data class Choice(val text: String, val source: String, val corrected: Boolean, val freeText: String, val grammarText: String)

    fun clean(s: String): String = s.replace("[unk]", " ").replace(Regex("\\s+"), " ").trim()

    /**
     * quality: 0 = not a valid command, 1 = valid but weak contact match (several or fuzzy), 2 = valid with exact/strong match.
     * Order: grammar quality 2, free quality 2, grammar 1, free 1, otherwise the free text (learned phrases / LLM path stays usable).
     */
    fun choose(free: List<String>, grammar: List<String>, quality: (String) -> Int): Choice {
        val f = free.map { clean(it) }.filter { it.isNotEmpty() }.distinct()
        val g = grammar.map { clean(it) }.filter { it.isNotEmpty() }.distinct()
        val freeTop = f.firstOrNull().orEmpty()
        val gramTop = g.firstOrNull().orEmpty()
        fun best(list: List<String>): Pair<String, Int>? {
            var bestT: String? = null; var bestQ = 0
            for (t in list) { val q = quality(t); if (q > bestQ) { bestQ = q; bestT = t } }
            return bestT?.let { it to bestQ }
        }
        val bf = best(f); val bg = best(g)
        val gq = bg?.second ?: 0; val fq = bf?.second ?: 0
        return when {
            gq == 2 -> Choice(bg!!.first, "grammar", norm(bg.first) != norm(freeTop), freeTop, gramTop)
            fq == 2 -> Choice(bf!!.first, "free", false, freeTop, gramTop)
            gq == 1 -> Choice(bg!!.first, "grammar", norm(bg.first) != norm(freeTop), freeTop, gramTop)
            fq == 1 -> Choice(bf!!.first, "free", false, freeTop, gramTop)
            freeTop.isNotEmpty() -> Choice(freeTop, "free", false, freeTop, gramTop)
            else -> Choice(gramTop, if (gramTop.isEmpty()) "none" else "grammar", false, freeTop, gramTop)
        }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    /**
     * Whole-utterance candidates from per-segment alternatives (one segment per pause):
     * the best of every segment joined, then the same with one segment swapped for its next alternative.
     */
    fun candidates(segments: List<List<String>>, limit: Int = 6): List<String> {
        val segs = segments.map { s -> s.map { it.trim() }.filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
        if (segs.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out += segs.joinToString(" ") { it[0] }
        for (i in segs.indices) for (j in 1 until segs[i].size) {
            if (out.size >= limit) return out.toList()
            out += segs.mapIndexed { k, s -> if (k == i) s[j] else s[0] }.joinToString(" ")
        }
        return out.toList()
    }

    /** Quality of one text for [choose]: parse as the owner's command; a WhatsApp call also needs its contact. */
    fun quality(text: String, parse: (String) -> LocalIntent?, names: List<Pair<Long, String>>): Int {
        val intent = parse(text) ?: return 0
        if (intent is LocalIntent.WhatsAppCall) {
            val conf = ContactMatcher.search(NameWords.cleanName(intent.contact), names).confident
            if (conf.isEmpty()) return 0
            return if (conf.size == 1 && conf[0].score >= 0.85) 2 else 1
        }
        if (intent is LocalIntent.CallHint) {
            return if (ContactMatcher.search(NameWords.cleanName(intent.contact), names).confident.isNotEmpty()) 1 else 0
        }
        return 2
    }
}

/** Is the recognized text worth sending to the local model at all? */
object AsrText {
    private val VERBISH = Regex("(?:шы|ші|ыңыз|іңіз|ңыз|ңіз|ейік|айық|жаз|айт|шал|қой|көрсет|жібер|оқы|оят|аш|қос|өшір|тоқтат|тексер|позвони|набери|напиши|скажи|покажи|открой|включи|выключи|найди|поставь|прочитай|call|open|show|send|tell|set|read|find|play|stop)\\p{L}*$", RegexOption.IGNORE_CASE)

    fun realWords(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { w -> w.length >= 3 && w.any { it.isLetter() } && !NameWords.isJunk(w) }

    /** Fewer than 3 real words and no verb-like word: not worth the model, and never worth a cloud offer. */
    fun meaningful(text: String): Boolean {
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }
        if (words.size >= 3 && realWords(text).size >= 2) return true
        return words.any { VERBISH.containsMatchIn(it) } && words.size >= 2
    }
}

/** Vocabulary of the grammar recognizer (pure; the Android side adds device contact names). */
object AsrVocab {
    const val VERSION = 5
    const val MAX_WORDS = 2500

    private val SUFFIX_NUM = listOf("ға", "ге", "қа", "ке", "да", "де", "та", "те", "ден", "дан", "тен", "тан")
    private val SUFFIX_NAME = listOf("ге", "ға", "ке", "қа", "мен", "бен", "пен", "ді", "ды", "ті", "ты", "ні", "ны", "нің", "дің", "тің", "ден", "дан", "тен", "тан", "нен", "нан", "да", "де", "та", "те", "ның", "дың", "тың", "й")
    private val SUFFIX_RU = listOf("а", "у", "е", "ом", "ой", "ы", "ем")

    private val KK_NUM = listOf("бір", "екі", "үш", "төрт", "бес", "алты", "жеті", "сегіз", "тоғыз", "он", "жиырма", "отыз", "қырық", "елу", "жарты", "жарым", "нөл")
    private val RU_NUM = listOf("один", "одна", "два", "две", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять", "десять", "одиннадцать", "двенадцать", "двадцать", "тридцать", "сорок", "пятьдесят", "половина", "ноль")
    private val EN_NUM = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "twenty", "thirty", "forty", "fifty", "zero")

    private val KK = listOf(
        "ватсап", "ватсаптан", "ватсапқа", "ватсапта", "ватсаптағы", "уатсап", "уатсаптан", "уатсапқа", "вацап", "whatsapp",
        "қоңырау", "қоңырауды", "қоңырауға", "шал", "шалшы", "шалыңыз", "шалып", "шалайын", "сал", "салшы", "соқ", "соқшы", "звон", "звонда", "звондашы", "звондап", "званда", "звандашы", "званды", "звонок", "званок", "зваң",
        "видео", "видеозванок", "видеозвонок", "видеоқоңырау", "видеоқоңырауды", "видеозвандашы", "жаса", "жасы", "жасашы", "жасаңыз", "жасап", "звандап", "жібер", "жіберші", "жібереші", "жаз", "жазшы", "жазып",
        "хабарлама", "хабарламаны", "хабарлар", "хабар", "хабарды", "хатты", "кім", "кімнен", "қашан", "келсе", "келді", "келгенде", "жазды", "жазса", "оқы", "оқып", "оқышы", "беріңіз", "бер", "берші",
        "айт", "айтшы", "айтпа", "айтып", "қарап", "отыр", "бақылап", "тоқтат", "қос", "қосшы", "өшір", "өшіршы", "алып", "таста", "көрсет", "көрсетші", "ашшы", "аш", "ашып", "іске", "қой", "қойшы", "қойыңыз", "қою",
        "будильник", "будильникті", "оят", "оятшы", "оятқыш", "оятып", "еске", "сал", "салшы", "еске-сал", "сағат", "сағатқа", "минут", "минуттан", "кейін", "таңертең", "кешке", "түнде", "түскі", "түсте", "ертең", "бүгін",
        "сенімді", "тізім", "тізімге", "тізімнен", "контакт", "контактілер", "контактілерге", "контактіні", "маған", "мені", "мен", "дос", "иә", "жоқ", "жарайды", "болды", "ақша", "тексер", "тексеріп", "сұра", "сұрашы",
        "қоңыраулар", "соңғы", "пропущенный", "жауап", "жауап-бер", "қайта", "қайтала", "телефон", "нөмір", "нөміріне", "смс", "sms", "ұялы", "жұмыс", "үй", "ата", "апа", "әке", "ана", "аға", "іні", "қарындас", "аға",
    )
    private val RU = listOf(
        "ватсап", "ватсапе", "ватсапа", "вацап", "whatsapp", "позвони", "звони", "набери", "позвонить", "звонок", "видеозвонок", "видео", "видеозвонок", "видеосвязь", "сделай", "набери", "вызов", "вызови",
        "напиши", "отправь", "сообщение", "сообщения", "кто", "писал", "звонил", "когда", "придёт", "придет", "следи", "скажи", "сообщи", "не", "прочитай", "покажи", "открой", "включи", "выключи", "найди", "проверь",
        "будильник", "разбуди", "поставь", "на", "в", "утра", "вечера", "утром", "вечером", "ночью", "завтра", "сегодня", "через", "минут", "минуты", "час", "часа", "часов", "напомни", "мне", "меня",
        "доверенные", "доверенных", "контакт", "контакты", "добавь", "убери", "список", "дос", "да", "нет", "хорошо",
    )
    private val EN = listOf(
        "whatsapp", "call", "video", "dial", "ring", "message", "messages", "text", "send", "read", "show", "open", "who", "wrote", "when", "tell", "me", "stop", "announcing", "alarm", "set", "wake", "at", "am", "pm", "morning",
        "evening", "remind", "in", "minutes", "hours", "trusted", "contacts", "add", "remove", "list", "yes", "no", "dos", "to", "the", "on",
    )

    fun commandWords(lang: String): List<String> {
        val nums = when (lang) { "ru" -> RU_NUM; "en" -> EN_NUM; else -> KK_NUM }
        val numSuffixed = if (lang == "ru" || lang == "en") emptyList() else KK_NUM.flatMap { n -> SUFFIX_NUM.map { n + it } }
        val base = when (lang) { "ru" -> RU; "en" -> EN; else -> KK + RU }
        return (base + nums + numSuffixed + (0..59).map { it.toString() }).map { it.lowercase() }.distinct()
    }

    private val NAME_TOKEN = Regex("[\\p{L}][\\p{L}'-]*")

    fun nameTokens(names: List<String>): List<String> =
        names.flatMap { n -> NAME_TOKEN.findAll(n.lowercase()).map { it.value.trim('-', '\'') }.toList() }
            .filter { it.length >= 2 && it.length <= 24 }.distinct()

    data class Stats(val candidates: Int, val oov: Int, val replaced: Int, val kept: Int)
    @Volatile var lastStats: Stats? = null; private set

    private const val LETTERS = "абвгдеёжзийклмнопрстуфхцчшщъыьэюяәіңғүұқөһ"

    /** Replacements for a word the model does not know: a split into two known words, else known words one edit away (max 2). */
    fun alternatives(w: String, lexicon: Set<String>): List<String> {
        for (i in w.length - 3 downTo 3) {
            val a = w.take(i); val b = w.drop(i)
            if (a in lexicon && b in lexicon) return listOf(a, b)
        }
        val out = LinkedHashSet<String>()
        for (i in w.indices) for (c in LETTERS) { val x = w.substring(0, i) + c + w.substring(i + 1); if (x != w && x in lexicon) out += x }
        for (i in w.indices) { val x = w.removeRange(i, i + 1); if (x.length >= 3 && x in lexicon) out += x }
        for (i in 0..w.length) for (c in LETTERS) { val x = w.substring(0, i) + c + w.substring(i); if (x in lexicon) out += x }
        return out.take(2)
    }

    /**
     * Command words first, then trusted names with case endings, then contact names, then their case endings, capped.
     * With a [lexicon] every word must be known to the model (Vosk silently drops unknown ones): unknown words are replaced
     * by [alternatives] (split / one edit away) and counted in [lastStats].
     */
    fun build(lang: String, contactNames: List<String>, trustedNames: List<String>, lexicon: Set<String>? = null, dictWords: List<String> = emptyList()): List<String> {
        val out = LinkedHashSet<String>()
        var candidates = 0; var oov = 0; var replaced = 0
        fun add(w: String) {
            if (out.size >= MAX_WORDS || w.isBlank()) return
            candidates++
            if (lexicon == null || w in lexicon || w.all { it.isDigit() }) { out += w; return }
            oov++
            val alt = alternatives(w, lexicon)
            if (alt.isNotEmpty()) { replaced++; alt.forEach { if (out.size < MAX_WORDS) out += it } }
        }
        commandWords(lang).forEach { add(it) }
        // v16: words of the owner's corrections, only when the model knows them (an unknown word would be dropped by Vosk).
        dictWords.map { it.lowercase() }.filter { lexicon == null || it in lexicon }.forEach { if (out.size < MAX_WORDS && it.isNotBlank()) out += it }
        val suffixes = if (lang == "ru") SUFFIX_RU else if (lang == "en") emptyList() else SUFFIX_NAME + SUFFIX_RU
        val trusted = nameTokens(trustedNames)
        trusted.forEach { add(it) }
        trusted.forEach { t -> suffixes.forEach { s -> add(t + s) } }
        val tokens = nameTokens(contactNames)
        tokens.forEach { add(it) }
        for (t in tokens) for (s in suffixes) { if (out.size >= MAX_WORDS) break; if (t.length >= 3) add(t + s) }
        lastStats = Stats(candidates, oov, replaced, out.size)
        return out.take(MAX_WORDS)
    }

    fun grammarJson(words: List<String>): String =
        (words.filter { it.isNotBlank() }.map { it.replace("\\", "").replace("\"", "") } + "[unk]")
            .joinToString(",", "[", "]") { "\"" + it + "\"" }
}
