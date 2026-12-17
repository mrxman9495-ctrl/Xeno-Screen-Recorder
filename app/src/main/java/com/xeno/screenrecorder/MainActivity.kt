package com.xeno.screenrecorder

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private var screen = "home"
    private var timerView: TextView? = null
    private var statusView: TextView? = null
    private var startBtn: Button? = null
    private var floatBtn: Button? = null
    private val ticker = object : Runnable {
        override fun run() { updateRecordingUi(); handler.postDelayed(this, 500) }
    }

    // XENO palette: dark navy + gold/cyan, blue gradient actions
    private val navy = 0xFF070B16.toInt()
    private val navy2 = 0xFF0D1526.toInt()
    private val cardBg = 0xFF141E33.toInt()
    private val cardBg2 = 0xFF1A2742.toInt()
    private val stroke = 0xFF26355A.toInt()
    private val gold = 0xFFF5C542.toInt()
    private val cyan = 0xFF00E5FF.toInt()
    private val blue1 = 0xFF1E88E5.toInt()
    private val blue2 = 0xFF42A5F5.toInt()
    private val muted = 0xFF9FB3C8.toInt()
    private val pink = 0xFF7B1E3F.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun mp() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )
    private fun rounded(fill: Int, r: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat(); setColor(fill)
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }
    private fun gradient(c1: Int, c2: Int, r: Int) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2)).apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat()
        }
    private fun label(text: String, size: Float = 16f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun card(top: Int = 14): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, 18, stroke)
        setPadding(dp(18), dp(14), dp(18), dp(14))
        layoutParams = mp().apply { topMargin = dp(top) }
    }
    private fun pill(text: String, bg: Int, fg: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 14f; setTextColor(fg)
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(bg, 24, stroke)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        minHeight = 0; minimumHeight = 0
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
        ).apply { leftMargin = dp(8) }
        setOnClickListener { onClick() }
    }
    private fun bigButton(text: String, c1: Int, c2: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 19f; setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        background = gradient(c1, c2, 16)
        layoutParams = mp().apply { height = dp(62); topMargin = dp(16) }
        setOnClickListener { onClick() }
    }
    private fun divider() = View(this).apply {
        setBackgroundColor(stroke)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }
    private fun switch(key: String, def: Boolean, onChange: ((Boolean) -> Unit)? = null) = Switch(this).apply {
        isChecked = prefs.getBoolean(key, def)
        thumbTintList = ColorStateList.valueOf(cyan)
        trackTintList = ColorStateList.valueOf(0xFF1E3A4C.toInt())
        setOnCheckedChangeListener { _, v ->
            prefs.edit().putBoolean(key, v).apply(); onChange?.invoke(v)
        }
    }
    private fun toggleRow(title: String, sub: String, sw: Switch): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(label(title, 17f, Color.WHITE, true))
            if (sub.isNotEmpty()) addView(label(sub, 13f, muted))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8)); addView(texts); addView(sw)
        }
    }
    /** Segmented control; returns row and repaint function via holder list. */
    private fun segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val btns = mutableListOf<Button>()
        fun paint(sel: Int) = btns.forEachIndexed { i, b ->
            if (i == sel) { b.background = gradient(blue1, blue2, 14); b.setTextColor(Color.WHITE) }
            else { b.background = rounded(cardBg2, 14, stroke); b.setTextColor(muted) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(0xFF0B1220.toInt(), 16, stroke)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = mp().apply { topMargin = dp(10) }
        }
        options.forEachIndexed { i, opt ->
            val b = Button(this).apply {
                text = opt; textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    if (i > 0) leftMargin = dp(6)
                }
                setOnClickListener { paint(i); onPick(i) }
            }
            btns.add(b); row.addView(b)
        }
        paint(selected)
        return row
    }
    private fun settingsRow(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(label(title, 17f, Color.WHITE, true))
            addView(label(sub, 14f, blue2))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
            isClickable = true
            addView(label(icon, 22f).apply { setPadding(0, 0, dp(16), 0) })
            addView(texts)
            addView(label("›", 28f, muted))
            setOnClickListener { onClick() }
        }
    }
    private fun dialog(title: String, msg: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("ঠিক আছে / OK", null).show()
    }
    private fun pageRoot(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(22), dp(18), dp(28))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(navy, navy2, navy)
        )
    }
    private fun show(root: LinearLayout) {
        setContentView(ScrollView(this).apply { setBackgroundColor(navy); addView(root) })
        updateRecordingUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        showHome()
    }
    override fun onResume() { super.onResume(); handler.post(ticker) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }

    // ---------------- HOME ----------------
    private fun showHome() {
        screen = "home"
        val root = pageRoot()

        // Header: logo + XENO, Help / XENO PRO pills
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.xeno_logo); adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        })
        header.addView(label(" XENO", 26f, Color.WHITE, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(pill("? Help", cardBg2, blue2) {
            dialog("Help / সাহায্য",
                "1. Start Recorder চাপুন\n2. Record বেছে নিন\n3. Settings ঠিক করে Launch recorder চাপুন\n4. Permission গুলো Allow করুন\n\nবন্ধ করতে notification বা floating button-এর ■ চাপুন।\nভিডিও: Movies/XenoRecorder")
        })
        header.addView(pill("👑 XENO PRO", 0xFF3A2A10.toInt(), gold) {
            dialog("👑 XENO PRO",
                "XENO PRO আসছে শীঘ্রই (Coming soon)।\n\nএখন সব feature ফ্রি: internal audio + mic, 1080p/60fps, floating button। কোনো টাকা লাগবে না।")
        })
        root.addView(header)

        // Quick cards row
        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = mp().apply { topMargin = dp(18) }
        }
        val helpCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(cardBg, 16, stroke)
            setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(label("💬  I need help", 16f, Color.WHITE, true))
            setOnClickListener {
                dialog("Help / সাহায্য", "Record করতে Start Recorder → Record → Launch recorder।\nশব্দ না এলে Audio Settings-এ Internal + Microphone দুইটাই ON আছে কিনা দেখুন।")
            }
        }
        val fixCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(pink, 16, 0xFF9C2B57.toInt())
            setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
            addView(label("🎙  Fix sound issues", 16f, Color.WHITE, true))
            setOnClickListener { showFixSound() }
        }
        quick.addView(helpCard); quick.addView(fixCard)
        root.addView(quick)

        // What's new strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardBg, 16, stroke)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = mp().apply { topMargin = dp(12) }
            addView(label("●  ", 14f, blue2, true))
            addView(label("What's new: premium UI, floating button, countdown", 14f, muted).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        root.addView(strip)

        // Timer / status
        timerView = label("00:00", 36f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(26), 0, 0); typeface = Typeface.MONOSPACE
        }
        root.addView(timerView)
        statusView = label("Ready", 15f, muted).apply { gravity = Gravity.CENTER }
        root.addView(statusView)

        // Empty state / recent recordings
        val recents = recentRecordings()
        if (recents.isEmpty()) {
            root.addView(label("Record your first XENO clip", 22f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0)
            })
            root.addView(label("Setup the recorder as per your preference and start recording", 15f, muted).apply {
                gravity = Gravity.CENTER; setPadding(dp(24), dp(6), dp(24), 0)
            })
        } else {
            val c = card(20)
            c.addView(label("🎬  Recent recordings", 15f, cyan, true))
            recents.forEach { name ->
                c.addView(label("•  $name", 14f, muted).apply { setPadding(0, dp(6), 0, 0) })
            }
            c.addView(label("Movies/XenoRecorder ফোল্ডারে আছে", 12.5f, muted).apply {
                setPadding(0, dp(8), 0, 0)
            })
            root.addView(c)
        }

        startBtn = bigButton("⚙  Start Recorder", blue1, blue2) { onStartClicked() }
        root.addView(startBtn)

        // Bottom floating record circle
        floatBtn = Button(this).apply {
            text = "◎"; textSize = 34f; setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(blue1, cyan)
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(3), gold) }
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(34)
            }
            setOnClickListener { onStartClicked() }
        }
        root.addView(floatBtn)
        root.addView(label("XENO Technology", 13f, gold, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0)
        })
        show(root)
    }

    private fun recentRecordings(): List<String> = try {
        val names = mutableListOf<String>()
        contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media.DISPLAY_NAME),
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("%XenoRecorder%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext() && names.size < 5) names.add(c.getString(0) ?: "")
        }
        names.filter { it.isNotEmpty() }
    } catch (_: Exception) { emptyList() }

    private fun showFixSound() {
        dialog("🎙 Fix sound issues / শব্দ ঠিক করুন",
            "• Audio Settings-এ Internal + Microphone দুইটাই ON রাখুন\n" +
            "• গেমে ঢোকার আগে recording শুরু করুন\n" +
            "• Teammate আপনার গলা না শুনলে mic permission Allow আছে কিনা দেখুন\n" +
            "• কিছু app (banking, DRM video) internal audio block করে — Android-এর নিয়ম\n" +
            "• তবু শব্দ না এলে Root Mode ON করে দেখুন (KernelSU root লাগবে)")
    }

    private fun onStartClicked() {
        if (RecorderService.isRecording) {
            startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
            statusView?.text = "বন্ধ হচ্ছে…"
            handler.postDelayed({ if (screen == "home") showHome() }, 1400)
            return
        }
        showStartSheet()
    }

    // ---------------- BOTTOM SHEET ----------------
    private fun showStartSheet() {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(navy2, 24, stroke)
            setPadding(dp(20), dp(14), dp(20), dp(26))
        }
        sheet.addView(View(this).apply {
            background = rounded(muted, 4)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })
        sheet.addView(label("Start Recording", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(6))
        })
        sheet.addView(bigButton("👑  XENO PRO  ⚡", 0xFFF9A825.toInt(), gold) {
            d.dismiss()
            dialog("👑 XENO PRO", "XENO PRO আসছে শীঘ্রই (Coming soon)। এখন সব feature ফ্রি।")
        }.apply { setTextColor(0xFF1A1200.toInt()) })
        sheet.addView(bigButton("●  Record   ⚙", blue1, blue2) {
            d.dismiss(); showSetup()
        })
        sheet.addView(bigButton("📡  Livestream", cardBg2, cardBg) {
            d.dismiss()
            dialog("📡 Livestream", "Livestream আসছে শীঘ্রই (Coming soon)। এখন Record দিয়ে ভিডিও বানাতে পারবেন।")
        })
        d.setContentView(sheet)
        d.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        d.show()
    }

    // ---------------- SETUP ----------------
    private fun qualityLabel() = if (prefs.getInt("quality", 0) == 0) "1080p" else "720p"
    private fun fpsLabel() = if (prefs.getInt("fps", 0) == 0) "30fps" else "60fps"
    private fun bitrate() = prefs.getInt("bitrate", 8)
    private fun audioLabel(): String {
        val parts = mutableListOf<String>()
        if (prefs.getBoolean("internal", true)) parts.add("Internal")
        if (prefs.getBoolean("mic", true)) parts.add("microphone")
        if (prefs.getBoolean("root", false)) parts.add("root")
        return if (parts.isEmpty()) "No audio" else parts.joinToString(", ")
    }

    private fun showSetup() {
        screen = "setup"
        val root = pageRoot()
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(label("←", 28f, Color.WHITE, true).apply {
            setPadding(0, 0, dp(16), 0); isClickable = true
            setOnClickListener { showHome() }
        })
        top.addView(label("Set-up", 24f, Color.WHITE, true))
        root.addView(top)

        // Replay vs Standard
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = mp().apply { topMargin = dp(20) }
        }
        modeRow.addView(label("Replay\nlast 60s recording", 16f, Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        modeRow.addView(label("ⓘ", 20f, muted).apply {
            isClickable = true; setPadding(dp(6), 0, dp(10), 0)
            setOnClickListener {
                dialog("Replay", "Replay (শেষ 60 সেকেন্ড) আসছে শীঘ্রই (Coming soon)।\nStandard Full recorder দিয়ে পুরো recording হবে।")
            }
        })
        val modeSeg = segmented(listOf("Replay 60s", "Standard\nFull recorder"), 1) { i ->
            if (i == 0) {
                dialog("Replay", "Replay আসছে শীঘ্রই (Coming soon)। Standard Full recorder-ই চলবে।")
                handler.postDelayed({ if (screen == "setup") showSetup() }, 400)
            }
        }
        modeSeg.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
        modeRow.addView(modeSeg)
        root.addView(modeRow)

        // Orientation
        root.addView(label("Orientation", 15f, muted).apply { setPadding(0, dp(22), 0, 0) })
        root.addView(segmented(listOf("Landscape", "Portrait"), prefs.getInt("orientation", 0)) { i ->
            prefs.edit().putInt("orientation", i).apply()
        })

        // Settings rows
        val rows = card(18)
        rows.addView(settingsRow("🎞", "Video Settings",
            "${qualityLabel()}, ${fpsLabel()}, ${bitrate()}Mbps") { showVideoPicker() })
        rows.addView(divider())
        rows.addView(settingsRow("🔊", "Audio Settings", audioLabel()) { showAudioPicker() })
        rows.addView(divider())
        rows.addView(settingsRow("⚙", "Additional Settings",
            "Floating button, Save location, Countdown") { showAdditionalPicker() })
        root.addView(rows)

        // Camera overlay (coming soon, honest)
        val camCard = card()
        val camSwitch = Switch(this).apply {
            isChecked = false
            thumbTintList = ColorStateList.valueOf(cyan)
            trackTintList = ColorStateList.valueOf(0xFF1E3A4C.toInt())
            setOnCheckedChangeListener { _, v ->
                if (v) {
                    isChecked = false
                    dialog("📷 Camera Overlay", "Camera overlay আসছে শীঘ্রই (Coming soon)।")
                }
            }
        }
        camCard.addView(toggleRow("Show Camera Overlay", "Coming soon / শীঘ্রই আসছে", camSwitch))
        camCard.addView(divider())
        val gameSwitch = Switch(this).apply {
            isChecked = false
            thumbTintList = ColorStateList.valueOf(cyan)
            trackTintList = ColorStateList.valueOf(0xFF1E3A4C.toInt())
            setOnCheckedChangeListener { _, v ->
                if (v) {
                    isChecked = false
                    dialog("🎮 Self start on game launch", "এই feature আসছে শীঘ্রই (Coming soon)।")
                }
            }
        }
        camCard.addView(toggleRow("Self start on game launch",
            "Coming soon / শীঘ্রই আসছে", gameSwitch))
        root.addView(camCard)

        // Fix sound banner
        val fix = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(pink, 18, 0xFF9C2B57.toInt())
            setPadding(dp(18), dp(14), dp(18), dp(14)); isClickable = true
            layoutParams = mp().apply { topMargin = dp(14) }
            addView(label("Fix teammates not able to hear you in game or your voice not being recorded",
                15f, Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(label(" 🎙", 22f))
            setOnClickListener { showFixSound() }
        }
        root.addView(fix)

        // Battery optimization
        val batt = card()
        batt.isClickable = true
        batt.addView(label("Avoid abnormal recorder stop", 17f, Color.WHITE, true))
        batt.addView(label("Turn off the battery optimization", 14f, muted))
        batt.setOnClickListener { openBatterySettings() }
        root.addView(batt)

        // Shortcut info
        val sc = card()
        sc.addView(label("Add shortcut to homescreen", 17f, Color.WHITE, true))
        sc.addView(label("Floating button চালু করলে যেকোনো app থেকে record বন্ধ করা যাবে",
            14f, muted))
        root.addView(sc)

        timerView = label("00:00", 30f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0); typeface = Typeface.MONOSPACE
        }
        root.addView(timerView)
        statusView = label("Ready", 15f, muted).apply { gravity = Gravity.CENTER }
        root.addView(statusView)

        startBtn = bigButton("Launch recorder", blue1, blue2) { launchRecorder() }
        root.addView(startBtn)
        show(root)
    }

    private fun openBatterySettings() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                dialog("Battery", "Battery optimization ইতিমধ্যে বন্ধ আছে ✅")
                return
            }
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            catch (_: Exception) { dialog("Battery", "Settings থেকে battery optimization বন্ধ করুন।") }
        }
    }

    private fun pickerDialog(title: String, build: (LinearLayout, Dialog) -> Unit) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(navy2, 24, stroke)
            setPadding(dp(20), dp(18), dp(20), dp(26))
        }
        sheet.addView(label(title, 21f, Color.WHITE, true))
        build(sheet, d)
        sheet.addView(bigButton("Done / হয়ে গেছে", blue1, blue2) {
            d.dismiss(); if (screen == "setup") showSetup()
        })
        d.setContentView(sheet)
        d.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
        }
        d.show()
    }

    private fun showVideoPicker() = pickerDialog("🎞 Video Settings") { sheet, _ ->
        sheet.addView(label("Quality", 15f, cyan, true).apply { setPadding(0, dp(14), 0, 0) })
        sheet.addView(segmented(listOf("1080p", "720p"), prefs.getInt("quality", 0)) { i ->
            prefs.edit().putInt("quality", i).apply()
        })
        sheet.addView(label("FPS", 15f, cyan, true).apply { setPadding(0, dp(16), 0, 0) })
        sheet.addView(segmented(listOf("30 FPS", "60 FPS"), prefs.getInt("fps", 0)) { i ->
            prefs.edit().putInt("fps", i).apply()
        })
        sheet.addView(label("Bitrate", 15f, cyan, true).apply { setPadding(0, dp(16), 0, 0) })
        val rates = listOf(4, 8, 12, 16)
        sheet.addView(segmented(rates.map { "${it}Mbps" }, rates.indexOf(bitrate()).coerceAtLeast(0)) { i ->
            prefs.edit().putInt("bitrate", rates[i]).apply()
        })
    }

    private fun showAudioPicker() = pickerDialog("🔊 Audio Settings") { sheet, _ ->
        sheet.addView(toggleRow("Internal Audio", "গেম / ভিডিওর শব্দ", switch("internal", true)))
        sheet.addView(divider())
        sheet.addView(toggleRow("Microphone", "আপনার গলা", switch("mic", true)))
        sheet.addView(divider())
        sheet.addView(toggleRow("Root Mode", "KernelSU (optional)", switch("root", false)))
        sheet.addView(label(
            "Root Mode শুধু তখনই চালু করুন যখন কোনো app internal audio block করে। Restart দিলে temporary root চলে যাবে।",
            12.5f, 0xFFFFCC80.toInt()).apply { setPadding(0, dp(8), 0, 0) })
    }

    private fun showAdditionalPicker() = pickerDialog("⚙ Additional Settings") { sheet, d ->
        val floatSwitch = switch("floating", false) { v ->
            if (v) ensureOverlayPermission() else stopService(Intent(this, OverlayService::class.java))
        }
        sheet.addView(toggleRow("Floating button", "অন্য app-এর উপর record বাটন", floatSwitch))
        sheet.addView(divider())
        sheet.addView(label("Countdown", 16f, Color.WHITE, true).apply { setPadding(0, dp(12), 0, 0) })
        sheet.addView(segmented(listOf("Off", "3s", "5s"), prefs.getInt("countdown", 0)) { i ->
            prefs.edit().putInt("countdown", i).apply()
        })
        sheet.addView(divider())
        sheet.addView(settingsRow("📁", "Save location", "Movies/XenoRecorder") {
            dialog("Save location", "ভিডিও সেভ হয়: Movies/XenoRecorder\nGallery app-এ পাবেন।")
        })
        @Suppress("UNUSED_EXPRESSION") d
    }

    private fun ensureOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Floating button চালু হলো (long-press = বন্ধ)", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Display over other apps permission দিন", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            } catch (_: Exception) {}
        }
    }

    // ---------------- RECORDING FLOW ----------------
    private fun updateRecordingUi() {
        val rec = RecorderService.isRecording
        startBtn?.let { b ->
            if (rec) {
                b.text = "■  STOP / বন্ধ করুন"
                b.background = gradient(0xFFD32F2F.toInt(), 0xFFFF7043.toInt(), 16)
            } else {
                b.text = if (screen == "setup") "Launch recorder" else "⚙  Start Recorder"
                b.background = gradient(blue1, blue2, 16)
            }
        }
        floatBtn?.text = if (rec) "■" else "◎"
        if (rec && RecorderService.startedAtMs > 0) {
            val sec = (SystemClock.elapsedRealtime() - RecorderService.startedAtMs) / 1000
            timerView?.text = String.format("%02d:%02d", sec / 60, sec % 60)
            timerView?.setTextColor(0xFFFF5252.toInt())
            if (statusView?.text == "Ready")
                statusView?.text = "🔴 রেকর্ডিং চলছে… notification থেকেও বন্ধ করা যাবে।"
        } else {
            timerView?.text = "00:00"; timerView?.setTextColor(Color.WHITE)
            if (statusView?.text?.startsWith("🔴") == true) statusView?.text = "Ready"
        }
    }

    private fun launchRecorder() {
        if (RecorderService.isRecording) {
            startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
            statusView?.text = "বন্ধ হচ্ছে…"
            handler.postDelayed({ updateRecordingUi() }, 1400)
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
            statusView?.text = "Permission দিন, তারপর আবার Launch recorder চাপুন।"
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
            statusView?.text = "Screen capture permission দেওয়া হয়নি।"
            return
        }
        val countdownSec = when (prefs.getInt("countdown", 0)) { 1 -> 3; 2 -> 5; else -> 0 }
        if (countdownSec == 0) startRecordingService(resultCode, data)
        else runCountdown(countdownSec) { startRecordingService(resultCode, data) }
    }

    private fun runCountdown(sec: Int, then: () -> Unit) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setCancelable(false)
        val tv = label("$sec", 90f, gold, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(60), dp(40), dp(60), dp(40))
            background = rounded(navy2, 28, stroke)
        }
        d.setContentView(tv)
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        d.show()
        var left = sec
        val step = object : Runnable {
            override fun run() {
                left--
                if (left <= 0) { d.dismiss(); then() }
                else { tv.text = "$left"; handler.postDelayed(this, 1000) }
            }
        }
        handler.postDelayed(step, 1000)
    }

    private fun startRecordingService(resultCode: Int, data: Intent) {
        val intent = Intent(this, RecorderService::class.java).apply {
            action = RecorderService.ACTION_START
            putExtra(RecorderService.EXTRA_RESULT_CODE, resultCode)
            putExtra(RecorderService.EXTRA_RESULT_DATA, data)
            putExtra(RecorderService.EXTRA_INTERNAL, prefs.getBoolean("internal", true))
            putExtra(RecorderService.EXTRA_MIC, prefs.getBoolean("mic", true))
            putExtra(RecorderService.EXTRA_ROOT, prefs.getBoolean("root", false))
            putExtra(RecorderService.EXTRA_HEIGHT, if (prefs.getInt("quality", 0) == 0) 1080 else 720)
            putExtra(RecorderService.EXTRA_FPS, if (prefs.getInt("fps", 0) == 0) 30 else 60)
            putExtra(RecorderService.EXTRA_BITRATE, bitrate() * 1_000_000)
            putExtra(RecorderService.EXTRA_LANDSCAPE, prefs.getInt("orientation", 0) == 0)
        }
        startForegroundService(intent)
        if (prefs.getBoolean("floating", false) && Settings.canDrawOverlays(this))
            startService(Intent(this, OverlayService::class.java))
        statusView?.text = "রেকর্ডিং শুরু হচ্ছে…"
        handler.postDelayed({ updateRecordingUi() }, 1000)
        // Move to background so the game/app can be recorded
        handler.postDelayed({ moveTaskToBack(true) }, 1200)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == "setup") showHome() else super.onBackPressed()
    }
}
