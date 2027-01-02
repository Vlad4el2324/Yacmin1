package com.yachmin.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import kotlin.math.sqrt

class AssistantService : Service() {
    private var speech: SpeechService? = null
    private var tts: TextToSpeech? = null
    private var active = false
    private var request = 0
    private var last = ""
    private var said = ""
    private var history = JSONArray()
    private val handler = Handler(Looper.getMainLooper())
    private val modelUrl = "https://alphacephei.com/vosk/models/vosk-model-small-uk-v3-small.zip"
    private val modelDir = "vosk-model-small-uk-v3-small"

    private val finish = Runnable {
        val t = last
        last = ""
        speech?.reset()
        handle(t)
    }
    private val sleep = Runnable {
        active = false
        history = JSONArray()
    }

    private val shake = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val x = e.values[0]
            val y = e.values[1]
            val z = e.values[2]
            val force = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
            if (force > 2.2f && tts?.isSpeaking == true) stopTalking()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            stopTalking()
            return START_STICKY
        }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("y", "Асистент", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getService(
            this, 0, Intent(this, AssistantService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "y")
            .setContentTitle("Ячмінь слухає")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(Notification.Action.Builder(null, "Стоп", pi).build())
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        if (tts != null) return START_STICKY

        val sm = getSystemService(SENSOR_SERVICE) as SensorManager
        sm.registerListener(shake, sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)

        tts = TextToSpeech(this) {
            tts?.language = Locale("uk", "UA")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onError(id: String?) { resume() }
                override fun onDone(id: String?) { resume() }
            })
        }
        Thread { load() }.start()
        return START_STICKY
    }

    private fun resume() {
        handler.postDelayed({
            if (tts?.isSpeaking != true) listen()
        }, 300)
    }

    private fun listen() {
        handler.removeCallbacks(finish)
        last = ""
        speech?.stop()
        speech?.startListening(listener)
        if (active) startSleep()
    }

    private fun startSleep() {
        handler.removeCallbacks(sleep)
        handler.postDelayed(sleep, 7000)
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
            if (tts?.isSpeaking == true) {
                if (isStop(text) && !said.contains("стоп")) stopTalking()
                return
            }
            if (text.isBlank() || text == last) return
            last = text
            handler.removeCallbacks(sleep)
            handler.removeCallbacks(finish)
            handler.postDelayed(finish, 800)
        }
        override fun onResult(h: String?) {
            handler.removeCallbacks(finish)
            last = ""
            handle(JSONObject(h ?: "{}").optString("text"))
        }
        override fun onFinalResult(h: String?) {}
        override fun onError(e: Exception?) {
            handler.postDelayed({ listen() }, 500)
        }
        override fun onTimeout() { listen() }
    }

    private fun isStop(text: String) = text.split(" ").contains("стоп")

    private fun stopTalking() {
        request++
        active = true
        said = ""
        tts?.stop()
        handler.postDelayed({ listen() }, 400)
    }

    private fun handle(text: String) {
        if (tts?.isSpeaking == true) return
        if (text.isBlank()) {
            if (active) startSleep()
            return
        }
        val wake = getSharedPreferences("y", MODE_PRIVATE)
            .getString("wake", "братан")!!.trim().lowercase()
        val i = text.indexOf(wake)
        if (!active && i < 0) return
        if (isStop(text)) {
            stopTalking()
            return
        }
        val cmd = if (i < 0) text else text.substring(i + wake.length).trim()
        active = true
        handler.removeCallbacks(sleep)
        if (cmd.isEmpty()) say("Слухаю", true) else ask(cmd)
    }

    private fun message(role: String, text: String) = JSONObject()
        .put("role", role)
        .put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun ask(q: String) {
        val id = ++request
        history.put(message("user", q))
        while (history.length() > 11) history.remove(0)
        val contents = JSONArray(history.toString())
        Thread {
            val r = gemini(contents)
            handler.post {
                if (id == request) {
                    if (r != null) history.put(message("model", r))
                    say(r ?: "Не вдалося отримати відповідь")
                }
            }
        }.start()
    }

    private fun gemini(contents: JSONArray): String? {
        return try {
            val key = getSharedPreferences("y", MODE_PRIVATE).getString("key", "")!!.trim()
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.doOutput = true
            val rule = JSONObject().put("text", "Відповідай українською, одним-двома реченнями, без посилань.")
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(rule)))
                .put("contents", contents)
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code != 200) return null
            val resp = conn.inputStream.bufferedReader().readText()
            JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .getString("text").replace("*", "")
        } catch (e: Exception) {
            null
        }
    }

    private fun say(t: String, pause: Boolean = false) {
        handler.post {
            said = t.lowercase()
            if (pause) speech?.setPause(true)
            tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "y")
        }
    }

    override fun onDestroy() {
        (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(shake)
        handler.removeCallbacks(finish)
        handler.removeCallbacks(sleep)
        speech?.shutdown()
        tts?.shutdown()
        super.onDestroy()
    }
}
