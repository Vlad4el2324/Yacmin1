package com.yachmin.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

class MainActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("y", MODE_PRIVATE)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(48, 96, 48, 48)

        val t1 = TextView(this)
        t1.text = "Ключ Gemini"
        val key = EditText(this)
        key.setText(prefs.getString("key", ""))

        val t2 = TextView(this)
        t2.text = "Слово-будильник"
        val wake = EditText(this)
        wake.setText(prefs.getString("wake", "братан"))

        val go = Button(this)
        go.text = "Запустити"
        go.setOnClickListener {
            prefs.edit()
                .putString("key", key.text.toString().trim())
                .putString("wake", wake.text.toString().trim().lowercase())
                .apply()
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1
                )
            } else {
                startForegroundService(Intent(this, AssistantService::class.java))
            }
        }

        val stop = Button(this)
        stop.text = "Зупинити"
        stop.setOnClickListener { stopService(Intent(this, AssistantService::class.java)) }

        root.addView(t1)
        root.addView(key)
        root.addView(t2)
        root.addView(wake)
        root.addView(go)
        root.addView(stop)
        setContentView(root)
    }
}
