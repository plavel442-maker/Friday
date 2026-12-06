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
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Friday की बैकग्राउंड सर्विस।
 * 1) "Wake up Friday" सुनती रहती है
 * 2) वेक होने पर एक कमांड सुनती है (हिंदी/बंगाली/मराठी/अंग्रेज़ी)
 * 3) कमांड चला देती है (अभी: टॉर्च ऑन/ऑफ)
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

    private lateinit var cameraManager: CameraManager
    private var torchId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        torchId = cameraManager.cameraIdList.firstOrNull { id ->
            val c = cameraManager.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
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
                    beep()
                    toast("हाँ बोलिए, मैं सुन रहा हूँ")
                    failedAttempts = 0
                    startCommandListening()
                } else {
                    restartWakeSoon(300)
                }
            } else {
                toast("सुना: " + texts.joinToString(" | "))
                val cmd = texts.map { CommandParser.parse(it) }.firstOrNull { it != Command.NONE }
                if (cmd != null) {
                    execute(cmd)
                    restartWakeSoon(600)
                } else {
                    retryCommandOrGiveUp()
                }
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
            beep()
            startCommandListening()
        } else {
            toast("कमांड समझ नहीं आया")
            restartWakeSoon(500)
        }
    }

    private fun restartWakeSoon(delayMs: Long) {
        if (stopped) return
        handler.postDelayed({ startWakeListening() }, delayMs)
    }

    // ---------- कमांड चलाना ----------

    private fun execute(cmd: Command) {
        when (cmd) {
            Command.TORCH_ON -> setTorch(true)
            Command.TORCH_OFF -> setTorch(false)
            Command.NONE -> {}
        }
    }

    private fun setTorch(on: Boolean) {
        val id = torchId
        if (id == null) {
            toast("इस फोन में फ्लैश नहीं मिला")
            return
        }
        try {
            cameraManager.setTorchMode(id, on)
            toast(if (on) "टॉर्च चालू" else "टॉर्च बंद")
        } catch (e: Exception) {
            toast("टॉर्च चलाने में दिक्कत आई")
        }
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
        super.onDestroy()
    }
}
