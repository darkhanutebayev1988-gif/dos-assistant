package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.util.rxI

/** Rule-based local intents (Kazakh, Russian, English). Stage 3 can add a local LLM behind LocalLlm. */
class IntentParser {
    fun parse(raw: String): LocalIntent? {
        val text = CommandNorm.normalize(CommandFuzzy.fix(kz.utebayev.offlineassistant.core.voice.BuiltinCorrections.apply(kz.utebayev.offlineassistant.core.voice.VoiceText.normalize(kz.utebayev.offlineassistant.core.voice.KazakhLetters.apply(raw)))))
        if (text.isEmpty()) return null
        if (text in HELP_WORDS || raw.trim() == "?") return LocalIntent.Help
        if (text in ASK_WORDS) return LocalIntent.AskNeedsQuestion
        // Replies keep the owner's original text (punctuation, capitals) for sending.
        // Payloads (SMS body, question, label, app name) keep the owner's capitals and punctuation.
        val orig = kz.utebayev.offlineassistant.core.voice.VoiceText.normalize(raw).trim().replace(Regex("\\s+"), " ")
        REPLY_TO_RU.matchEntire(orig)?.let { return LocalIntent.ReplyMessage(it.groupValues[1].trim(), it.groupValues[2].trim()) }
        REPLY_TO.matchEntire(orig)?.let { return LocalIntent.ReplyMessage(it.groupValues[1].trim().trimEnd('-'), it.groupValues[2].trim()) }
        REPLY_LAST.matchEntire(orig)?.let { return LocalIntent.ReplyMessage(null, it.groupValues[1].trim()) }
        // A question about abilities is answered, never executed (and never a scam check).
        if (Capability.isQuestion(text) && !ASK.matches(orig) && !CHECK.matches(orig)) return LocalIntent.CapabilityQuestion(Capability.topic(text))
        // v19: «ватсаптан сообщение оқыма» — "don't read" used to match LIST_MSG ("оқы" is a prefix of "оқыма") and read the messages aloud.
        // A negated reading / announcing verb turns automatic announcing OFF and never lists messages.
        // Exception: «кім жазды, айтпа» still asks for the list (kept from v17).
        // v21: «экранды оқыма» / «не читай экран» / «don't read screen» is a negated screen read (reject, do not toggle message announce).
        if (SCREEN_WORD.containsMatchIn(text) && NEG_READ.containsMatchIn(text)) return null
        val negRead = NEG_READ.containsMatchIn(text) || NEG_ANNOUNCE.containsMatchIn(text)
        if (negRead && !(WHO_WROTE.containsMatchIn(text) && NEG_ANNOUNCE.containsMatchIn(text) && !NEG_READ.containsMatchIn(text)))
            return LocalIntent.SetAnnounce(false)
        // v19: a negated command («қоңырау шалма», «7:30 оятпа», «соңғы қоңырауларды көрсетпе») must never run the positive action.
        if (NEGATED_ACTION.containsMatchIn(text) && !WHO_WROTE.containsMatchIn(text)) return null
        // v22: negated «кір» («ватсапқа кірме», «не заходи в ватсап», «не входи») is never an open-app command.
        if (NEG_KIR.containsMatchIn(text)) return null
        // v23: «don't close instagram», «не надо закрывать ватсап» are never a close command.
        if (NEG_CLOSE.containsMatchIn(text)) return null
        // v23: «ватсаптан берекеге хабарлама жаз» / «напиши береке в ватсап» / «whatsapp message bereke».
        waMessage(orig)?.let { return it }
        trustedCmd(raw)?.let { return it }
        waCall(text)?.let { return it }
        callHint(text)?.let { return it }
        // Announcement on/off before "кім жазды": "біреу хабар жазса айт" is not a list question.
        val msgWord = MSG_WORD.containsMatchIn(text)
        if (ANNOUNCE_OFF.containsMatchIn(text) || (msgWord && ANNOUNCE_OFF_CTX.containsMatchIn(text))) return LocalIntent.SetAnnounce(false)
        if (ANNOUNCE_ON.containsMatchIn(text) || (msgWord && ANNOUNCE_ON_CTX.containsMatchIn(text))) return LocalIntent.SetAnnounce(true)
        if (READ_SCREEN.containsMatchIn(text) && !NEG_LIST_VERB.containsMatchIn(text)) return LocalIntent.ReadScreen
        if (LIST_MSG.containsMatchIn(text) && !REPLY_ANY.containsMatchIn(text) && !NEG_LIST_VERB.containsMatchIn(text)) return LocalIntent.ListMessages
        ASK.matchEntire(orig)?.let { return LocalIntent.AskCloud(it.groupValues[1].trim()) }
        CHECK.matchEntire(orig)?.let { return LocalIntent.CheckScam(it.groupValues[1].trim()) }
        AlarmPhrase.full(text)?.let { return LocalIntent.SetAlarm(it.hour, it.minute, null) }
        // Phase 2: «ертең сағат сегізде оят» — drop the day marker «ертең» and parse the alarm again.
        KazakhTime.stripDayMarker(text)?.let { rest ->
            AlarmPhrase.full(rest)?.let { return LocalIntent.SetAlarm(it.hour, it.minute, null) }
            ALARM_KK.matchEntire(rest)?.let { m ->
                var h = numeral(m.groupValues[2]) ?: return@let
                val min = if (m.groupValues[3].isNotEmpty()) 30 else 0
                if (m.groupValues[1].isNotEmpty() && h in 1..11) h += 12
                if (h in 0..23) return LocalIntent.SetAlarm(h, min, null)
            }
        }
        ALARM_KK.matchEntire(text)?.let { m ->
            var h = numeral(m.groupValues[2]) ?: return@let
            val min = if (m.groupValues[3].isNotEmpty()) 30 else 0
            if (m.groupValues[1].isNotEmpty() && h in 1..11) h += 12
            if (h in 0..23) return LocalIntent.SetAlarm(h, min, null)
        }
        (BELL_ALARM.matchEntire(orig) ?: ALARM_SOV.matchEntire(text))?.let { m ->
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            if (h in 0..23 && min in 0..59) return LocalIntent.SetAlarm(h, min, null)
        }
        ALARM.matchEntire(orig)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            if (h in 0..23 && min in 0..59) return LocalIntent.SetAlarm(h, min, m.groupValues[3].trim().takeUnless { it.isEmpty() || IMPERATIVE.matches(it) })
        }
        SMS.matchEntire(orig)?.let { return LocalIntent.DraftSms(normalizeNumber(it.groupValues[1]), it.groupValues[2].trim()) }
        CALL.matchEntire(orig)?.let { return LocalIntent.Call(normalizeNumber(it.groupValues[1])) }
        CALL_SOV.matchEntire(orig)?.let { return LocalIntent.Call(normalizeNumber(it.groupValues[1])) }
        // Phase 2: Kazakh verb-final reminders («бес минуттан кейін еске сал …»), «через N минут напомни», no-text reminders.
        KazakhTime.reminder(text)?.let { return LocalIntent.Reminder(it.delayMinutes, it.text) }
        REMINDER.matchEntire(orig)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2].lowercase()
            val hours = unit.startsWith("сағ") || unit.startsWith("час") || unit.startsWith("hour") || unit == "h"
            val minutes = if (hours) n * 60 else n
            if (minutes in 1..(60L * 24 * 30)) return LocalIntent.Reminder(minutes, KazakhTime.cleanReminderText(m.groupValues[3]))
        }
        if (CALL_BACK.containsMatchIn(text) && text.none { it.isDigit() }) return LocalIntent.CallBack
        if (CALLS.containsMatchIn(text)) return LocalIntent.ListCalls
        if (MONEY.containsMatchIn(text)) return LocalIntent.MoneyRequest(orig)
        if (SCREEN_BACK.matches(text)) return LocalIntent.ScreenBack
        if (SCREEN_HOME.matches(text)) return LocalIntent.ScreenHome
        // v23: «осы ватсапты жап», «инстаграмды жауып таста», «закрой ватсап», «close instagram» = go Home (leaves the foreground app).
        if (CLOSE_APP.matches(text)) return LocalIntent.ScreenHome
        // v23: «осы ватсапты жап», «инстаграмды жауып таста», «закрой ватсап», «close instagram» = go Home (leaves the foreground app).
        if (SCREEN_RECENTS.matches(text)) return LocalIntent.ScreenRecents
        if (SCREEN_SCROLL_DOWN.matches(text)) return LocalIntent.ScreenScroll(down = true)
        if (SCREEN_SCROLL_UP.matches(text)) return LocalIntent.ScreenScroll(down = false)
        openAppQuery(orig)?.let { return LocalIntent.OpenApp(it) }
        // Phase 2: «телеграмга кир» — the Kazakh letters were restored only in `text` («телеграмға кір»), while the
        // open-app patterns above read the untouched `orig`. Retry them on the restored command text. The restored
        // text has passed the same negation checks above, and the app name still goes through BankingDenylist.
        if (text != orig.lowercase()) openAppQuery(text)?.let { return LocalIntent.OpenApp(it) }
        (SCREEN_TAP_SVO.matchEntire(orig) ?: SCREEN_TAP_SOV.matchEntire(orig))?.let { m ->
            val label = m.groupValues[1].trim(' ', '"', '\'', '«', '»', '.', ',', '!', '?')
            if (label.isNotEmpty()) return LocalIntent.ScreenTap(label)
        }
        return null
    }

    /** App name of an open-app command («аш X», «X аш», «X-қа кір», «зайди в X»), or null. */
    private fun openAppQuery(src: String): String? {
        OPEN.matchEntire(src)?.let { return it.groupValues[1].trim() }
        OPEN_SOV.matchEntire(src)?.let { return it.groupValues[1].trim() }
        OPEN_KIR.matchEntire(src)?.let { return it.groupValues[1].trim() }
        OPEN_RU.matchEntire(src)?.let { return it.groupValues[1].trim() }
        return null
    }

    companion object {
        private const val T = "(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:-?(?:ге|ға|ке|қа|те|та|де|да))?"
        private const val PUT = "(?:қой|поставь|set)[\\p{L}]*(?:\\s+бер[\\p{L}]*)?"
        /** "қоңырауды сағат 12:00-ге қойшы" = alarm (a bell), while "қоңырау шал" = phone call. */
        private val BELL_ALARM = rxI("^(?:қоңырау(?:ды|ға|ды)?|qonyrau\\p{L}*|звонок|звонка)\\s+(?:сағат\\s+)?" + T + "\\s+" + PUT + "$")
        private val ALARM_SOV = rxI("^(?:сағат\\s+)?" + T + "\\s+(?:оятқыш\\p{L}*|oyatqysh\\p{L}*|будильник\\p{L}*|budilnik\\p{L}*|alarm|қоңырау\\p{L}*|qonyrau\\p{L}*)\\s+" + PUT + "$")
        private val IMPERATIVE = rxI("^" + PUT + "$")
        /** Call log questions, incl. mixed kk/ru ("маған кім звондады, қарашы"). */
        private val CALLS = rxI(
            "(?:(?<!\\p{L})(?:кім|kim|кто|kto|who)(?:\\s+\\p{L}+){0,2}?\\s+(?:звон|zvon|қоңырау\\s+(?:шал|сал|соқ)|qonyrau\\s+(?:shal|sal)|called|rang|phoned)|" +
                "(?:соңғы|последн\\p{L}*|recent|last)\\s+(?:қоңырау|qonyrau|звонк|звонок|zvonk|call)|пропущенн|missed\\s+call|" +
                "жауапсыз\\s+қоңырау|қабылданбаған\\s+қоңырау|журнал\\s+звонков|call\\s+(?:log|history)|қоңыраулар\\s+(?:тізім|журнал))"
        )
        private val CALL_BACK = rxI("(?:қайта\\s+(?:шал|қоңырау|звон|соқ)|перезвон|call\\s+(?:\\p{L}+\\s+)?back|ring\\s+(?:\\p{L}+\\s+)?back)")
        private val ASK_WORDS = setOf("сұра", "сұрақ", "спроси", "вопрос", "ask", "ai", "ии")
        private val HELP_WORDS = setOf("көмек", "help", "помощь", "?", "командалар", "commands", "не істей аласың")
        private const val SEP = "(?:\\s*[:,—-]\\s*|\\s+)"
        private val ASK = rxI("^(?:сұра|сұрақ|спроси|вопрос|ask|ai|ии)" + SEP + "(.+)$")
        private val CHECK = rxI("^(?:тексер|тексеру|проверь|проверить|check|scam)" + SEP + "(.+)$")
        private val ALARM = rxI(
            "^(?:оятқыш\\p{L}*|oyatqysh\\p{L}*|оят|будильник\\p{L}*|budilnik\\p{L}*|разбуди|alarm|wake\\s+me)(?:\\s+(?:қой|қойшы|қойыңыз|поставь|set|на|na|at|в|сағат))*\\s*" +
                "(\\d{1,2})(?:[:.](\\d{2}))?(?:\\s*-?(?:ге|ға|ке|қа|те|та|де|да))?\\s*(.*)$"
        )
        private val SMS = rxI(
            "^(?:смс|sms|хабарлама)(?:\\s+(?:жаз|жазу|жібер|напиши|отправь|send|to|кімге))*\\s*" +
                "(\\+?\\d[\\d\\s()-]{5,18}\\d)\\s*[:,—-]?\\s*(.*)$"
        )
        private val CALL = rxI("^(?:қоңырау\\s+шал[\\p{L}]*|қоңырау|позвони|перезвони|набери|call|dial)\\s*(\\+?\\d[\\d\\s()-]{1,18}\\d)$")
        private val CALL_SOV = rxI("^(\\+?\\d[\\d\\s()-]{1,18}\\d)\\s*(?:нөміріне\\s+|-?ге\\s+|-?ға\\s+)?қоңырау\\s+шал[\\p{L}\\p{N}_]*$")
        private val REMINDER = rxI(
            "^(?:еске\\s+сал[\\p{L}\\p{N}_]*|напомни|remind(?:\\s+me)?)\\s*(?:через|in|after)?\\s*(\\d{1,5})\\s*" +
                "(минут[\\p{L}\\p{N}_]*|мин\\.?|min[\\p{L}\\p{N}_]*|сағат[\\p{L}\\p{N}_]*|час[\\p{L}\\p{N}_]*|hour[\\p{L}\\p{N}_]*|h|m)(?:\\s*(?:кейін|after|later))?\\s*[:,—-]?\\s*(.+)$"
        )
        /**
         * v19 negation. Kazakh negative imperative = verb + ма/ме/ба/бе/па/пе (+ шы/ңыз), or the negative converb -май/-мей/-бай/-пей.
         * The question particle «ма/ме» is a separate word («келді ме?»), so it never matches these attached endings.
         */
        private const val KK_NEG_END = "(?:ма|ме|ба|бе|па|пе)(?:шы|ші|ңыз|ңіз|ңдар|ңдер)?"
        private val NEG_READ = rxI(
            "(?:(?<!\\p{L})оқы" + KK_NEG_END + "(?!\\p{L})|(?<!\\p{L})оқы(?:май|мей)(?!\\p{L})|" +
                "(?<!\\p{L})оқып\\s+(?:\\p{L}+\\s+){0,2}?(?:отырма|берме|бермеші|тұрма|қойма)(?!\\p{L})|" +
                "оқуды\\s+(?:\\p{L}+\\s+){0,2}?(?:тоқтат|доғар|қой)\\p{L}*|оқуын\\s+тоқтат|" +
                "оқитын\\s+кезде\\s+(?:\\p{L}+\\s+){0,2}?өзім|өзім\\s+(?:айтқанда|сұрағанда|айтсам|сұрасам)\\s+(?:ғана\\s+)?оқы(?!ма)|" +
                "(?<!\\p{L})не\\s+(?:надо\\s+|нужно\\s+|стоит\\s+)?(?:про)?чит(?:ай|айте|ать|ывай|ывайте)(?!\\p{L})|" +
                "(?:перестань|перестаньте|хватит|прекрати|прекратите)\\s+(?:\\p{L}+\\s+){0,2}?чит|" +
                "(?<!\\p{L})(?:don'?t|don\\s+t|do\\s+not|never|stop|quit)\\s+(?:\\p{L}+\\s+){0,2}?read)"
        )
        /** Announcing verbs in the negative («айтпа», «айтпай-ақ қой», «хабарлама», «ескертпе», «не сообщай», «don't tell me»). */
        private val NEG_ANNOUNCE = rxI(
            "(?:(?<!\\p{L})айт(?:па|пе)(?:шы|ші|ңыз|ңіз)?(?!\\p{L})|(?<!\\p{L})айтпай(?!\\p{L})|" +
                "(?<!\\p{L})(?:ескерт|білдір)(?:пе|ме)(?!\\p{L})|айтуды\\s+тоқтат|(?<!\\p{L})не\\s+(?:сообщай|озвучивай|говори)|" +
                "(?:перестань|хватит)\\s+(?:сообщать|озвучивать|говорить)|(?<!\\p{L})(?:don'?t|don\\s+t|do\\s+not|stop)\\s+(?:\\p{L}+\\s+)?(?:tell|announce))"
        )
        /** LIST_MSG guard: a negated read / tell / show verb anywhere («оқыма», «айтпа», «көрсетпе», «не читай», «don't read»). */
        private val NEG_LIST_VERB = rxI(
            "(?:(?<!\\p{L})(?:оқы|айт)(?:па|пе|ма|ме|ба|бе)\\p{L}*|(?<!\\p{L})(?:оқымай|айтпай)|(?<!\\p{L})көрсетпе\\p{L}*|" +
                "(?<!\\p{L})не\\s+(?:про)?чит|(?<!\\p{L})не\\s+(?:показывай|говори)|(?<!\\p{L})(?:don'?t|don\\s+t|do\\s+not)\\s+(?:read|show|tell)|" +
                "(?:перестань|хватит|прекрати)\\s+(?:\\p{L}+\\s+)?чит)"
        )
        private val WHO_WROTE = rxI(
            "(?:(?<!\\p{L})кім\\s+(?:\\p{L}+\\s+){0,3}?(?:жазды|жазған|жазыпты|жазғандары)(?!\\p{L})|" +
                "(?<!\\p{L})кто\\s+(?:\\p{L}+\\s+){0,3}?(?:написал|писал)(?!\\p{L})|(?<!\\p{L})who\\s+(?:\\p{L}+\\s+){0,2}?(?:messaged|wrote|texted|sent)(?!\\p{L}))"
        )
        /** Other intents: negated imperatives that contain the positive verb as a prefix («шалма» ⊃ «шал», «оятпа» ⊃ «оят»). */
        private val NEGATED_ACTION = rxI(
            "(?:(?<!\\p{L})(?:шал|сал|соқ|оят|қой|аш|жаса|жібер|қос|көрсет|жаз|тексер|еске\\s+сал|қоңырау\\s+шал|жап|бас|түсір|көтер|жылжыт|қайт|шық)" + KK_NEG_END + "(?!\\p{L})|" +
                "(?<!\\p{L})қайта\\s+шал(?:ма|май)|" +
                "(?<!\\p{L})не\\s+(?:надо\\s+)?(?:звони|звоните|звонить|открывай|открыть|ставь|ставить|буди|напоминай|пиши|отправляй|показывай|перезванивай|проверяй|включай|закрывай|закрыть|нажимай|нажать|кликай|листай|прокручивай|возвращайся|сворачивай)(?!\\p{L})|" +
                "(?<!\\p{L})(?:don'?t|don\\s+t|do\\s+not|never)\\s+(?:call|open|set|remind|send|show|write|text|wake|check|ring|launch|start|close|tap|click|press|scroll|go\\s+back|go\\s+home)(?!\\p{L}))"
        )
        /** Incoming messenger messages (WhatsApp spellings are normalized to "ватсап" by CommandNorm). */
        private val LIST_MSG = rxI(
            "(?:(?<!\\p{L})кім\\s+(?:\\p{L}+\\s+){0,3}?(?:жазды|жазған|жазыпты|жазғандары)(?!\\p{L})|" +
                "(?<!\\p{L})кто\\s+(?:\\p{L}+\\s+){0,3}?(?:написал|писал|написал[аи]?)(?!\\p{L})|" +
                "(?<!\\p{L})who\\s+(?:\\p{L}+\\s+){0,2}?(?:messaged|wrote|texted|sent)(?!\\p{L})|" +
                "(?:хабарлама|хабар|сообщен|хат)\\p{L}*\\s+(?:\\p{L}+\\s+){0,2}?(?:келді|келген|келіп|бар|пришло|пришли|есть|получен)\\p{L}*|" +
                "(?<!\\p{L})(?:есть|пришли|новые)\\s+(?:ли\\s+)?(?:новые\\s+)?сообщен|" +
                "(?<!\\p{L})(?:any|new)\\s+(?:new\\s+)?messages|(?<!\\p{L})messages\\?(?:$|\\s)|did\\s+(?:anyone|somebody|someone)\\s+(?:message|write|text)|" +
                "(?:соңғы|последн\\p{L}*|recent|last|новые)\\s+(?:\\p{L}+\\s+)?(?:хабар|сообщен|message)|" +
                "(?:хабарлама|хабар|сообщен)\\p{L}*\\s+(?:\\p{L}+\\s+){0,2}?(?:оқы|айт|көрсет|прочитай|покажи)|" +
                "(?<!\\p{L})(?:read|show)\\s+(?:my\\s+|the\\s+)?(?:recent\\s+|new\\s+)?messages|" +
                "^(?:маған\\s+)?(?:ватсап\\s+)?(?:оқып\\s+бер|оқып\\s+берші|прочитай|read\\s+aloud)(?:\\s+\\p{L}+){0,2}$|" +
                "^(?:маған\\s+)?ватсап(?:\\s+(?:не\\s+бар|не\\s+жаңалық|қандай\\s+хабар\\p{L}*))?$)"
        )
        private val ANNOUNCE_OFF = rxI(
            "(?:(?<!\\p{L})айтпа(?!\\p{L})|хабарлау\\p{L}*\\s+(?:тоқтат|өшір)|хабарлама\\p{L}*\\s+айтпа|не\\s+сообщай|не\\s+озвучивай|перестань\\s+(?:сообщать|озвучивать)|" +
                "отключи\\s+(?:озвучку|уведомления\\s+голосом)|stop\\s+announc|don.?t\\s+announce|turn\\s+off\\s+announc)"
        )
        /** A messaging word must be present for the vague phrases below («қарап отыр», «следи», «тоқтат»). */
        private val MSG_WORD = rxI("(?:хабар|ватсап|уатсап|вацап|whatsapp|сообщен|напиш|пишут|жаз(?:са|ды|ып|ған)|message|messenger)")
        private val ANNOUNCE_OFF_CTX = rxI(
            "(?:(?<!\\p{L})тоқтат(?!\\p{L})|айтуды\\s+тоқтат|айтып\\s+отырма|(?:қарап|бақылап|күтіп)\\s+отырма|(?<!\\p{L})(?:қарама|бақылама)(?!\\p{L})|" +
                "(?<!\\p{L})не\\s+следи|перестань\\s+следить|хватит\\s+(?:сообщать|следить)|stop\\s+(?:watching|monitoring))"
        )
        private val ANNOUNCE_ON_CTX = rxI(
            "(?:(?:қарап|бақылап|күтіп)\\s+отыр\\p{L}*|(?<!\\p{L})(?:следи|следить|наблюдай|присматривай)(?!\\p{L})|keep\\s+(?:an\\s+eye|watching)|watch\\s+(?:for|my))"
        )
        private val ANNOUNCE_ON = rxI(
            "(?:(?:жазса|жазғанда|келсе|келгенде|түссе)\\s+(?:\\p{L}+\\s+){0,4}?(?:айт|хабарла|ескерт|білдір)\\p{L}*|" +
                "(?:сообщи|скажи|говори|дай\\s+знать)\\s+(?:мне\\s+)?(?:когда|как\\s+только)\\s+(?:\\p{L}+\\s+){0,3}?(?:прид|напиш|появ|пришл)\\p{L}*|" +
                "хабарлау\\p{L}*\\s+(?:қос|қосып)|если\\s+(?:\\p{L}+\\s+){0,3}?(?:напишут|напишет|придут|придет|придёт)\\p{L}*\\s*(?:\\p{L}+\\s+){0,2}?(?:скажи|сообщи|говори)|" +
                "(?:скажи|сообщи|говори)\\s+(?:мне\\s+)?если\\s+(?:\\p{L}+\\s+){0,3}?(?:напиш|прид)|" +
                "tell\\s+me\\s+(?:when|if)\\s+(?:\\p{L}+\\s+){0,3}?(?:messag|writ|text)|announce\\s+(?:new\\s+|incoming\\s+)?messages)"
        )
        private val REPLY_ANY = rxI("(?:жауап\\s+(?:бер|жаз|жібер|қайтар)|ответь|reply)")
        private const val REPLY_VERB = "жауап\\s+(?:бер|жаз|жібер|қайтар)[\\p{L}]*"
        private val REPLY_LAST = rxI("^(?:" + REPLY_VERB + "|ответь|reply)" + SEP + "(.+)$")
        private val REPLY_TO = rxI("^([\\p{L}][\\p{L}\\p{N} .'-]{0,40}?)-?(?:ге|ға|ке|қа|не|на)\\s+" + REPLY_VERB + SEP + "(.+)$")
        private val REPLY_TO_RU = rxI("^(?:ответь|reply\\s+to)\\s+([\\p{L}][\\p{L}\\p{N} .'-]{0,40}?)\\s*[:,—-]\\s*(.+)$")
        /** Money words; a reply mentioning money can never use a standing grant. */
        fun mentionsMoney(text: String): Boolean = MONEY.containsMatchIn(text)
        private val MONEY = rxI(
            "(?:ақша|теңге|(?<!\\p{L})тг(?!\\p{L})|₸|деньг|денег|перевод|переведи|перевести|оплат|заплат|" +
                "transfer|send\\s+money|(?<!\\p{L})pay(?!\\p{L})|төле|аудар[\\p{L}\\p{N}_]*\\s+\\d)"
        )
        private val OPEN = rxI("^(?:(?:аш|ашшы|ашыңыз|ашыңдар|ашсаңшы|ашсайшы|аша\\s+(?:сал|салшы|қой|қойшы|ғой)|ашып\\s+(?:бер|берші|беріңіз|беріңізші|жібер|жіберші|жіберіңіз|қой|қойшы|таста|тасташы)|открой(?:те)?|запусти(?:те)?|включи(?:те)?|open|launch)|қолданбаны\\s+аш|start)\\s+(?:мне\\s+)?(.+)$")
        private val OPEN_SOV = rxI("^(.+?)\\s+(?:қолданбасын\\s+|қолданбаны\\s+|приложения\\s+)?(?:аш|ашшы|ашыңыз|ашыңдар|ашсаңшы|ашсайшы|аша\\s+(?:сал|салшы|қой|қойшы|ғой)|ашып\\s+(?:бер|берші|беріңіз|беріңізші|жібер|жіберші|жіберіңіз|қой|қойшы|таста|тасташы)|открой(?:те)?|запусти(?:те)?|включи(?:те)?|open|launch)$")
        /** v22: «ватсапқа кір», «ватсапқа кірші», «ватсапқа кіріп бер», «телеграмға кіріп жіберші» (dative + кір). */
        private val NEG_CLOSE = rxI("(?:(?<!\\p{L})(?:don't|do\\s+not|dont)\\s+close(?!\\p{L})|(?<!\\p{L})не\\s+(?:надо\\s+)?закрыва\\p{L}*|(?<!\\p{L})жаппа\\p{L}*)")
        private val NEG_KIR = rxI("(?:(?<!\\p{L})кір(?:ме|меңіз|меңдер|мей|меймін)(?!\\p{L})|(?<!\\p{L})не\\s+(?:надо\\s+)?(?:заходи|заходить|входи|входить|войди)(?!\\p{L}))")
        private val OPEN_KIR = rxI("^(.+?)\\s+(?:кір|кірші|кіріңіз|кіріңізші|кірсеңші|кіріп\\s+(?:бер|берші|жібер|жіберші|көр|көрші)|кіре\\s+(?:сал|салшы|қой|қойшы))$")
        /** v22: «зайди в ватсап», «заходи в телеграм», «открой мне ватсап», «запусти-ка ютуб». */
        private val OPEN_RU = rxI("^(?:зайди(?:те)?|заходи|войди(?:те)?|открой(?:те)?(?:-ка)?(?:\\s+мне)?|запусти(?:те)?(?:-ка)?)\\s+(?:в\\s+|во\\s+)?(.+)$")

        // v21: offline screen navigation, reading and safe tap
        private val SCREEN_WORD = rxI("(?:экран|screen)")
        private val SCREEN_BACK = rxI("^(?:артқа\\s+қайт\\p{L}*|артқа\\s+шық\\p{L}*|артқа|назад|вернись\\s+назад|вернись|шаг\\s+назад|go\\s+back|back)$")
        private val SCREEN_HOME = rxI(
            "^(?:басты\\s+экран\\p{L}*(?:\\s+(?:шық\\p{L}*|қайт\\p{L}*|өт\\p{L}*|бар\\p{L}*))?|үй\\s+экраны\\p{L}*|" +
                "(?:(?:осы|мына|бұл)\\s+)?қолданба\\p{L}*\\s+жап\\p{L}*|(?:мұны|оны|осыны|бұны)\\s+жап\\p{L}*|жап(?:шы|ыңыз)?|" +
                "домой|на\\s+главный\\s+экран|главный\\s+экран|закрой(?:\\s+(?:это\\s+)?приложение)?|сверни(?:\\s+приложение)?|" +
                "go\\s+home|home\\s+screen|close(?:\\s+(?:the\\s+|this\\s+)?app)?)$"
        )
        /** v23: close a NAMED app (or «осы/бұл» app) -> Home. Negations are rejected earlier by NEGATED_ACTION / NEG_CLOSE. */
        private val CLOSE_APP = rxI(
            "^(?:(?:осы|мына|бұл|сол)\\s+)?[\\p{L}\\p{N}][\\p{L}\\p{N} .-]{0,40}?\\s+(?:жап(?:шы|ыңыз|ыңызшы|саңшы)?|" +
                "жауып\\s+(?:таста|тасташы|жібер|жіберші|қой|қойшы)|жаба\\s+(?:сал|салшы|қой|қойшы))$|" +
                "^(?:закрой(?:те)?|закрыть)\\s+(?:мне\\s+)?\\S.*$|^(?:please\\s+)?close\\s+(?:the\\s+)?\\S.*$"
        )
        private val SCREEN_RECENTS = rxI("^(?:соңғы\\s+қолданба\\p{L}*|ашық\\s+қолданба\\p{L}*|ашылған\\s+қолданба\\p{L}*|недавние\\s+приложения|открытые\\s+приложения|список\\s+приложений|recent\\s+apps|open\\s+apps|app\\s+switcher)$")
        private val SCREEN_SCROLL_DOWN = rxI("^(?:(?:экранды\\s+)?төмен(?:\\s+(?:түсір\\p{L}*|жылжыт\\p{L}*|қарай\\s+(?:жылжыт|түсір)\\p{L}*|сырғыт\\p{L}*))?|(?:про)?листай\\s+вниз|прокрути\\s+вниз|вниз|scroll\\s+down|page\\s+down)$")
        private val SCREEN_SCROLL_UP = rxI("^(?:(?:экранды\\s+)?жоғары(?:\\s+(?:көтер\\p{L}*|жылжыт\\p{L}*|қарай\\s+(?:жылжыт|көтер)\\p{L}*|сырғыт\\p{L}*))?|(?:про)?листай\\s+вверх|прокрути\\s+вверх|вверх|scroll\\s+up|page\\s+up)$")
        private val READ_SCREEN = rxI(
            "(?:экранда\\s+не\\s+(?:жазылған|бар|тұр|көрсетілген)|экранды\\s+оқы(?!(?:ма|май))\\p{L}*(?:\\s+бер\\p{L}*)?|" +
                "экрандағы\\p{L}*\\s+оқы(?!(?:ма|май))\\p{L}*|что\\s+(?:написано\\s+)?на\\s+экране|прочитай\\s+экран|озвучь\\s+экран|" +
                "read\\s+(?:the\\s+)?screen|what(?:'s|\\s+is|\\s+s)\\s+on\\s+(?:the\\s+)?screen)"
        )
        private val SCREEN_TAP_SOV = rxI("^(.+?)\\s+(?:батырмасын\\s+|түймесін\\s+|дегенді\\s+|деген\\s+батырманы\\s+)?(?:бас(?:шы|ыңыз)?|басып\\s+жібер\\p{L}*)$")
        private val SCREEN_TAP_SVO = rxI("^(?:нажми(?:\\s+на)?|кликни(?:\\s+(?:на|по))?|тапни(?:\\s+(?:на|по))?|tap(?:\\s+on)?|click(?:\\s+on)?|press)\\s+(.+)$")

        private val KK_NUM = mapOf("бір" to 1, "екі" to 2, "үш" to 3, "төрт" to 4, "бес" to 5, "алты" to 6, "жеті" to 7, "сегіз" to 8,
            "тоғыз" to 9, "он" to 10, "он бір" to 11, "он екі" to 12)
        private fun numeral(w: String): Int? = w.toIntOrNull() ?: KK_NUM[w]
        /** «таңертең жетіде оятшы», «кешке сегізде оят», «жеті жарымда оят». Group 1 = evening marker. */
        private val ALARM_KK = rxI(
            "^(?:(?:мені|маған|меня)\\s+)?(?:(?:таңертең|таңғы|ертемен|утром|утра)\\s+|(кешке|кешкі|кеште|вечером|вечера)\\s+|түнде\\s+)?(?:сағат\\s+)?" +
                "(\\d{1,2}|он\\s+екі|он\\s+бір|он|бір|екі|үш|төрт|бес|алты|жеті|сегіз|тоғыз)(?:\\s*-?(?:да|де|та|те|ға|ге|қа|ке))?(\\s+жарым(?:да|де)?)?\\s+" +
                "(?:оят\\p{L}*|оятқыш\\p{L}*|разбуди)(?:\\s+(?:қой\\p{L}*|бер\\p{L}*))*$"
        )

        /** Any WhatsApp-call verb, wherever it stands relative to the name. */
        private val WA_VERB = rxI(
            "(?:(?<!\\p{L})(?:по)?(?:звон|званд|звони)\\p{L}*|қоңырау\\s*(?:шал|сал|соқ)\\p{L}*|қонырау\\s*(?:шал|сал|соқ)\\p{L}*|" +
                "(?<!\\p{L})хабарлас\\p{L}*|(?<!\\p{L})шал(?:шы|ші|ыңыз)?(?!\\p{L})|(?<!\\p{L})(?:call|calling|ring)(?!\\p{L})|видео\\s*зван\\p{L}*|видео\\s*звон\\p{L}*|видео\\s*қоңырау|video\\s*call|вызов\\p{L}*)"
        )
        private val WA_NOT_CALL = rxI("(?<!\\p{L})(?:жаз\\p{L}*|напиши|ответь|reply|send|жібер\\p{L}*|write|text)(?!\\p{L})")

        /** «ватсаптан X-ке звандашы», «званда ватсаптан X», «позвони в ватсап X», «whatsapp video call X». */
        private fun trustedCmd(raw: String): LocalIntent? = when (val c = kz.utebayev.offlineassistant.core.contacts.TrustedCommands.parse(raw)) {
            is kz.utebayev.offlineassistant.core.contacts.TrustedCommands.Cmd.Add -> LocalIntent.TrustedAdd(c.name)
            is kz.utebayev.offlineassistant.core.contacts.TrustedCommands.Cmd.Remove -> LocalIntent.TrustedRemove(c.name)
            kz.utebayev.offlineassistant.core.contacts.TrustedCommands.Cmd.List -> LocalIntent.TrustedList
            null -> null
        }

        private val MAKE = rxI("(?<!"+"\\"+"p{L})(?:жасы|жаса(?:шы|ші|ңыз|ңызшы)?|сделай|сделайте)$")
        private val HINT_NOISE = rxI("^(?:(?:түн|ал|ендеше|енді|мына|міне|ну|так|дос)\\s+)+")

        /** A contact-like phrase + «жаса» with no call word and no messenger: ask what to do (the ViewModel checks the contact exists). */
        fun callHint(text: String): LocalIntent.CallHint? {
            if (!MAKE.containsMatchIn(text)) return null
            if (WA_VERB.containsMatchIn(text) || text.split(' ').contains("ватсап")) return null
            if (CALLS.containsMatchIn(text) || WA_NOT_CALL.containsMatchIn(text)) return null
            val body = HINT_NOISE.replace(MAKE.replace(text, "").trim(), "")
            val name = kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(body)
            val n = name.split(' ').filter { it.isNotEmpty() }
            if (n.isEmpty() || n.size > 3 || n.any { it.any(Char::isDigit) }) return null
            return LocalIntent.CallHint(name)
        }

        fun waCall(text: String): LocalIntent.WhatsAppCall? {
            if (!text.split(' ').contains("ватсап") || !WA_VERB.containsMatchIn(text)) return null
            if (CALLS.containsMatchIn(text) || WA_NOT_CALL.containsMatchIn(text)) return null
            if (Capability.isQuestion(text)) return null
            val name = kz.utebayev.offlineassistant.core.contacts.NameWords.cleanName(text)
            if (name.isBlank() || name == text.trim()) { if (name.isBlank()) return null }
            val video = Regex("видео|video").containsMatchIn(text)
            return LocalIntent.WhatsAppCall(name, video)
        }


    /** v23: new WhatsApp message to a contact (NOT a reply to an incoming one). */
    fun waMessage(origRaw: String): LocalIntent.WhatsAppMessage? {
        val o = origRaw.lowercase().replace('ё', 'е').replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?')
        if (!WA_WORD.containsMatchIn(o)) return null
        if (WA_VERB.containsMatchIn(o) && !WA_WRITE.containsMatchIn(o)) return null
        if (Regex("(?<!\\p{L})(?:жауап|ответь|reply)(?!\\p{L})").containsMatchIn(o)) return null
        for (rx in WA_MSG_PATTERNS) {
            val m = rx.matchEntire(o) ?: continue
            val name = m.groups["n"]?.value?.trim().orEmpty().trimEnd('-').let { if (it.contains('-')) stripDative(it) else it }
            var body = (m.groups as? kotlin.text.MatchNamedGroupCollection)?.let { g -> runCatching { g["t"]?.value }.getOrNull() }?.trim()?.trim(':', ',', '«', '»', '"', ' ')?.trim()
            if (body != null && (body.isEmpty() || MSG_FILLER.matches(body))) body = null
            val nn = name.split(' ').filter { it.isNotEmpty() }
            if (nn.isEmpty() || nn.size > 3 || name.any { it.isDigit() }) continue
            if (nn.any { WA_WORD.matches(it) }) continue
            return LocalIntent.WhatsAppMessage(name, body)
        }
        return null
    }

    private val WA_WORD = rxI("(?<!\\p{L})(?:ватсап\\p{L}*|уатсап\\p{L}*|вацап\\p{L}*|вотсап\\p{L}*|whats-?app\\p{L}*)(?!\\p{L})")
    private val WA_WRITE = rxI("(?<!\\p{L})(?:жаз\\p{L}*|жібер\\p{L}*|напиши\\p{L}*|отправ\\p{L}*|пиши|write|send|message|text)(?!\\p{L})")
    private val MSG_FILLER = rxI("^(?:хабарлама|хабар|сообщение|смс|sms|message|деп|деген)$")
    private val NAME = "(?<n>[\\p{L}][\\p{L}'-]*(?:\\s+[\\p{L}][\\p{L}'-]*){0,2})"
    private val NAME_NG = "(?<n>[\\p{L}][\\p{L}'-]*(?:\\s+[\\p{L}][\\p{L}'-]*){0,2}?)"
    private val DAT = "-?(?:ге|ға|ке|қа|не|на)"
    private val MSGW = "(?:хабарлама|хабар|сообщение|смс|sms|message)"
    private val KK_SEND = "(?:жаз|жазшы|жазыңыз|жазып\\s+(?:бер|берші|жібер|жіберші)|жібер|жіберші|жіберіңіз)"
    private val WA_MSG_PATTERNS: List<Regex> = listOf(
        // «ватсаптан берекеге: сәлем»
        rxI("^(?:ватсап\\p{L}*|whats-?app)\\s+" + NAME + DAT + "\\s*:\\s*(?<t>.+)$"),
        // «ватсаптан берекеге [мен келе жатырмын деп] [хабарлама] жаз[шы]»
        rxI("^(?:ватсап\\p{L}*|whats-?app)\\s+" + NAME + DAT + "\\s+(?:(?<t>.+?)\\s+деп\\s+)?(?:" + MSGW + "\\s+)?" + KK_SEND + "$"),
        // «берекеге ватсаптан [хабарлама] жаз»
        rxI("^" + NAME + DAT + "\\s+(?:ватсап\\p{L}*|whats-?app)\\s+(?:(?<t>.+?)\\s+деп\\s+)?(?:" + MSGW + "\\s+)?" + KK_SEND + "$"),
        // «напиши в ватсап береке[: привет]» / «отправь сообщение в ватсап береке привет»
        rxI("^(?:напиши|отправь|пошли)\\s+(?:" + MSGW + "\\s+)?(?:в\\s+)?(?:ватсап\\p{L}*|whats-?app)\\s+" + NAME + "$"),
        rxI("^(?:напиши|отправь|пошли)\\s+(?:" + MSGW + "\\s+)?(?:в\\s+)?(?:ватсап\\p{L}*|whats-?app)\\s+" + NAME_NG + "(?:\\s*[:,]\\s*|\\s+)(?<t>.+)$"),
        // «напиши береке в ватсап [привет]» / «отправь сообщение береке в ватсап»
        rxI("^(?:напиши|отправь|пошли)\\s+(?:" + MSGW + "\\s+)?" + NAME + "\\s+(?:в|во)\\s+(?:ватсап\\p{L}*|whats-?app)$"),
        rxI("^(?:напиши|отправь|пошли)\\s+(?:" + MSGW + "\\s+)?" + NAME_NG + "\\s+(?:в\\s+)?(?:ватсап\\p{L}*|whats-?app)(?:\\s*[:,]\\s*|\\s+)(?<t>.+)$"),
        // «whatsapp message bereke[: hi]» / «send a whatsapp message to bereke hi» / «write to bereke on whatsapp»
        rxI("^(?:send\\s+(?:a\\s+)?|write\\s+(?:a\\s+)?)?(?:whats-?app|ватсап)\\s+(?:message|msg)\\s+(?:to\\s+)?" + NAME + "$"),
        rxI("^(?:send\\s+(?:a\\s+)?|write\\s+(?:a\\s+)?)?(?:whats-?app|ватсап)\\s+(?:message|msg)\\s+(?:to\\s+)?" + NAME_NG + "(?:\\s*[:,]\\s*|\\s+)(?<t>.+)$"),
        rxI("^(?:send|write)\\s+(?:a\\s+)?(?:message\\s+)?(?:to\\s+)?" + NAME + "\\s+(?:on|in|via)\\s+(?:whats-?app)(?:\\s*[:,]\\s*|\\s+)?(?<t>.*)$"),
    )

    fun stripDative(name: String): String {
        val w = name.split(' ').toMutableList()
        if (w.isEmpty()) return name
        var last = w.last()
        val hy = last.lastIndexOf('-')
        if (hy > 0 && Regex("^(?:ге|ға|ке|қа|не|на)$").matches(last.substring(hy + 1))) last = last.substring(0, hy)
        else for (suf in listOf("ге", "ға", "ке", "қа", "не", "на")) {
            if (last.endsWith(suf) && last.length - 2 >= 3) { last = last.dropLast(2); break }
        }
        w[w.size - 1] = last
        return w.joinToString(" ")
    }

        fun normalizeNumber(s: String): String {
            val digits = s.filter { it.isDigit() }
            return if (s.trim().startsWith("+")) "+" + digits else digits
        }
    }
}
