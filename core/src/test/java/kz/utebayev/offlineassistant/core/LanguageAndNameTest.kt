package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.voice.ReplyLang
import kz.utebayev.offlineassistant.core.voice.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageAndNameTest {
    @Test fun detectsReplyLanguage() {
        assertEquals("kk", ReplyLang.detect("оятқыш 7:30", "ru"))
        assertEquals("kk", ReplyLang.detect("Telegram аш", "ru"))
        assertEquals("ru", ReplyLang.detect("поставь будильник на 7", "kk"))
        assertEquals("ru", ReplyLang.detect("что такое мигрень", "kk"))
        assertEquals("en", ReplyLang.detect("what is migraine", "kk"))
        assertEquals("ru", ReplyLang.detect("дос", "ru"))
        assertEquals("kk", ReplyLang.detect("дос", "kk"))
        assertEquals("(Ответь по-русски, кратко.)", ReplyLang.cloudInstruction("ru"))
    }

    @Test fun spokenAlarmsInThreeLanguages() {
        val p = kz.utebayev.offlineassistant.core.policy.IntentParser()
        val w = AssistantNames.wakeWordsFor("Dos")
        fun alarm(said: String) = p.parse(VoiceText.normalize(said, w)) as? kz.utebayev.offlineassistant.core.policy.LocalIntent.SetAlarm
        assertEquals(7 to 0, alarm("оятқыш жетіде")!!.let { it.hour to it.minute })
        assertEquals(7 to 30, alarm("оятқыш жеті отызда")!!.let { it.hour to it.minute })
        assertEquals(7 to 30, alarm("будильник на семь тридцать")!!.let { it.hour to it.minute })
        assertEquals(7 to 0, alarm("разбуди в 7")!!.let { it.hour to it.minute })
        assertEquals(7 to 30, alarm("alarm 7:30")!!.let { it.hour to it.minute })
        assertEquals(7 to 30, alarm("alarm seven thirty")!!.let { it.hour to it.minute })
        assertEquals(6 to 45, alarm("дос оятқыш алты қырық бесте")!!.let { it.hour to it.minute })
        assertEquals(null, alarm("оятқыш жеті отызда")!!.label)
    }

    @Test fun bareNameIsFuzzy() {
        val w = AssistantNames.wakeWordsFor("Dos")
        for (said in listOf("дос", "тос", "Dos", "доз", "дос дос", "Дос!")) assertTrue(said, VoiceText.isBareName(said, w))
        assertFalse(VoiceText.isBareName("дос оятқыш", w))
        assertFalse(VoiceText.isBareName("сәлем", w))
        assertFalse(VoiceText.isBareName("", w))
        assertEquals("оятқыш 7-де", VoiceText.normalize("тос оятқыш жетіде", w))
    }
}
