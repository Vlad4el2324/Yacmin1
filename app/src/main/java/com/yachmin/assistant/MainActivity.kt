package com.yachmin.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

object Progress {
    const val IDLE = -1
    const val SPIN = -2
    const val ERROR = -3
    const val READY = 101
    @Volatile var percent = IDLE
}

class MainActivity : android.app.Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var circle: ProgressBar
    private lateinit var bar: ProgressBar

    private val update = object : Runnable {
        override fun run() {
            val p = Progress.percent
            circle.visibility = if (p == Progress.SPIN) View.VISIBLE else View.GONE
            bar.visibility = if (p in 0..100) View.VISIBLE else View.GONE
            if (p in 0..100) bar.progress = p
            status.text = when {
                p == Progress.SPIN -> "Запускаюсь…"
                p == Progress.ERROR -> "Помилка. Тисни «Зупинити» і запусти ще раз"
                p == Progress.READY -> "✅ Слухаю"
                p >= 0 -> "Качаю модель: $p%"
                else -> "Вимкнено"
            }
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        val prefs = getSharedPreferences("y", MODE_PRIVATE)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(48, 96, 48, 48)

        val title = text("Ячмінь", 34f)
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER

        val key = field(prefs.getString("key", "")!!)
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val wake = field(prefs.getString("wake", "братан")!!)

        status = text("", 18f)
        status.gravity = Gravity.CENTER
        circle = ProgressBar(this)
        circle.indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#A78BFA"))
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.progressTintList = ColorStateList.valueOf(Color.parseColor("#34D399"))
        bar.scaleY = 3f

        val go = button("▶  Запустити", "#8B5CF6", "#6D28D9")
        go.setOnClickListener {
            prefs.edit()
                .putString("key", key.text.toString().trim())
                .putString("wake", wake.text.toString().trim().lowercase())
                .apply()
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1
                )
            } else start()
        }

        val stop = button("■  Зупинити", "#F43F5E", "#BE123C")
        stop.setOnClickListener {
            stopService(Intent(this, AssistantService::class.java))
            Progress.percent = Progress.IDLE
        }

        root.addView(title, space())
        root.addView(card(text("Ключ Gemini", 14f), key), space())
        root.addView(card(text("Слово-будильник", 14f), wake), space())
        root.addView(card(status, circle, bar), space())
        root.addView(go, space())
        root.addView(stop, space())

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#0F0B1E"))
        scroll.isFillViewport = true
        scroll.addView(root)
        setContentView(scroll)
        handler.post(update)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, result: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
    }

    override fun onDestroy() {
        handler.removeCallbacks(update)
        super.onDestroy()
    }

    private fun start() {
        if (Progress.percent == Progress.IDLE) Progress.percent = Progress.SPIN
        startForegroundService(Intent(this, AssistantService::class.java))
    }

    private fun text(s: String, size: Float) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun field(s: String) = EditText(this).apply {
        setText(s)
        setTextColor(Color.WHITE)
        setSingleLine()
    }

    private fun gradient(top: String, bottom: String) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.parseColor(top), Color.parseColor(bottom))
    ).apply { cornerRadius = 48f }

    private fun button(s: String, top: String, bottom: String) = Button(this).apply {
        text = s
        textSize = 18f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = RippleDrawable(ColorStateList.valueOf(Color.WHITE), gradient(top, bottom), null)
        stateListAnimator = null
        elevation = 20f
        setPadding(32, 48, 32, 48)
    }

    private fun card(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = gradient("#2A2150", "#1B1535")
        elevation = 16f
        setPadding(40, 32, 40, 32)
        views.forEach { addView(it) }
