package com.xeno.screenrecorder

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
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
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.*

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private var screen = "home"
    private var timerView: TextView? = null
    private var recDot: View? = null
    private var statusView: TextView? = null
    private var startBtn: Button? = null
    private var floatBtn: Button? = null
    private var floatRing: View? = null
    private val animators = mutableListOf<ValueAnimator>()
    private val ticker = object : Runnable {
        override fun run() { updateRecordingUi(); handler.postDelayed(this, 500) }
    }

    // XENO premium palette: deep navy, gold, cyan, electric blue
    private val navy = 0xFF070B16.toInt()
    private val navy2 = 0xFF0D1526.toInt()
    private val cardBg = 0xFF141E33.toInt()
    private val cardBg2 = 0xFF1A2742.toInt()
    private val stroke = 0xFF2A3C66.toInt()
    private val gold = 0xFFF5C542.toInt()
    private val gold2 = 0xFFF9A825.toInt()
    private val cyan = 0xFF00E5FF.toInt()
    private val blue1 = 0xFF1565C0.toInt()
    private val blue2 = 0xFF42A5F5.toInt()
    private val muted = 0xFF9FB3C8.toInt()
    private val pink = 0xFF7B1E3F.toInt()
    private val red = 0xFFFF5252.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun mp() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    )
    private fun rounded(fill: Int, r: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat(); setColor(fill)
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }
    private fun gradient(c1: Int, c2: Int, r: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat()
        }
    /** Glassmorphism card: translucent gradient + hairline light border. */
    private fun glass(r: Int = 20) =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xE61B2947.toInt(), 0xCC101A30.toInt())
        ).apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat()
            setStroke(dp(1), 0x40FFFFFF)
        }
    private fun ripple(bg: GradientDrawable, r: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(r).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, mask)
    }
    private fun pressScale(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }
    private fun label(
        text: String, size: Float = 16f, color: Int = Color.WHITE,
        bold: Boolean = false, spacing: Float = 0f
    ) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        if (spacing != 0f) letterSpacing = spacing
        includeFontPadding = false
    }
    private fun card(top: Int = 14): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = glass(20)
        elevation = dp(6).toFloat()
        setPadding(dp(18), dp(14), dp(18), dp(14))
        layoutParams = mp().apply { topMargin = dp(top) }
    }
    private fun pill(text: String, bg: Int, fg: Int, icon: Int? = null, onClick: () -> Unit) =
        Button(this).apply {
            this.text = text; textSize = 13.5f; setTextColor(fg)
            setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.04f
            background = ripple(rounded(bg, 24, stroke), 24)
            if (icon != null) {
                val d = getDrawable(icon)?.mutate()
                d?.setTint(fg); d?.setBounds(0, 0, dp(16), dp(16))
                setCompoundDrawables(d, null, null, null); compoundDrawablePadding = dp(5)
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
            minHeight = 0; minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
            ).apply { leftMargin = dp(8) }
            pressScale(this)
            setOnClickListener { onClick() }
        }
    private fun bigButton(text: String, c1: Int, c2: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 18f; setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD); letterSpacing = 0.03f
        background = ripple(gradient(c1, c2, 18), 18)
        elevation = dp(8).toFloat()
        layoutParams = mp().apply { height = dp(62); topMargin = dp(16) }
        pressScale(this)
        setOnClickListener { onClick() }
    }
    private fun divider() = View(this).apply {
        setBackgroundColor(0x1FFFFFFF)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }
    private fun switch(key: String, def: Boolean, onChange: ((Boolean) -> Unit)? = null) = Switch(this).apply {
        isChecked = prefs.getBoolean(key, def)
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(gold, 0xFF8A9BB5.toInt())
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0x6600E5FF, 0xFF22314F.toInt())
        )
        setOnCheckedChangeListener { _, v ->
            prefs.edit().putBoolean(key, v).apply(); onChange?.invoke(v)
        }
    }
    private fun toggleRow(title: String, sub: String, sw: Switch): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(label(title, 16.5f, Color.WHITE, true))
            if (sub.isNotEmpty()) addView(label(sub, 13f, muted).apply {
                setPadding(0, dp(3), 0, 0)
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10)); addView(texts); addView(sw)
        }
    }
    private fun segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val btns = mutableListOf<Button>()
        fun paint(sel: Int) = btns.forEachIndexed { i, b ->
            if (i == sel) {
                b.background = ripple(gradient(blue1, cyan, 14), 14)
                b.setTextColor(Color.WHITE); b.elevation = dp(4).toFloat()
            } else {
                b.background = ripple(rounded(Color.TRANSPARENT, 14), 14)
                b.setTextColor(muted); b.elevation = 0f
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(0xFF0A1120.toInt(), 16, stroke)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = mp().apply { topMargin = dp(10) }
        }
        options.forEachIndexed { i, opt ->
            val b = Button(this).apply {
                text = opt; textSize = 14.5f; setTypeface(typeface, Typeface.BOLD)
                minHeight = 0; minimumHeight = 0
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    if (i > 0) leftMargin = dp(6)
                }
                pressScale(this)
                setOnClickListener { paint(i); onPick(i) }
            }
            btns.add(b); row.addView(b)
        }
        paint(selected)
        return row
    }
    /** Gradient icon chip used in settings rows and sheet options. */
    private fun iconChip(icon: Int, c1: Int, c2: Int, size: Int = 46): FrameLayout {
        val f = FrameLayout(this).apply {
            background = gradient(c1, c2, 14)
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }
        f.addView(ImageView(this).apply {
            setImageResource(icon); setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        })
        return f
    }
    private fun settingsRow(icon: Int, c1: Int, c2: Int, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(14) }
            addView(label(title, 16.5f, Color.WHITE, true))
            addView(label(sub, 13.5f, blue2).apply { setPadding(0, dp(3), 0, 0) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(12), dp(2), dp(12))
            isClickable = true
            background = ripple(rounded(Color.TRANSPARENT, 14), 14)
            addView(iconChip(icon, c1, c2))
            addView(texts)
            addView(label("›", 30f, muted))
            pressScale(this)
            setOnClickListener { onClick() }
        }
    }
    private fun dialog(title: String, msg: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("ঠিক আছে / OK", null).show()
    }
    private fun pageRoot(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(24), dp(18), dp(30))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF0B1428.toInt(), navy, 0xFF05070F.toInt())
        )
    }
    private fun stopAnims() { animators.forEach { it.cancel() }; animators.clear() }
    private fun show(root: LinearLayout) {
        stopAnims()
        setContentView(ScrollView(this).apply {
            setBackgroundColor(navy); isVerticalScrollBarEnabled = false; addView(root)
        })
        // Staggered fade/slide-in for a premium feel
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            child.alpha = 0f; child.translationY = dp(18).toFloat()
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(i * 45L).setDuration(380)
                .setInterpolator(AccelerateDecelerateInterpolator()).start()
        }
        updateRecordingUi()
    }
    private fun pulse(view: View, from: Float, to: Float, dur: Long) {
        val a = ObjectAnimator.ofFloat(view, View.ALPHA, from, to).apply {
            duration = dur; repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        animators.add(a); a.start()
    }
    private fun pulseScale(view: View, to: Float, dur: Long) {
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, to)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, to)
        listOf(sx, sy).forEach {
            it.duration = dur; it.repeatMode = ValueAnimator.REVERSE
            it.repeatCount = ValueAnimator.INFINITE
            it.interpolator = AccelerateDecelerateInterpolator()
            animators.add(it); it.start()
        }
    }
    /** Timer with pulsing red REC dot (dot visible only while recording). */
    private fun timerRow(size: Float): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = mp().apply { topMargin = dp(24) }
        }
        recDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(red)
            }
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                gravity = Gravity.CENTER_VERTICAL; rightMargin = dp(10)
            }
            visibility = View.INVISIBLE
        }
        timerView = label("00:00", size, Color.WHITE, true).apply {
            typeface = Typeface.MONOSPACE; letterSpacing = 0.08f
        }
        row.addView(recDot); row.addView(timerView)
        pulse(recDot!!, 1f, 0.25f, 550)
        return row
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        showHome()
    }
    override fun onResume() { super.onResume(); handler.post(ticker) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(ticker) }
    override fun onDestroy() { stopAnims(); super.onDestroy() }

    // ---------------- HOME ----------------
    private fun showHome() {
        screen = "home"
        val root = pageRoot()

        // Header: glowing logo + XENO wordmark, Help / XENO PRO pills
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF101A30.toInt()); setStroke(dp(1), 0x66F5C542)
            }
            elevation = dp(6).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.xeno_logo); adjustViewBounds = true
                layoutParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER)
            })
        })
        val wordmark = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(12) }
            addView(label("XENO", 27f, Color.WHITE, true, 0.14f))
            addView(label("SCREEN RECORDER", 10.5f, gold, true, 0.32f).apply {
                setPadding(0, dp(2), 0, 0)
            })
        }
        header.addView(wordmark)
        header.addView(pill("Help", cardBg2, blue2, R.drawable.ic_help) {
            dialog("Help / সাহায্য",
                "1. Start Recorder চাপুন\n2. Record বেছে নিন\n3. Settings ঠিক করে Launch recorder চাপুন\n4. Permission গুলো Allow করুন\n\nবন্ধ করতে notification বা floating button-এর ■ চাপুন।\nভিডিও: Movies/XenoRecorder")
        })
        header.addView(pill("XENO PRO", 0xFF3A2A10.toInt(), gold, R.drawable.ic_crown) {
            dialog("👑 XENO PRO",
                "XENO PRO আসছে শীঘ্রই (Coming soon)।\n\nএখন সব feature ফ্রি: internal audio + mic, 1080p/60fps, floating button। কোনো টাকা লাগবে না।")
        })
        root.addView(header)

        // Quick cards row
        val quick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = mp().apply { topMargin = dp(20) }
        }
        fun quickCard(icon: Int, c1: Int, c2: Int, text: String, bg: GradientDrawable, click: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = ripple(bg, 18); elevation = dp(5).toFloat()
                setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(iconChip(icon, c1, c2, 40))
                addView(label(text, 15f, Color.WHITE, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { leftMargin = dp(10) }
                })
                pressScale(this)
                setOnClickListener { click() }
            }
        quick.addView(quickCard(R.drawable.ic_chat, blue1, blue2, "I need help", glass(18)) {
            dialog("Help / সাহায্য", "Record করতে Start Recorder → Record → Launch recorder।\nশব্দ না এলে Audio Settings-এ Internal + Microphone দুইটাই ON আছে কিনা দেখুন।")
        })
        quick.addView(quickCard(R.drawable.ic_mic, 0xFFAD1457.toInt(), 0xFFEC407A.toInt(),
            "Fix sound issues", gradient(pink, 0xFF9C2B57.toInt(), 18)) { showFixSound() }
            .apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(12) })
        root.addView(quick)

        // What's new strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = glass(16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = mp().apply { topMargin = dp(12) }
            addView(View(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(cyan)
                }
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    rightMargin = dp(10)
                }
            })
            addView(label("What's new in v1.3: premium glass UI, animations, recording thumbnails",
                13.5f, muted).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        root.addView(strip)

        // Timer / status
        root.addView(timerRow(38f))
        statusView = label("Ready", 15f, muted).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
        }
        root.addView(statusView)

        // Empty state / recent recordings
        val recents = recentRecordings()
        if (recents.isEmpty()) {
            val ring = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(26)
                }
                addView(View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x141E88E5); setStroke(dp(1), 0x5500E5FF)
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(150), dp(150), Gravity.CENTER)
                }.also { floatRing = it })
                addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.xeno_logo); adjustViewBounds = true
                    layoutParams = FrameLayout.LayoutParams(dp(104), dp(104), Gravity.CENTER)
                })
            }
            root.addView(ring)
            root.addView(label("Record your first XENO clip", 22f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0)
            })
            root.addView(label("Setup the recorder as per your preference and start recording",
                14.5f, muted).apply {
                gravity = Gravity.CENTER; setPadding(dp(28), dp(8), dp(28), 0)
            })
        } else {
            root.addView(label("RECENT RECORDINGS", 12f, cyan, true, 0.22f).apply {
                setPadding(dp(4), dp(24), 0, dp(2))
            })
            recents.forEach { root.addView(recordingCard(it)) }
            root.addView(label("Movies/XenoRecorder ফোল্ডারে আছে", 12.5f, muted).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
            })
        }

        startBtn = bigButton("⚙  Start Recorder", blue1, blue2) { onStartClicked() }
        root.addView(startBtn)

        // Bottom pulsing record circle with glow ring
        val circleWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(116), dp(116)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(30)
            }
        }
        val glow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1A00E5FF); setStroke(dp(1), 0x6600E5FF)
            }
            layoutParams = FrameLayout.LayoutParams(dp(116), dp(116), Gravity.CENTER)
        }
        circleWrap.addView(glow)
        floatBtn = Button(this).apply {
            text = "◎"; textSize = 36f; setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = ripple(GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(blue1, cyan)
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(3), gold) }, 60)
            elevation = dp(10).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(88), dp(88), Gravity.CENTER)
            pressScale(this)
            setOnClickListener { onStartClicked() }
        }
        circleWrap.addView(floatBtn)
        root.addView(circleWrap)
        root.addView(label("XENO Technology  •  v1.3", 12.5f, gold, true, 0.12f).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(20), 0, 0)
        })
        show(root)
        pulseScale(glow, 1.12f, 1100)
        pulse(glow, 1f, 0.45f, 1100)
        floatRing?.let { pulseScale(it, 1.06f, 1600); pulse(it, 1f, 0.6f, 1600) }
    }

    private data class Rec(val uri: Uri, val name: String, val size: Long, val durationMs: Long)

    private fun recentRecordings(): List<Rec> = try {
        val out = mutableListOf<Rec>()
        contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION
            ),
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("%XenoRecorder%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 5) {
                val id = c.getLong(0)
                out.add(Rec(
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                    c.getString(1) ?: "recording.mp4", c.getLong(2), c.getLong(3)
                ))
            }
        }
        out
    } catch (_: Exception) { emptyList() }

    private fun fmtSize(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000 -> String.format("%.0f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }
    private fun fmtDur(ms: Long): String {
        val s = ms / 1000
        return String.format("%02d:%02d", s / 60, s % 60)
    }

    private fun recordingCard(rec: Rec): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ripple(glass(18), 18); elevation = dp(5).toFloat()
            setPadding(dp(12), dp(12), dp(8), dp(12)); isClickable = true
            layoutParams = mp().apply { topMargin = dp(10) }
        }
        // Thumbnail with play badge
        val thumbWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(60))
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = gradient(cardBg2, navy2, 12)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(dp(96), dp(60))
        }
        thumbWrap.addView(thumb)
        thumbWrap.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_play); setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0x88000000.toInt())
            }
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
        })
        card.addView(thumbWrap)
        // Load frame thumbnail off the main thread
        Thread {
            try {
                val bmp = contentResolver.loadThumbnail(rec.uri, Size(320, 200), null)
                handler.post { thumb.setImageBitmap(bmp) }
            } catch (_: Exception) { /* keep gradient placeholder */ }
        }.start()

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(14) }
            addView(label(rec.name, 14.5f, Color.WHITE, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(label("${fmtDur(rec.durationMs)}  •  ${fmtSize(rec.size)}", 13f, muted)
                .apply { setPadding(0, dp(4), 0, 0) })
        }
        card.addView(texts)
        fun iconBtn(icon: Int, tint: Int, click: () -> Unit) = ImageButton(this).apply {
            setImageResource(icon); setColorFilter(tint)
            background = ripple(rounded(Color.TRANSPARENT, 22), 22)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            pressScale(this)
            setOnClickListener { click() }
        }
        card.addView(iconBtn(R.drawable.ic_share, cyan) { shareRecording(rec) })
        card.addView(iconBtn(R.drawable.ic_delete, red) { confirmDelete(rec) })
        pressScale(card)
        card.setOnClickListener { playRecording(rec) }
        return card
    }

    private fun playRecording(rec: Rec) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(rec.uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            Toast.makeText(this, "ভিডিও খোলা যাচ্ছে না", Toast.LENGTH_SHORT).show()
        }
    }
    private fun shareRecording(rec: Rec) {
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, rec.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Share recording"))
        } catch (_: Exception) {
            Toast.makeText(this, "Share করা যাচ্ছে না", Toast.LENGTH_SHORT).show()
        }
    }
    private fun confirmDelete(rec: Rec) {
        AlertDialog.Builder(this)
            .setTitle("Delete recording?")
            .setMessage("${rec.name}\nমুছে ফেললে আর ফেরত আসবে না।")
            .setNegativeButton("না / Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteRecording(rec) }
            .show()
    }
    private fun deleteRecording(rec: Rec) {
        try {
            val n = contentResolver.delete(rec.uri, null, null)
            Toast.makeText(this, if (n > 0) "মুছে ফেলা হয়েছে" else "মুছতে পারলাম না",
                Toast.LENGTH_SHORT).show()
            if (screen == "home") showHome()
        } catch (e: RecoverableSecurityException) {
            try {
                @Suppress("DEPRECATION")
                startIntentSenderForResult(
                    e.userAction.actionIntent.intentSender, 3, null, 0, 0, 0
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Gallery থেকে মুছুন", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Gallery থেকে মুছুন", Toast.LENGTH_SHORT).show()
        }
    }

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
    private fun sheetWindow(d: Dialog) {
        d.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setBackgroundDrawableResource(android.R.color.transparent)
            setWindowAnimations(R.style.Anim_BottomSheet)
        }
    }
    private fun showStartSheet() {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF16223E.toInt(), navy2)
            ).apply {
                cornerRadii = floatArrayOf(
                    dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), stroke)
            }
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }
        sheet.addView(View(this).apply {
            background = rounded(0xFF3D5178.toInt(), 4)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })
        sheet.addView(label("Start Recording", 23f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(4))
        })
        sheet.addView(label("কীভাবে রেকর্ড করতে চান বেছে নিন", 13.5f, muted).apply {
            gravity = Gravity.CENTER
        })

        // Shimmering XENO PRO banner
        val proBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            elevation = dp(6).toFloat(); isClickable = true
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = mp().apply { topMargin = dp(18) }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_crown)
                setColorFilter(0xFF1A1200.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            })
            addView(label("  XENO PRO  ⚡", 18f, 0xFF1A1200.toInt(), true, 0.06f))
        }
        val shimmer = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600; repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                fun mix(a: Int, b: Int): Int {
                    val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
                    val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
                    val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
                    return Color.rgb(r, g, bl)
                }
                proBanner.background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(mix(gold2, gold), mix(gold, 0xFFFFE082.toInt()), mix(gold2, gold))
                ).apply { cornerRadius = dp(18).toFloat() }
            }
        }
        d.setOnDismissListener { shimmer.cancel() }
        shimmer.start()
        pressScale(proBanner)
        proBanner.setOnClickListener {
            d.dismiss()
            dialog("👑 XENO PRO", "XENO PRO আসছে শীঘ্রই (Coming soon)। এখন সব feature ফ্রি।")
        }
        sheet.addView(proBanner)

        fun option(icon: Int, c1: Int, c2: Int, title: String, sub: String, click: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = ripple(glass(18), 18); elevation = dp(5).toFloat()
                setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true
                layoutParams = mp().apply { topMargin = dp(12) }
                addView(iconChip(icon, c1, c2, 52))
                val texts = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { leftMargin = dp(14) }
                    addView(label(title, 18f, Color.WHITE, true))
                    addView(label(sub, 13f, muted).apply { setPadding(0, dp(3), 0, 0) })
                }
                addView(texts)
                addView(label("›", 30f, muted))
                pressScale(this)
                setOnClickListener { click() }
            }
        sheet.addView(option(R.drawable.ic_record, 0xFFD32F2F.toInt(), 0xFFFF7043.toInt(),
            "Record", "Internal audio + mic, 1080p/60fps") {
            d.dismiss(); showSetup()
        })
        sheet.addView(option(R.drawable.ic_live, cardBg2, 0xFF26355A.toInt(),
            "Livestream", "Coming soon / শীঘ্রই আসছে") {
            d.dismiss()
            dialog("📡 Livestream", "Livestream আসছে শীঘ্রই (Coming soon)। এখন Record দিয়ে ভিডিও বানাতে পারবেন।")
        })
        d.setContentView(sheet)
        sheetWindow(d)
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
        top.addView(FrameLayout(this).apply {
            background = ripple(glass(14), 14); isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            addView(label("←", 22f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                )
            })
            pressScale(this)
            setOnClickListener { showHome() }
        })
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(14) }
            addView(label("Set-up", 25f, Color.WHITE, true))
            addView(label("RECORDER PREFERENCES", 10.5f, gold, true, 0.28f).apply {
                setPadding(0, dp(3), 0, 0)
            })
        }
        top.addView(titles)
        root.addView(top)

        // Replay vs Standard
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = mp().apply { topMargin = dp(24) }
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
        root.addView(label("ORIENTATION", 12f, muted, true, 0.22f).apply {
            setPadding(dp(4), dp(24), 0, 0)
        })
        root.addView(segmented(listOf("Landscape", "Portrait"), prefs.getInt("orientation", 0)) { i ->
            prefs.edit().putInt("orientation", i).apply()
        })

        // Settings rows
        val rows = card(18)
        rows.addView(settingsRow(R.drawable.ic_video, blue1, cyan, "Video Settings",
            "${qualityLabel()}, ${fpsLabel()}, ${bitrate()}Mbps") { showVideoPicker() })
        rows.addView(divider())
        rows.addView(settingsRow(R.drawable.ic_audio, 0xFF6A1B9A.toInt(), 0xFFAB47BC.toInt(),
            "Audio Settings", audioLabel()) { showAudioPicker() })
        rows.addView(divider())
        rows.addView(settingsRow(R.drawable.ic_settings, 0xFFEF6C00.toInt(), gold,
            "Additional Settings", "Floating button, Save location, Countdown") { showAdditionalPicker() })
        root.addView(rows)

        // Camera overlay + self start (coming soon, honest)
        fun comingSoonSwitch(title: String, msg: String): Switch = Switch(this).apply {
            isChecked = false
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(gold, 0xFF8A9BB5.toInt())
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(0x6600E5FF, 0xFF22314F.toInt())
            )
            setOnCheckedChangeListener { _, v ->
                if (v) { isChecked = false; dialog(title, msg) }
            }
        }
        val camCard = card()
        camCard.addView(toggleRow("Show Camera Overlay", "Coming soon / শীঘ্রই আসছে",
            comingSoonSwitch("📷 Camera Overlay", "Camera overlay আসছে শীঘ্রই (Coming soon)।")))
        camCard.addView(divider())
        camCard.addView(toggleRow("Self start on game launch", "Coming soon / শীঘ্রই আসছে",
            comingSoonSwitch("🎮 Self start on game launch", "এই feature আসছে শীঘ্রই (Coming soon)।")))
        root.addView(camCard)

        // Fix sound banner
        val fix = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ripple(gradient(pink, 0xFF9C2B57.toInt(), 18), 18)
            elevation = dp(5).toFloat(); isClickable = true
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = mp().apply { topMargin = dp(14) }
            addView(label("Fix teammates not able to hear you in game or your voice not being recorded",
                15f, Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(iconChip(R.drawable.ic_mic, 0xFFAD1457.toInt(), 0xFFEC407A.toInt(), 42)
                .apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(12) })
            pressScale(this)
            setOnClickListener { showFixSound() }
        }
        root.addView(fix)

        // Battery optimization
        val batt = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ripple(glass(18), 18); elevation = dp(5).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14)); isClickable = true
            layoutParams = mp().apply { topMargin = dp(14) }
            addView(iconChip(R.drawable.ic_battery, 0xFF2E7D32.toInt(), 0xFF66BB6A.toInt()))
            val texts = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { leftMargin = dp(14) }
                addView(label("Avoid abnormal recorder stop", 16.5f, Color.WHITE, true))
                addView(label("Turn off the battery optimization", 13.5f, muted).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }
            addView(texts)
            addView(label("›", 30f, muted))
            pressScale(this)
            setOnClickListener { openBatterySettings() }
        }
        root.addView(batt)

        // Shortcut info
        val sc = card()
        sc.addView(label("Add shortcut to homescreen", 16.5f, Color.WHITE, true))
        sc.addView(label("Floating button চালু করলে যেকোনো app থেকে record বন্ধ করা যাবে",
            13.5f, muted).apply { setPadding(0, dp(4), 0, 0) })
        root.addView(sc)

        root.addView(timerRow(32f))
        statusView = label("Ready", 15f, muted).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
        }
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
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF16223E.toInt(), navy2)
            ).apply {
                cornerRadii = floatArrayOf(
                    dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), stroke)
            }
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }
        sheet.addView(View(this).apply {
            background = rounded(0xFF3D5178.toInt(), 4)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })
        sheet.addView(label(title, 21f, Color.WHITE, true).apply {
            setPadding(0, dp(16), 0, 0)
        })
        build(sheet, d)
        sheet.addView(bigButton("Done / হয়ে গেছে", blue1, blue2) {
            d.dismiss(); if (screen == "setup") showSetup()
        })
        d.setContentView(sheet)
        sheetWindow(d)
        d.show()
    }

    private fun showVideoPicker() = pickerDialog("🎞 Video Settings") { sheet, _ ->
        sheet.addView(label("QUALITY", 12f, cyan, true, 0.22f).apply { setPadding(0, dp(18), 0, 0) })
        sheet.addView(segmented(listOf("1080p", "720p"), prefs.getInt("quality", 0)) { i ->
            prefs.edit().putInt("quality", i).apply()
        })
        sheet.addView(label("FPS", 12f, cyan, true, 0.22f).apply { setPadding(0, dp(18), 0, 0) })
        sheet.addView(segmented(listOf("30 FPS", "60 FPS"), prefs.getInt("fps", 0)) { i ->
            prefs.edit().putInt("fps", i).apply()
        })
        sheet.addView(label("BITRATE", 12f, cyan, true, 0.22f).apply { setPadding(0, dp(18), 0, 0) })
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
            12.5f, 0xFFFFCC80.toInt()).apply { setPadding(0, dp(10), 0, 0) })
    }

    private fun showAdditionalPicker() = pickerDialog("⚙ Additional Settings") { sheet, d ->
        val floatSwitch = switch("floating", false) { v ->
            if (v) ensureOverlayPermission() else stopService(Intent(this, OverlayService::class.java))
        }
        sheet.addView(toggleRow("Floating button", "অন্য app-এর উপর record বাটন", floatSwitch))
        sheet.addView(divider())
        sheet.addView(label("COUNTDOWN", 12f, cyan, true, 0.22f).apply { setPadding(0, dp(16), 0, 0) })
        sheet.addView(segmented(listOf("Off", "3s", "5s"), prefs.getInt("countdown", 0)) { i ->
            prefs.edit().putInt("countdown", i).apply()
        })
        sheet.addView(divider())
        sheet.addView(settingsRow(R.drawable.ic_folder, 0xFFEF6C00.toInt(), gold,
            "Save location", "Movies/XenoRecorder") {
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
                b.background = ripple(gradient(0xFFD32F2F.toInt(), 0xFFFF7043.toInt(), 18), 18)
            } else {
                b.text = if (screen == "setup") "Launch recorder" else "⚙  Start Recorder"
                b.background = ripple(gradient(blue1, blue2, 18), 18)
            }
        }
        floatBtn?.let { b ->
            b.text = if (rec) "■" else "◎"
            b.background = ripple(GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (rec) intArrayOf(0xFFD32F2F.toInt(), 0xFFFF7043.toInt())
                else intArrayOf(blue1, cyan)
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(3), gold) }, 60)
        }
        recDot?.visibility = if (rec) View.VISIBLE else View.INVISIBLE
        if (rec && RecorderService.startedAtMs > 0) {
            val sec = (SystemClock.elapsedRealtime() - RecorderService.startedAtMs) / 1000
            timerView?.text = String.format("%02d:%02d", sec / 60, sec % 60)
            timerView?.setTextColor(red)
            if (statusView?.text == "Ready")
                statusView?.text = "রেকর্ডিং চলছে… notification থেকেও বন্ধ করা যাবে।"
        } else {
            timerView?.text = "00:00"; timerView?.setTextColor(Color.WHITE)
            if (statusView?.text?.startsWith("রেকর্ডিং") == true) statusView?.text = "Ready"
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
        val tv = label("$sec", 96f, gold, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(70), dp(44), dp(70), dp(44))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF16223E.toInt(), navy2)
            ).apply { cornerRadius = dp(32).toFloat(); setStroke(dp(1), 0x66F5C542) }
            elevation = dp(12).toFloat()
        }
        d.setContentView(tv)
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        d.show()
        fun pop() {
            tv.scaleX = 1.35f; tv.scaleY = 1.35f; tv.alpha = 0.4f
            tv.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
                .setInterpolator(AccelerateDecelerateInterpolator()).start()
        }
        pop()
        var left = sec
        val step = object : Runnable {
            override fun run() {
                left--
                if (left <= 0) { d.dismiss(); then() }
                else { tv.text = "$left"; pop(); handler.postDelayed(this, 1000) }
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
