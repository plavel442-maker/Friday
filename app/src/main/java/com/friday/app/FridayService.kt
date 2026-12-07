package com.friday.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.Locale

/**
 * Friday की बैकग्राउंड सर्विस।
 * 1) "Wake up Friday" सुनती रहती है
 * 2) वेक होने पर एक कमांड सुनती है (हिंदी/बंगाली/मराठी/अंग्रेज़ी)
 * 3) कमांड चलाती है (टॉर्च ऑन/ऑफ, कोई भी ऐप खोलना) और बोलकर जवाब देती है
 */
class FridayService : Service() {

    companion object {
        const val ACTION_STOP = "com.friday.app.STOP"
        @Volatile var running = false
        private const val CHANNEL_ID = "friday_channel"
        private const val NOTIF_ID = 1
        private val commandLangs = listOf("hi-IN", "bn-IN", "mr-IN", "en-IN")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var waitingForCommand = false
    private var failedAttempts = 0
    private var stopped = false
    private var lastLang = "hi-IN"

    private lateinit var cameraManager: CameraManager
    private var torchId: String? = null
    private lateinit var launcher: AppLauncher

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var pendingAfterSpeech: (() -> Unit)? = null
    private var speechId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        launcher = AppLauncher(this)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        torchId = cameraManager.cameraIdList.firstOrNull { id ->
            val c = cameraManager.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { handler.post { finishSpeech() } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { handler.post { finishSpeech() } }
                })
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("इस फोन में Google Speech सर्विस नहीं मिली। Google ऐप अपडेट करें।")
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        stopped = false
        startWakeListening()
        return START_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Friday", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, FridayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Friday सुन रहा है")
            .setContentText("\"Wake up Friday\" बोलिए")
            .setContentIntent(openApp)
            .addAction(0, "बंद करो", stop)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notif, type)
    }

    // ---------- सुनना ----------

    private fun startWakeListening() {
        waitingForCommand = false
        listen("en-IN", detectLanguages = false)
    }

    private fun startCommandListening() {
        waitingForCommand = true
        val lang = commandLangs[failedAttempts % commandLangs.size]
        listen(lang, detectLanguages = true)
    }

    private fun listen(language: String, detectLanguages: Boolean) {
        if (stopped) return
        handler.post {
            if (stopped) return@post
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(listener)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                if (detectLanguages && Build.VERSION.SDK_INT >= 33) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                    putStringArrayListExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                        ArrayList(commandLangs)
                    )
                }
            }
            recognizer?.startListening(intent)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onResults(results: android.os.Bundle?) {
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
            if (!waitingForCommand) {
                if (texts.any { CommandParser.isWakeUp(it) }) {
                    failedAttempts = 0
                    toast("हाँ बोलिए, मैं सुन रहा हूँ")
                    // पहले जवाब बोलेगा, फिर कमांड सुनेगा (ताकि अपनी ही आवाज़ न सुन ले)
                    speak(phrase("wake", lastLang), lastLang, fallbackBeep = true) { startCommandListening() }
                } else {
                    restartWakeSoon(300)
                }
            } else {
                toast("सुना: " + texts.joinToString(" | "))
                handleCommand(texts)
            }
        }

        override fun onError(error: Int) {
            if (stopped) return
            if (waitingForCommand) {
                toast("एरर कोड: $error")
                if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    restartWakeSoon(500) // कुछ बोला ही नहीं
                } else {
                    retryCommandOrGiveUp()
                }
            } else {
                val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500L else 400L
                restartWakeSoon(delay)
            }
        }

        override fun onReadyForSpeech(params: android.os.Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: android.os.Bundle?) {}
        override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
    }

    private fun retryCommandOrGiveUp() {
        failedAttempts++
        if (failedAttempts < 3) {
            toast("समझ नहीं आया, फिर से बोलिए")
            speak(phrase("again", lastLang), lastLang, fallbackBeep = true) { startCommandListening() }
        } else {
            toast("कमांड समझ नहीं आया")
            speak(phrase("giveup", lastLang), lastLang) { restartWakeSoon(300) }
        }
    }

    private fun restartWakeSoon(delayMs: Long) {
        if (stopped) return
        handler.postDelayed({ startWakeListening() }, delayMs)
    }

    // ---------- कमांड चलाना ----------

    private fun handleCommand(texts: List<String>) {
        // 1) टॉर्च
        for (t in texts) {
            val cmd = CommandParser.parse(t)
            if (cmd != Command.NONE) {
                val lang = detectLang(t)
                lastLang = lang
                val ok = setTorch(cmd == Command.TORCH_ON)
                val key = when {
                    !ok -> "torch_fail"
                    cmd == Command.TORCH_ON -> "torch_on"
                    else -> "torch_off"
                }
                speak(phrase(key, lang), lang) { restartWakeSoon(300) }
                return
            }
        }
        // 2) ऐप खोलना
        for (t in texts) {
            val app = launcher.findApp(t)
            if (app != null) {
                val lang = detectLang(t)
                lastLang = lang
                val ok = launcher.launch(app)
                toast(if (ok) "${app.label} खोल रहा हूँ" else "${app.label} नहीं खुल पाया")
                val key = if (ok) "opening" else "open_fail"
                speak(phrase(key, lang, app.label), lang) { restartWakeSoon(300) }
                return
            }
        }
        // 3) "खोलो" बोला पर ऐप नहीं मिला
        val openText = texts.firstOrNull { launcher.isOpenIntent(it) }
        if (openText != null) {
            val lang = detectLang(openText)
            lastLang = lang
            toast("ऐप नहीं मिला")
            speak(phrase("app_not_found", lang), lang) { restartWakeSoon(300) }
            return
        }
        retryCommandOrGiveUp()
    }

    private fun setTorch(on: Boolean): Boolean {
        val id = torchId
        if (id == null) {
            toast("इस फोन में फ्लैश नहीं मिला")
            return false
        }
        return try {
            cameraManager.setTorchMode(id, on)
            toast(if (on) "टॉर्च चालू" else "टॉर्च बंद")
            true
        } catch (e: Exception) {
            toast("टॉर्च चलाने में दिक्कत आई")
            false
        }
    }

    // ---------- बोलकर जवाब ----------

    private fun detectLang(text: String): String = when {
        text.any { it in '\u0980'..'\u09FF' } -> "bn-IN"
        text.contains("करा") || text.contains("सुरू") || text.contains("उघडा") -> "mr-IN"
        text.any { it in '\u0900'..'\u097F' } -> "hi-IN"
        else -> "en-IN"
    }

    private fun phrase(key: String, lang: String, arg: String = ""): String = when (key) {
        "wake" -> when (lang) {
            "bn-IN" -> "হ্যাঁ, বলুন"
            "mr-IN" -> "हो, सांगा"
            "en-IN" -> "Yes, I'm listening"
            else -> "जी, बोलिए"
        }
        "again" -> when (lang) {
            "bn-IN" -> "বুঝতে পারিনি, আবার বলুন"
            "mr-IN" -> "समजलं नाही, पुन्हा सांगा"
            "en-IN" -> "Sorry, say that again"
            else -> "समझ नहीं आया, फिर से बोलिए"
        }
        "giveup" -> when (lang) {
            "bn-IN" -> "দুঃখিত, বুঝতে পারলাম না"
            "mr-IN" -> "माफ करा, समजलं नाही"
            "en-IN" -> "Sorry, I could not understand"
            else -> "माफ़ कीजिए, समझ नहीं पाया"
        }
        "torch_on" -> when (lang) {
            "bn-IN" -> "টর্চ চালু করেছি"
            "mr-IN" -> "टॉर्च सुरू केली"
            "en-IN" -> "Torch is on"
            else -> "टॉर्च चालू कर दी"
        }
        "torch_off" -> when (lang) {
            "bn-IN" -> "টর্চ বন্ধ করেছি"
            "mr-IN" -> "टॉर्च बंद केली"
            "en-IN" -> "Torch is off"
            else -> "टॉर्च बंद कर दी"
        }
        "torch_fail" -> when (lang) {
            "bn-IN" -> "টর্চ চালানো গেল না"
            "mr-IN" -> "टॉर्च चालू करता आली नाही"
            "en-IN" -> "I could not use the torch"
            else -> "टॉर्च नहीं चला पाया"
        }
        "opening" -> when (lang) {
            "bn-IN" -> "$arg খুলছি"
            "mr-IN" -> "$arg उघडत आहे"
            "en-IN" -> "Opening $arg"
            else -> "$arg खोल रहा हूँ"
        }
        "open_fail" -> when (lang) {
            "bn-IN" -> "$arg খোলা গেল না"
            "mr-IN" -> "$arg उघडता आलं नाही"
            "en-IN" -> "I could not open $arg"
            else -> "$arg नहीं खुल पाया"
        }
        "app_not_found" -> when (lang) {
            "bn-IN" -> "অ্যাপটা খুঁজে পাইনি"
            "mr-IN" -> "अ‍ॅप सापडलं नाही"
            "en-IN" -> "I could not find that app"
            else -> "वो ऐप नहीं मिला"
        }
        else -> ""
    }

    /** बोलता है, और बोलना ख़त्म होने के बाद `then` चलाता है। */
    private fun speak(text: String, lang: String, fallbackBeep: Boolean = false, then: () -> Unit) {
        val engine = tts
        var canSpeak = ttsReady && engine != null && text.isNotEmpty()
        if (canSpeak) {
            val r = engine!!.setLanguage(Locale.forLanguageTag(lang))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) canSpeak = false
        }
        if (!canSpeak) {
            if (fallbackBeep) beep()
            handler.postDelayed({ if (!stopped) then() }, 300)
            return
        }
        val id = ++speechId
        pendingAfterSpeech = then
        engine!!.speak(text, TextToSpeech.QUEUE_FLUSH, null, "friday_$id")
        // सुरक्षा: अगर बोलना ख़त्म होने की खबर न आए तो भी आगे बढ़ें
        handler.postDelayed({ if (id == speechId) finishSpeech() }, 7000)
    }

    private fun finishSpeech() {
        val cb = pendingAfterSpeech ?: return
        pendingAfterSpeech = null
        if (!stopped) cb()
    }

    // ---------- छोटे हेल्पर ----------

    private fun beep() {
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (_: Exception) {}
    }

    private fun toast(msg: String) {
        handler.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        stopped = true
        running = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
