package kz.utebayev.offlineassistant.core.voice

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.identity.WakePhrases
import kz.utebayev.offlineassistant.core.llm.LearnedPhrases
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.ui.MainActivity
import org.vosk.Recognizer
import java.util.concurrent.Executors

/**
 * OPTIONAL, OFF by default. Microphone foreground service that listens offline for the wake phrase only.
 *
 * v18 voice guard:
 *  - its own AudioRecord loop (16 kHz PCM) feeds a Vosk grammar recognizer with word confidences, and keeps a ~3 s ring buffer;
 *  - [WakeFilter]: two-word phrase by default («Ей, Дос»), word confidence >= 0.80, never mid-sentence, debounced;
 *  - owner voice: when enrolled and enabled, the phrase audio must match the owner's voiceprint ([SpeakerVerifier]),
 *    otherwise the hit is ignored silently (no beep, no popup, no app launch);
 *  - after the beep ONE command is recorded; only a real command ([WakeCommandFilter]) is handed to the app, chatter is dropped;
 *  - «1 сағат үнсіз»: microphone fully off until [CoreSettings.wakeMutedUntilMs], then listening resumes by itself.
 * The command is NOT executed here: MainActivity's normal CommandRouter / ActionGate / biometric rules apply.
 * Everything is offline: core has no INTERNET permission.
 */
