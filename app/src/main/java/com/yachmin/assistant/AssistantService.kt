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
    private val handler = Handler(Looper.getMainLooper())
    private val modelUrl = "https://alphacephei.com/vosk/models/vosk-model-small-uk-v3-small.zip"
    private val modelDir = "vosk-model-small-uk-v3-small"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("y", "Ячмінь", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "y")
            .setContentTitle("Ячмінь слухає")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

        tts = TextToSpeech(this) {
            tts?.language = Locale("uk", "UA")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onError(id: String?) { handler.post { speech?.setPause(false) } }
                override fun onDone(id: String?) { handler.post { speech?.setPause(false) } }
            })
        }
        Thread { init() }.start()
        return START_STICKY
    }

    private fun init() {
        try {
            val target = File(filesDir, modelDir)
            if (!target.exists()) {
                say("Качаю мовну модель, зачекай хвилинку")
                val conn = URL(modelUrl).openConnection() as HttpURLConnection
                ZipInputStream(conn.inputStream).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        val f = File(filesDir, e.name)
                        if (e.isDirectory) f.mkdirs() else {
                            f.parentFile?.mkdirs()
                            f.outputStream().use { zip.copyTo(it) }
                        }
                        e = zip.nextEntry
                    }
                }
            }
            val model = Model(target.absolutePath)
            val rec = Recognizer(model, 16000f)
            handler.post {
                speech = SpeechService(rec, 16000f)
                speech?.startListening(listener)
                say("Я слухаю")
            }
        } catch (e: Exception) {
            say("Помилка запуску: " + e.message)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(h: String?) {}
        override fun onFinalResult(h: String?) {}
        override fun onError(e: Exception?) {}
        override fun onTimeout() {}
        override fun onResult(h: String?) {
            val text = JSONObject(h ?: "{}").optString("text")
            handle(text)
        }
    }

    private fun handle(text: String) {
        if (text.isBlank()) return
        if (waiting) {
            waiting = false
            ask(text)
            return
        }
        val wake = getSharedPreferences("y", MODE_PRIVATE).getString("wake", "братан") ?: "братан"
        val i = text.indexOf(wake)
        if (i < 0) return
        val cmd = text.substring(i + wake.length).trim()
        if (cmd.isEmpty()) {
            waiting = true
            say("Слухаю")
        } else ask(cmd)
    }

    private fun ask(q: String) {
        Thread {
            val r = try { gemini(q) } catch (e: Exception) { "Не вийшло: " + e.message }
            say(r)
        }.start()
    }

    private fun gemini(q: String): String {
        val key = getSharedPreferences("y", MODE_PRIVATE).getString("key", "") ?: ""
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$key")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        val prompt = "Відповідай українською, коротко, одним-двома реченнями, без markdown. Питання: $q"
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
        )
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val resp = conn.inputStream.bufferedReader().readText()
        return JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
            .getString("text").replace("*", "")
    }

    private fun say(t: String) {
        handler.post {
            speech?.setPause(true)
            tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "u")
        }
    }

    override fun onDestroy() {
        speech?.shutdown()
        tts?.shutdown()
        super.onDestroy()
    }
}
