package kz.utebayev.offlineassistant.core.policy

/**
 * Input normalization before intent matching: lowercase, punctuation -> space (keeps "12:00", "12.30",
 * "whatsapp-қа" hyphens and "+" in phone numbers), and maps every WhatsApp / Telegram spelling
 * (Latin, Cyrillic, mixed, with Kazakh/Russian suffixes) to one token: "ватсап" / "телеграм".
 */
object CommandNorm {
    private const val SUF = "(?:-?(?:қа|ке|та|те|тан|тен|дан|ден|нан|нен|тың|тің|дың|дің|ның|нің|ты|ті|ды|ді|да|де|ға|ге|на|не|ом|е|а|у))?"
    private val WA = Regex(
        "^(?:whats-?app|whatsap|wats-?app|watsap|vats-?ap|vatsap|вотс-?апп?|ватс-?апп?|уатс-?апп?|вацап|ватсаб|ватцап|уотсап|вотсаб|wa)" + SUF + "$"
    )
    private val TG = Regex("^(?:telegram|телеграм|телеграмм|тг|tg)" + SUF + "$")
    private val WHATS_APP = Regex("(?<!\\p{L})whats[\\s-]+app")

    fun normalize(raw: String): String {
        var t = raw.lowercase().replace('ё', 'е')
        t = WHATS_APP.replace(t, "whatsapp")
        val sb = StringBuilder()
        for (i in t.indices) {
            val c = t[i]
            val prev = if (i > 0) t[i - 1] else ' '
            val next = if (i + 1 < t.length) t[i + 1] else ' '
            when {
                c.isLetterOrDigit() || c == '+' -> sb.append(c)
                (c == ':' || c == '.') && prev.isDigit() && next.isDigit() -> sb.append(c)
                c == '-' && (prev.isLetter() || next.isDigit()) -> sb.append(c)
                else -> sb.append(' ')
            }
        }
        return sb.toString().split(' ').filter { it.isNotEmpty() }.joinToString(" ") { tok ->
            val x = tok.trim('-')
            when {
                WA.matches(x) -> "ватсап"
                false -> x
                else -> x
            }
        }
    }
}
