package kz.utebayev.offlineassistant.core.android

import kz.utebayev.offlineassistant.core.security.BankingDenylist

/**
 * v22: resolves a spoken app name (Kazakh/Russian Cyrillic, with Kazakh case suffixes, or Latin) to an installed
 * launcher app. Pure Kotlin, unit-tested. Banking protection is applied by the caller to the RESOLVED package + label
 * before anything is launched ([BankingDenylist]); alias resolution never bypasses it.
 */
object AppMatcher {
    data class App(val pkg: String, val label: String)
    data class Alias(val names: List<String>, val packages: List<String>, val labels: List<String>, val category: String? = null)

    /** Kazakh case endings, longest first. */
    private val SUFFIXES = listOf(
        "ндағы", "ндегі", "дағы", "дегі", "тағы", "тегі",
        "нан", "нен", "тан", "тен", "дан", "ден",
        "ның", "нің", "тың", "тің", "дың", "дің",
        "мен", "бен", "пен",
        "ты", "ті", "ды", "ді", "ны", "ні", "та", "те", "да", "де", "қа", "ке", "ға", "ге", "на", "не", "ын", "ін", "н",
    )

    val ALIASES: List<Alias> = listOf(
        Alias(listOf("whatsapp", "ватсап", "уатсап", "вацап", "васап", "вотсап", "ватсапп", "вотсапп", "уотсап", "уатсапп", "ватс ап", "вацапп", "whats app"), listOf("com.whatsapp", "com.whatsapp.w4b"), listOf("whatsapp")),
        Alias(listOf("telegram", "телеграм", "телеграмм", "телега", "тг"), listOf("org.telegram.messenger", "org.thunderdog.challegram"), listOf("telegram")),
        Alias(listOf("youtube", "ютуб", "ютьюб", "йутуб", "ютюб", "ютубе", "you tube"), listOf("com.google.android.youtube"), listOf("youtube")),
        Alias(listOf("instagram", "инстаграм", "инста", "инстаграмм", "инсту", "инсте"), listOf("com.instagram.android"), listOf("instagram")),
        Alias(listOf("tiktok", "тикток", "тик ток", "тікток"), listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), listOf("tiktok")),
        Alias(listOf("chrome", "хром", "кром", "гугл хром"), listOf("com.android.chrome"), listOf("chrome")),
        Alias(listOf("camera", "камера", "фотоаппарат"), emptyList(), listOf("camera", "камера"), "camera"),
        Alias(listOf("gallery", "галерея", "галерей", "фото", "суреттер"), emptyList(), listOf("gallery", "галерея", "photos", "фото"), "gallery"),
        Alias(listOf("settings", "настройки", "настройка", "баптаулар", "баптау", "параметрлер"), listOf("com.android.settings"), listOf("settings", "настройки", "баптаулар")),
        Alias(listOf("phone", "телефон", "қоңырау", "звонки", "dialer"), emptyList(), listOf("phone", "телефон", "dialer"), "phone"),
        Alias(listOf("contacts", "контакты", "контакт", "контактілер", "контакті"), emptyList(), listOf("contacts", "контакты", "контактілер"), "contacts"),
        Alias(listOf("messages", "сообщения", "хабарламалар", "sms", "смс"), emptyList(), listOf("messages", "сообщения", "хабарлама", "messaging"), "sms"),
        Alias(listOf("clock", "часы", "сағат", "будильник", "оятқыш"), emptyList(), listOf("clock", "часы", "сағат"), "clock"),
        Alias(listOf("calculator", "калькулятор", "есептегіш"), emptyList(), listOf("calculator", "калькулятор"), "calculator"),
        Alias(listOf("calendar", "календарь", "күнтізбе"), emptyList(), listOf("calendar", "календарь", "күнтізбе"), "calendar"),
        Alias(listOf("gmail", "гмейл", "джимейл", "почта", "пошта"), listOf("com.google.android.gm"), listOf("gmail")),
        Alias(listOf("maps", "карты", "карта", "google maps", "гугл карты", "гугл мапс", "мапс"), listOf("com.google.android.apps.maps"), listOf("maps", "карты")),
        Alias(listOf("2gis", "2гис", "дубльгис", "тугис", "два гис"), listOf("ru.dublgis.dgismobile"), listOf("2gis")),
        Alias(listOf("yandex", "яндекс", "яндекс карты", "yandex maps"), emptyList(), listOf("yandex", "яндекс")),
        Alias(listOf("play store", "play", "плей маркет", "плеймаркет", "google play", "плей"), listOf("com.android.vending"), listOf("play store", "play маркет")),
        Alias(listOf("notes", "заметки", "жазбалар", "заметка"), emptyList(), listOf("notes", "заметки", "жазбалар"), "notes"),
        Alias(listOf("browser", "браузер"), emptyList(), listOf("browser", "браузер", "chrome"), "browser"),
    )

    fun normalize(raw: String): String =
        raw.lowercase().replace('ё', 'е').replace(Regex("[«»\"'“”„.,!?;:()\\[\\]]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Russian case endings of spoken app names -> the dictionary (nominative) form, e.g. «телегу» -> «телега»,
     * «инсту» -> «инста», «галерею» is handled by the suffix list. Only applied when the restored form is a known alias,
     * so ordinary words are never rewritten.
     */
    private val RU_CASE_ENDINGS = listOf("ом", "ем", "ой", "ей", "у", "ю", "е", "а", "я", "ы", "и")
    private val RU_NOMINATIVE_ENDINGS = listOf("а", "я", "")

    private fun russianNominative(word: String): String? {
        for (end in RU_CASE_ENDINGS) {
            if (!word.endsWith(end) || word.length - end.length < 3) continue
            val stem = word.dropLast(end.length)
            for (nom in RU_NOMINATIVE_ENDINGS) {
                val cand = stem + nom
                if (cand != word && ALIAS_NAMES.contains(cand)) return cand
            }
        }
        return null
    }

    /** Query without one trailing Kazakh case suffix (hyphenated always; attached only if the stem keeps >= 3 chars). */
    fun stripSuffix(q: String): String {
        val words = q.split(' ').toMutableList()
        if (words.isEmpty()) return q
        var last = words.last()
        val hyphen = last.lastIndexOf('-')
        if (hyphen > 0 && SUFFIXES.any { last.substring(hyphen + 1) == it }) {
            words[words.size - 1] = last.substring(0, hyphen); return words.joinToString(" ")
        }
        last = last.trim('-')
        for (s in SUFFIXES) {
            if (last.endsWith(s) && last.length - s.length >= 3) { words[words.size - 1] = last.dropLast(s.length); return words.joinToString(" ") }
        }
        words[words.size - 1] = last
        return words.joinToString(" ")
    }

    /** All forms of the query worth matching: as spoken, suffix-stripped, and both transliterated to Latin. */
    fun variants(raw: String): List<String> {
        val n = normalize(raw)
        val s = stripSuffix(n)
        val base = listOf(n, s, n.replace("-", ""), s.replace("-", ""), toLatin(n), toLatin(s))
        // Russian case forms of the last word («открой телегу» -> «телега»), only if that yields a known alias.
        val ru = listOf(n, s).mapNotNull { v ->
            val w = v.split(' ')
            russianNominative(w.last())?.let { (w.dropLast(1) + it).joinToString(" ") }
        }
        return (base + ru).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private val ALIAS_NAMES: Set<String> by lazy { ALIASES.flatMap { it.names }.toSet() }

    private fun aliasFor(raw: String): Alias? {
        val vs = variants(raw)
        // exact alias (or alias + suffix already stripped in variants)
        ALIASES.firstOrNull { a -> a.names.any { it in vs } }?.let { return it }
        // alias as a whole word inside a longer query («ватсап қолданбасы»)
        return ALIASES.firstOrNull { a -> a.names.any { n -> n.length >= 4 && vs.any { v -> v.split(' ').contains(n) } } }
    }

    fun aliasPackages(raw: String): List<String> = aliasFor(raw)?.packages ?: emptyList()
    fun aliasCategory(raw: String): String? = aliasFor(raw)?.category

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) { val t = d[j]; d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1); prev = t }
        }
        return d[b.length]
    }

    private fun labelForms(label: String): List<String> {
        val n = normalize(label)
        return listOf(n, toLatin(n)).distinct()
    }

    /**
     * Best installed app for [raw], or null. [apps] = launcher apps (package, label). The result must still be checked
     * against [BankingDenylist] by the caller before launching.
     */
    fun match(raw: String, apps: List<App>): App? {
        if (apps.isEmpty()) return null
        val vs = variants(raw)
        val alias = aliasFor(raw)
        if (alias != null) {
            alias.packages.firstOrNull { p -> apps.any { it.pkg == p } }?.let { p -> return apps.first { it.pkg == p } }
            apps.firstOrNull { a -> alias.labels.any { l -> labelForms(a.label).any { it == l || it.startsWith(l) } } }?.let { return it }
            apps.firstOrNull { a -> alias.labels.any { l -> a.pkg.lowercase().contains(l.replace(" ", "")) } }?.let { return it }
        }
        // exact label
        apps.firstOrNull { a -> labelForms(a.label).any { it in vs } }?.let { return it }
        // label starts with / contains the query (query >= 3 chars)
        apps.firstOrNull { a -> vs.any { v -> v.length >= 3 && labelForms(a.label).any { it.startsWith(v) } } }?.let { return it }
        apps.firstOrNull { a -> vs.any { v -> v.length >= 3 && labelForms(a.label).any { it.contains(v) } } }?.let { return it }
        // package contains
        apps.firstOrNull { a -> vs.any { v -> v.length >= 4 && a.pkg.lowercase().contains(v.replace(" ", "")) } }?.let { return it }
        // fuzzy label (transliterated), small edit distance
        var best: App? = null; var bestD = Int.MAX_VALUE
        for (a in apps) for (l in labelForms(a.label)) for (v in vs) {
            if (v.length < 4) continue
            val d = lev(v, l)
            if (d <= (if (v.length >= 7) 2 else 1) && d < bestD) { bestD = d; best = a }
        }
        return best
    }

    private val CYR = mapOf(
        'а' to "a", 'ә' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ғ' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh",
        'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'қ' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'ң' to "n", 'о' to "o",
        'ө' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ұ' to "u", 'ү' to "u", 'ф' to "f", 'х' to "h",
        'һ' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ъ' to "", 'ы' to "y", 'і' to "i", 'ь' to "", 'э' to "e",
        'ю' to "yu", 'я' to "ya",
    )

    fun toLatin(s: String): String = buildString { for (c in s.lowercase()) append(CYR[c] ?: c.toString()) }
}