class WakeWordService : Service() {
    private var command: OfflineSpeechInput? = null
    private val main = Handler(Looper.getMainLooper())
    private val restart = Runnable { startGrammarIfIdle() }
    private val unmuteTick = Runnable { if (!muted()) unmute(auto = true) else scheduleUnmute() }
    private var paused = false
    @Volatile private var loopGen = 0
    private var looping = false
    private val cooldown = WakeCooldown()
    private var bgTts: TtsSpeaker? = null
    private var pendingBgSpeech: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_PAUSE -> { paused = true; main.removeCallbacks(restart); stopGrammar(); return START_NOT_STICKY }
            ACTION_RESUME -> { paused = false; main.removeCallbacks(restart); main.postDelayed(restart, 900); return START_NOT_STICKY }
            ACTION_MUTE_1H -> { mute(); return START_NOT_STICKY }
            ACTION_UNMUTE -> { unmute(auto = false); return START_NOT_STICKY }
            ACTION_UNMUTE_AUTO -> { if (!muted()) unmute(auto = true); return START_NOT_STICKY }
        }
        try {
            ensureChannel(this)
            val n = baseNotification(currentText(), muted()).build()
            if (Build.VERSION.SDK_INT >= 30) startForeground(ID_FG, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID_FG, n)
            if (muted()) scheduleUnmute() else startGrammarIfIdle()
        } catch (t: Throwable) {
            CrashHandler.recordNonFatal(this, "wake-word start", t)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun settings() = CoreSettings(this)
    private fun muted(): Boolean = WakeMute.isMuted(settings().wakeMutedUntilMs, System.currentTimeMillis())
    private fun listeningText(): String = kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.wake_listening_phrase, WakePhrases.display(settings().name, settings().twoWordWakeOnly).firstOrNull() ?: "")
    private fun currentText(): String =
        if (muted()) kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.wake_muted_notif, kz.utebayev.offlineassistant.core.voice.KkHarmony.dativeArg(kz.utebayev.offlineassistant.core.android.AppLang.current(this), WakeMute.clock(settings().wakeMutedUntilMs))) else listeningText()

    // ---------------- «1 сағат үнсіз» ----------------
    private fun mute() {
        val until = WakeMute.until(System.currentTimeMillis())
        settings().wakeMutedUntilMs = until
        main.removeCallbacks(restart)
        stopGrammar()
        command?.stop(); command = null
        updateNotification(currentText())
        scheduleUnmute()
    }

    private fun unmute(auto: Boolean) {
        settings().wakeMutedUntilMs = 0L
        main.removeCallbacks(unmuteTick)
        cancelUnmuteAlarm()
        updateNotification(listeningText())
        if (!auto || !paused) { main.removeCallbacks(restart); main.postDelayed(restart, 300) }
    }

    private fun unmutePending(): PendingIntent = PendingIntent.getService(this, 11,
        Intent(this, WakeWordService::class.java).setAction(ACTION_UNMUTE_AUTO), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Handler for the normal case, plus an inexact alarm in case the phone dozes (no special permission needed). */
    private fun scheduleUnmute() {
        val until = settings().wakeMutedUntilMs
        val left = WakeMute.remainingMs(until, System.currentTimeMillis())
        main.removeCallbacks(unmuteTick)
        main.postDelayed(unmuteTick, minOf(left + 500, 60_000L))
        runCatching { getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, unmutePending()) }
    }
    private fun cancelUnmuteAlarm() { runCatching { getSystemService(AlarmManager::class.java)?.cancel(unmutePending()) } }

    private fun model(): java.io.File? {
        val m = ModelCatalog.byId(settings().voiceLang) ?: return null
        val store = ModelStore(this)
        return if (store.isInstalled(m)) store.path(m) else null
    }

    // ---------------- wake loop ----------------
    private fun startGrammarIfIdle() {
        if (paused || looping || command != null) return
        if (muted()) { updateNotification(currentText()); scheduleUnmute(); return }
        if (SpeechActivity.micActive || SpeechActivity.isSpeaking) { main.postDelayed(restart, 1500); return }
        val path = model() ?: run { stopSelf(); return }
        val s = settings()
        val grammarWords = s.wakeGrammar.map { it.replace("\"", "") }.filter { it.isNotBlank() }
        val names = WakePhrases.nameForms(s.name)
        if (grammarWords.isEmpty() || names.isEmpty()) { stopSelf(); return }
        val grammar = (grammarWords + "[unk]").joinToString(",", "[", "]") { "\"" + it + "\"" }
        val twoWord = s.twoWordWakeOnly
        val vp = if (s.ownerVoiceEnabled) VoiceprintStore(this).load() else null
        val sens = if (s.ownerVoiceStrict) SpeakerVerifier.Sensitivity.STRICT else SpeakerVerifier.Sensitivity.NORMAL
        val gen = ++loopGen
        looping = true
        wakeExec.execute { runLoop(gen, path, grammar, names, twoWord, vp, sens) }
    }

    @SuppressLint("MissingPermission")
    private fun runLoop(gen: Int, path: java.io.File, grammar: String, names: List<String>, twoWord: Boolean,
                        vp: Voiceprint?, sens: SpeakerVerifier.Sensitivity) {
        var rec: Recognizer? = null
        var ar: AudioRecord? = null
        var woke = false
        var failed: Throwable? = null
        try {
            rec = Recognizer(VoskModels.get(path), SAMPLE_RATE.toFloat(), grammar).also { it.setWords(true) }
            if (gen != loopGen) return
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val a = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8000) * 2)
            ar = a
            if (a.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("mic_unavailable")
            a.startRecording()
            val ring = PcmRing(RING_SAMPLES)
            val buf = ShortArray(1600) // 100 ms
            while (gen == loopGen) {
                val n = a.read(buf, 0, buf.size)
                if (n < 0) throw IllegalStateException("mic_read_" + n)
                if (n == 0) continue
                ring.write(buf, n)
                if (!rec.acceptWaveForm(buf, n)) continue
                val d = WakeFilter.evaluate(VoskJson.words(rec.result), names, twoWord)
                if (d !is WakeFilter.Decision.Hit) continue
                if (!cooldown.tryAcquire(SystemClock.elapsedRealtime())) continue
                if (vp != null) {
                    val r = SpeakerVerifier.verify(ring.slice(d.startSec, d.endSec), vp, sens)
                    lastOwnerScore = r.score
                    if (!r.passed) continue // not the owner: ignore silently
                }
                woke = true
                break
            }
        } catch (t: Throwable) {
            failed = t
        } finally {
            ar?.let { runCatching { it.stop() }; runCatching { it.release() } }
            rec?.let { runCatching { it.close() } }
        }
        val err = failed
        main.post {
            if (gen != loopGen) return@post
            looping = false
            when {
                err != null -> { CrashHandler.recordNonFatal(this, "wake-word", err); main.postDelayed(restart, 5000) }
                woke -> onWake()
            }
        }
    }

    private fun stopGrammar() { loopGen++; looping = false }

    /** Wake phrase heard (and owner verified): listen for one command right away (never while TTS speaks). */
    private fun onWake() {
        stopGrammar()
        if (SpeechActivity.micActive || muted()) { main.postDelayed(restart, 2000); return }
        val path = model() ?: return
        SpeechActivity.stopAllSpeech()
        SpeechActivity.micActive = true
        updateNotification(kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.voice_listening))
        main.postDelayed({
            Beep.play()
            main.postDelayed({
                val input = SpeechEngines.create(this, path).also { command = it }
                input.listenOnce(
                    onPartial = { updateNotification(kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.voice_listening) + " " + it) },
                    onFinal = { raw ->
                        endCommand()
                        if (isActionable(raw)) {
                            val run = Runnable {
                                val handled = try {
                                    BackgroundCommandRunner.tryRun(this, raw) { msg -> speakInBackground(msg) }
                                } catch (t: Throwable) {
                                    // v22: never swallow silently; log and fall back to the UI path.
                                    kz.utebayev.offlineassistant.core.crash.CrashHandler.recordNonFatal(this, "WakeWordService.background", t)
                                    false
                                }
                                if (!handled) VoiceDelivery.deliver(this, raw, fromWakeWord = true)
                            }
                            if (Looper.myLooper() == Looper.getMainLooper()) run.run() else main.post(run)
                        }
                    },
                    onError = { endCommand() },
                )
            }, Beep.AFTER_BEEP_MS)
        }, SpeechActivity.quietWaitMs())
    }

    /** Only a real command opens the app; casual talk after a (false) wake is dropped without a word. */
    private fun isActionable(raw: String): Boolean = runCatching {
        val wake = settings().wakeWords
        val learned = LearnedPhrases(
            load = { getSharedPreferences("llm_learned", 0).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() },
            save = {},
        )
        WakeCommandFilter.isActionable(raw, wake) { t -> IntentParser().parse(t) ?: learned.lookup(t) }
    }.getOrDefault(false)

    /** v21: speak confirmation for a headless background command without waking on our own voice. */
    private fun speakInBackground(text: String) {
        if (text.isBlank()) return
        val loc = when (settings().voiceLang) {
            "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH
        }
        val existing = bgTts
        if (existing != null && existing.isAvailable) {
            existing.setLocale(loc)
            existing.speak(text)
            return
        }
        pendingBgSpeech = text
        if (existing == null) {
            bgTts = runCatching {
                TtsSpeaker(this, loc) {
                    val pending = pendingBgSpeech; pendingBgSpeech = null
                    if (pending != null) main.post { bgTts?.speak(pending) }
                }
            }.getOrNull()
        }
    }

    private fun endCommand() {
        command?.stop(); command = null
        SpeechActivity.micActive = false
        updateNotification(currentText())
        main.postDelayed(restart, 1500)
    }

    private fun updateNotification(text: String) {
        runCatching { getSystemService(NotificationManager::class.java).notify(ID_FG, baseNotification(text, muted()).build()) }
    }

    private fun baseNotification(text: String, isMuted: Boolean): NotificationCompat.Builder {
        val stop = PendingIntent.getService(this, 8, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 10, Intent(this, WakeWordService::class.java)
            .setAction(if (isMuted) ACTION_UNMUTE else ACTION_MUTE_1H), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CH_WAKE).setSmallIcon(R.drawable.ic_app)
            .setContentTitle(kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.wake_title)).setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.wake_stop), stop)
            .addAction(0, kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(if (isMuted) R.string.wake_resume_now else R.string.wake_mute_1h), toggle)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        stopGrammar()
        cancelUnmuteAlarm()
        if (command != null) { command?.stop(); command = null; SpeechActivity.micActive = false }
        runCatching { bgTts?.shutdown() }; bgTts = null; pendingBgSpeech = null
        super.onDestroy()
    }

    companion object {
        const val CH_WAKE = "wake"
        const val CH_WAKE_HIT = "wake_hit"
        private const val ID_FG = 4101
        const val SAMPLE_RATE = 16000
        /** ~3 s of audio kept for the owner-voice check. */
        const val RING_SAMPLES = SAMPLE_RATE * 3
        const val ACTION_STOP = "kz.utebayev.offlineassistant.core.WAKE_STOP"
        const val ACTION_PAUSE = "kz.utebayev.offlineassistant.core.WAKE_PAUSE"
        const val ACTION_RESUME = "kz.utebayev.offlineassistant.core.WAKE_RESUME"
        const val ACTION_MUTE_1H = "kz.utebayev.offlineassistant.core.WAKE_MUTE_1H"
        const val ACTION_UNMUTE = "kz.utebayev.offlineassistant.core.WAKE_UNMUTE"
        private const val ACTION_UNMUTE_AUTO = "kz.utebayev.offlineassistant.core.WAKE_UNMUTE_AUTO"
        private val wakeExec = Executors.newSingleThreadExecutor()
        /** Last owner-voice similarity seen by the wake loop (diagnostics only). */
        @Volatile var lastOwnerScore: Double = -1.0

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(CH_WAKE, kz.utebayev.offlineassistant.core.android.AppLang.context(ctx).getString(R.string.wake_title), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_WAKE_HIT, kz.utebayev.offlineassistant.core.android.AppLang.context(ctx).getString(R.string.wake_hit_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        /** Must be called while the app is in the foreground (Android 14 rule for microphone services). */
        fun start(ctx: Context) = runCatching { ctx.startForegroundService(Intent(ctx, WakeWordService::class.java)) }
        fun stop(ctx: Context) = runCatching { ctx.stopService(Intent(ctx, WakeWordService::class.java)) }
        private fun send(ctx: Context, action: String) {
            if (!CoreSettings(ctx).wakeWordEnabled) return
            runCatching { ctx.startService(Intent(ctx, WakeWordService::class.java).setAction(action)) }
        }
        fun pause(ctx: Context) = send(ctx, ACTION_PAUSE)
        fun resume(ctx: Context) = send(ctx, ACTION_RESUME)
        fun mute1h(ctx: Context) = send(ctx, ACTION_MUTE_1H)
        fun unmute(ctx: Context) = send(ctx, ACTION_UNMUTE)
    }
}

/** Hands a spoken command to the app UI, where the normal gate applies. Nothing is executed here. */
object VoiceDelivery {
    private const val ID_CMD = 4102

    fun intent(ctx: Context, raw: String, fromWakeWord: Boolean = false): Intent = Intent(ctx, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_VOICE_TEXT, raw)
        .putExtra(MainActivity.EXTRA_FROM_WAKE_WORD, fromWakeWord)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun deliver(ctx: Context, raw: String, fromWakeWord: Boolean = false) {
        // Opening the app from the background needs "Display over other apps" (Xiaomi: "pop-up windows in background").
        val canOpen = android.provider.Settings.canDrawOverlays(ctx)
        if (canOpen && runCatching { ctx.startActivity(intent(ctx, raw, fromWakeWord)) }.isSuccess) return
        val pi = PendingIntent.getActivity(ctx, 9, intent(ctx, raw, fromWakeWord), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, WakeWordService.CH_WAKE_HIT).setSmallIcon(R.drawable.ic_app)
            .setContentTitle(CoreSettings(ctx).name ?: kz.utebayev.offlineassistant.core.android.AppLang.context(ctx).getString(R.string.app_name))
            .setContentText(kz.utebayev.offlineassistant.core.android.AppLang.context(ctx).getString(R.string.wake_command_notif, raw))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setContentIntent(pi).setAutoCancel(true).setTimeoutAfter(120_000).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(ID_CMD, n) }
    }
}
