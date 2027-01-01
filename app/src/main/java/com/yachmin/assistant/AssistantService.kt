package com.yachmin.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream

class AssistantService : Service() {
    private var speech: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var waiting = false
    private var request = 0
    private val handler = Handler(Looper.getMainLooper())
    private val modelUrl = "https://alphacephei.com/vosk/models/vosk-model-small-uk-v3-small.zip"
    private val modelDir = "vosk-model-small-uk-v3-small"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("y", "Асистент", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "y")
            .setContentTitle("Ячмінь слухає")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        if (tts != null) return START_STICKY

        tts = TextToSpeech(this) {
            tts?.language = Locale("uk", "UA")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onError(id: String?) { resume(id) }
                override fun onDone(id: String?) { resume(id) }
            })
        }
        Thread { load() }.start()
        return START_STICKY
    }

    private fun resume(id: String?) {
        if (id != "p") return
        handler.post {
            speech?.reset()
            speech?.setPause(false)
        }
    }

    private fun load() {
        try {
            val target = File(filesDir, modelDir)
            val ready = File(filesDir, "model.ok")
            if (!ready.exists()) {
                target.deleteRecursively()
                say("Качаю мовну модель, зачекай")
                val conn = URL(modelUrl).openConnection() as HttpURLConnection
                ZipInputStream(conn.inputStream).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        val f = File(filesDir, e.name)
                        if (e.isDirectory) f.mkdirs() else {
                            f.parentFile?.mkdirs()
                            f.outputStream().use { out -> zip.copyTo(out) }
                        }
                        e = zip.nextEntry
                    }
                }
                ready.createNewFile()
            }
            val rec = Recognizer(Model(target.absolutePath), 16000f)
            handler.post {
                speech = SpeechService(rec, 16000f)
                speech?.startListening(listener)
                say("Я слухаю", true)
            }
        } catch (e: Exception) {
            say("Помилка запуску")
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(h: String?) {
            val text = JSONObject(h ?: "{}").optString("partial")
            if (isStop(text) && tts?.isSpeaking == true) stopTalking()
        }
        override fun onResult(h: String?) {
            handle(JSONObject(h ?: "{}").optString("text"))
        }
        override fun onFinalResult(h: String?) {}
        override fun onError(e: Exception?) {}
        override fun onTimeout() {}
    }

    private fun isStop(text: String) = text.split(" ").contains("стоп")

    private fun stopTalking() {
        request++
        waiting = false
        tts?.stop()
    }

    private fun handle(text: String) {
        if (text.isBlank()) return
        if (isStop(text)) {
            stopTalking()
            return
        }
        if (tts?.isSpeaking == true) return
        if (waiting) {
            waiting = false
            ask(text)
            return
        }
        val wake = getSharedPreferences("y", MODE_PRIVATE)
            .getString("wake", "братан")!!.trim().lowercase()
        val i = text.indexOf(wake)
        if (i < 0) return
        val cmd = text.substring(i + wake.length).trim()
        if (cmd.isEmpty()) {
            waiting = true
            say("Слухаю", true)
        } else ask(cmd)
    }

    private fun ask(q: String) {
        val id = ++request
        Thread {
            val r = gemini(q)
            handler.post { if (id == request) say(r) }
        }.start()
    }

    private fun gemini(q: String): String {
        return try {
            val key = getSharedPreferences("y", MODE_PRIVATE).getString("key", "")!!.trim()
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.doOutput = true
            val part = JSONObject().put("text", "Відповідай українською, коротко, без посилань. $q")
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code != 200) return "Помилка Gemini, код $code"
            val resp = conn.inputStream.bufferedReader().readText()
            JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .getString("text").replace("*", "")
        } catch (e: Exception) {
            "Не вдалося отримати відповідь"
        }
    }

    private fun say(t: String, pause: Boolean = false) {
        handler.post {
            if (pause) speech?.setPause(true)
            tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, if (pause) "p" else "a")
        }
    }

    override fun onDestroy() {
        speech?.shutdown()
        tts?.shutdown()
        super.onDestroy()
    }
}
