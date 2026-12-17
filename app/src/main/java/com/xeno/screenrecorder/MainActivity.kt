package com.xeno.screenrecorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var timer: TextView
    private lateinit var recordBtn: Button
    private lateinit var internalSwitch: Switch
    private lateinit var micSwitch: Switch
    private lateinit var rootSwitch: Switch
    private var qualityIndex = 0
    private var fpsIndex = 0
    private val qualityBtns = mutableListOf<Button>()
    private val fpsBtns = mutableListOf<Button>()
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() { updateUi(); handler.postDelayed(this, 500) }
    }

    // XENO palette
    private val gold = 0xFFF5C542.toInt()
    private val goldDark = 0xFFB8860B.toInt()
    private val cyan = 0xFF00E5FF.toInt()
    private val cardBg = 0xFF121826.toInt()
    private val stroke = 0xFF2A3550.toInt()
    private val muted = 0xFF9FB3C8.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun gradient(c1: Int, c2: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        qualityIndex = prefs.getInt("quality", 0)
        fpsIndex = prefs.getInt("fps", 0)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF05070D.toInt(), 0xFF0B1220.toInt(), 0xFF05070D.toInt())
            )
        }

        fun label(text: String, size: Float = 16f, color: Int = Color.WHITE, bold: Boolean = false) =
            TextView(this).apply {
                this.text = text; textSize = size; setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }

        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 20, stroke)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }

        fun toggleRow(title: String, sub: String, key: String, def: Boolean): Pair<LinearLayout, Switch> {
            val sw = Switch(this).apply {
                isChecked = prefs.getBoolean(key, def)
                thumbTintList = ColorStateList.valueOf(cyan)
                trackTintList = ColorStateList.valueOf(0xFF1E3A4C.toInt())
                setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(label(title, 17f, Color.WHITE, true))
                addView(label(sub, 13f, muted))
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                addView(texts); addView(sw)
            }
            return row to sw
        }

        fun segmented(options: List<String>, selected: Int, store: MutableList<Button>, onPick: (Int) -> Unit): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }
            options.forEachIndexed { i, opt ->
                val b = Button(this).apply {
                    text = opt; textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                        if (i > 0) leftMargin = dp(10)
                    }
                    setOnClickListener { onPick(i) }
                }
                store.add(b); row.addView(b)
            }
            paintSegmented(store, selected)
            return row
        }

        // ---- Header: logo + title ----
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.xeno_logo)
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        root.addView(logo)
        root.addView(label("XENO Screen Recorder", 27f, gold, true).apply { gravity = Gravity.CENTER })
        root.addView(label("Internal audio + Microphone একসাথে রেকর্ড করুন", 15f, muted).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
        })

        // ---- Audio card ----
        val audioCard = card()
        audioCard.addView(label("🎙  AUDIO / শব্দ", 14f, cyan, true))
        val (r1, s1) = toggleRow("Internal Audio", "গেম / ভিডিওর শব্দ", "internal", true)
        val (r2, s2) = toggleRow("Microphone", "আপনার গলা", "mic", true)
        val (r3, s3) = toggleRow("Root Mode", "KernelSU (optional)", "root", false)
        internalSwitch = s1; micSwitch = s2; rootSwitch = s3
        audioCard.addView(r1); audioCard.addView(divider()); audioCard.addView(r2)
        audioCard.addView(divider()); audioCard.addView(r3)
        audioCard.addView(label(
            "Root Mode শুধু তখনই চালু করুন যখন কোনো app internal audio block করে। Restart দিলে temporary root চলে যাবে।",
            12.5f, 0xFFFFCC80.toInt()
        ).apply { setPadding(0, dp(6), 0, 0) })
        root.addView(audioCard)

        // ---- Quality card ----
        val qCard = card()
        qCard.addView(label("🎬  QUALITY / কোয়ালিটি", 14f, cyan, true))
        qCard.addView(segmented(listOf("1080p", "720p"), qualityIndex, qualityBtns) { i ->
            qualityIndex = i; prefs.edit().putInt("quality", i).apply(); paintSegmented(qualityBtns, i)
        })
        qCard.addView(label("FPS", 14f, cyan, true).apply { setPadding(0, dp(16), 0, 0) })
        qCard.addView(segmented(listOf("30 FPS", "60 FPS"), fpsIndex, fpsBtns) { i ->
            fpsIndex = i; prefs.edit().putInt("fps", i).apply(); paintSegmented(fpsBtns, i)
        })
        root.addView(qCard)

        // ---- Timer / status ----
        timer = label("00:00", 34f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(22), 0, 0)
            typeface = Typeface.MONOSPACE
        }
        root.addView(timer)
        status = label("Ready", 15f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
        root.addView(status)

        // ---- Record button ----
        recordBtn = Button(this).apply {
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(68)
            ).apply { topMargin = dp(16) }
            setOnClickListener { onRecordClicked() }
        }
        root.addView(recordBtn)

        root.addView(label(
            "ভিডিও সেভ হবে: Movies/XenoRecorder\nকিছু app (banking, DRM video) internal audio block করে — এটা Android-এর নিয়ম।",
            12.5f, muted
        ).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0) })
        root.addView(label("XENO Technology", 13f, goldDark, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF05070D.toInt()); addView(root)
        })
        updateUi()
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(stroke)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun paintSegmented(btns: List<Button>, selected: Int) {
        btns.forEachIndexed { i, b ->
            if (i == selected) {
                b.background = gradient(goldDark, gold, 14); b.setTextColor(0xFF1A1200.toInt())
            } else {
                b.background = rounded(0xFF1A2236.toInt(), 14, stroke); b.setTextColor(muted)
            }
        }
    }

    override fun onResume() { super.onResume(); handler.post(ticker) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }

    private fun updateUi() {
        if (!::recordBtn.isInitialized) return
        val rec = RecorderService.isRecording
        recordBtn.text = if (rec) "■  STOP / বন্ধ করুন" else "●  RECORD / রেকর্ড শুরু"
        recordBtn.background = if (rec) gradient(0xFF37474F.toInt(), 0xFF263238.toInt(), 20)
            else gradient(0xFFD32F2F.toInt(), 0xFFFF7043.toInt(), 20)
        if (rec && RecorderService.startedAtMs > 0) {
            val sec = (SystemClock.elapsedRealtime() - RecorderService.startedAtMs) / 1000
            timer.text = String.format("%02d:%02d", sec / 60, sec % 60)
            timer.setTextColor(0xFFFF5252.toInt())
            if (status.text == "Ready" || status.text.startsWith("রেকর্ডিং চলছে"))
                status.text = "🔴 রেকর্ডিং চলছে… notification থেকেও বন্ধ করা যাবে।"
        } else {
            timer.text = "00:00"; timer.setTextColor(Color.WHITE)
            if (status.text.startsWith("🔴")) status.text = "Ready"
        }
    }

    private fun onRecordClicked() {
        if (RecorderService.isRecording) {
            startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
            status.text = "বন্ধ হচ্ছে…"
            recordBtn.postDelayed({ updateUi() }, 1200)
            return
        }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 1)
            status.text = "Permission দিন, তারপর আবার RECORD চাপুন।"
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 2) return
        if (resultCode != RESULT_OK || data == null) {
            status.text = "Screen capture permission দেওয়া হয়নি।"
            return
        }
        val intent = Intent(this, RecorderService::class.java).apply {
            action = RecorderService.ACTION_START
            putExtra(RecorderService.EXTRA_RESULT_CODE, resultCode)
            putExtra(RecorderService.EXTRA_RESULT_DATA, data)
            putExtra(RecorderService.EXTRA_INTERNAL, internalSwitch.isChecked)
            putExtra(RecorderService.EXTRA_MIC, micSwitch.isChecked)
            putExtra(RecorderService.EXTRA_ROOT, rootSwitch.isChecked)
            putExtra(RecorderService.EXTRA_HEIGHT, if (qualityIndex == 0) 1080 else 720)
            putExtra(RecorderService.EXTRA_FPS, if (fpsIndex == 0) 30 else 60)
        }
        startForegroundService(intent)
        status.text = "রেকর্ডিং শুরু হচ্ছে…"
        recordBtn.postDelayed({ updateUi() }, 1000)
    }
}
