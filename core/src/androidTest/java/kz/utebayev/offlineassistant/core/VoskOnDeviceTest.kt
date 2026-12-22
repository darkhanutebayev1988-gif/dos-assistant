package kz.utebayev.offlineassistant.core

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kz.utebayev.offlineassistant.core.gateway.GatewayClient
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.voice.ModelCatalog
import kz.utebayev.offlineassistant.core.voice.ModelStore
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.VoskJson
import kz.utebayev.offlineassistant.ipc.IpcContract
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/** On-device: gateway download -> provider -> core SHA re-check -> unzip -> Vosk native recognition. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class VoskOnDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val en = ModelCatalog.byId("en")!!

    private fun gatewayInstalled() = runCatching { ctx.packageManager.getPackageInfo(IpcContract.GATEWAY_PACKAGE, 0) }.isSuccess

    @Test fun a_gatewayDownloadsVerifiedModelAndCoreInstallsIt() {
        assumeTrue("gateway not installed", gatewayInstalled())
        val store = ModelStore(ctx)
        if (store.isInstalled(en)) store.installer.delete(en)
        runBlocking {
            val sha = GatewayClient(ctx).downloadModel("en") { _, _ -> }
            assertTrue(sha == en.sha256)
        }
        store.importFromGateway(en) {}
        assertTrue(store.isInstalled(en))
        assertTrue(File(store.path(en), "am/final.mdl").isFile)
    }

    @Test fun b_voskRecognizesOnDevice() {
        val store = ModelStore(ctx)
        assumeTrue("model not installed", store.isInstalled(en))
        val wav = File(ctx.filesDir, "test-input/en_test.wav")
        assumeTrue("no test wav", wav.isFile)
        val model = Model(store.path(en).absolutePath)
        val rec = Recognizer(model, 16000f)
        val bytes = wav.readBytes()
        var i = 44
        while (i < bytes.size) { val n = minOf(4096, bytes.size - i); rec.acceptWaveForm(bytes.copyOfRange(i, i + n), n); i += n }
        val text = VoskJson.text(rec.finalResult)
        rec.close(); model.close()
        val normalized = VoiceText.normalize(text)
        Log.i("VoskOnDeviceTest", "recognized='" + text + "' normalized='" + normalized + "' intent=" + IntentParser().parse(normalized))
        assertTrue("recognized: " + text, text.contains("alarm") || text.contains("seven"))
    }
}
