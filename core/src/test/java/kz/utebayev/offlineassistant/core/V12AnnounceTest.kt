package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import org.junit.Assert.assertEquals
import org.junit.Test

class V12AnnounceTest {
    private val p = IntentParser()

    @Test fun ownerPhraseTurnsAnnounceOnNotMessageList() {
        listOf("ендеше қарап отыр, ватсаптан хабар келсе кімнен келгенін айт",
            "Ендеше қарап отыр, ватсаптан хабар келсе кімнен келгенін айт.",
            "ватсаптан хабар келсе кімнен келгенін айт",
            "хабар келсе айт", "хабар келсе хабарла", "хабар келгенде кімнен екенін айтшы",
            "ватсапты қарап отыр", "ватсапқа хабар жазса бақылап отыр", "хабарларды бақылап отыр",
            "следи за ватсапом", "следи за сообщениями в whatsapp", "сообщи когда придёт сообщение в ватсап",
            "сообщи, когда придет сообщение", "скажи когда напишут")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(true), p.parse(it)) }
    }

    @Test fun opposites() {
        listOf("айтпа", "хабар келсе айтпа", "ватсап хабарын айтпа", "ватсап хабарларын айтуды тоқтат", "хабарды қарап отырма",
            "хабар келсе айтып отырма", "хабарлауды тоқтат", "не следи за сообщениями", "перестань следить за ватсапом", "не сообщай")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(false), p.parse(it)) }
    }

    @Test fun listQuestionsStillWin() {
        listOf("ватсапқа кім жазды", "әзірге ватсап хабары бар ма", "whatsapp-қа хабарлама келді ме?")
            .forEach { assertEquals(it, LocalIntent.ListMessages, p.parse(it)) }
    }

    @Test fun vagueWordsWithoutMessagingContextAreNotAnnounce() {
        listOf("қарап отыр", "тоқтат", "следи").forEach {
            val r = p.parse(it)
            assertEquals(it, false, r is LocalIntent.SetAnnounce)
        }
    }
}
