package com.xeno.screenrecorder

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/** Floating record circle. Tap: stop recording (or open app). Long-press: hide. Drag: move. */
class OverlayService : Service() {
    private var wm: WindowManager? = null
    private var bubble: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val painter = object : Runnable {
        override fun run() {
            paint()
            handler.postDelayed(this, 700)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        if (bubble == null) showBubble()
        handler.removeCallbacks(painter); handler.post(painter)
        return START_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun paint() {
        val b = bubble ?: return
        val rec = RecorderService.isRecording
        b.text = if (rec) "■" else "●"
        b.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (rec) intArrayOf(0xFFD32F2F.toInt(), 0xFFFF7043.toInt())
            else intArrayOf(0xFF1565C0.toInt(), 0xFF00E5FF.toInt())
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(3), 0xFFF5C542.toInt())
        }
    }

    private fun showBubble() {
        wm = getSystemService(WindowManager::class.java)
        val b = TextView(this).apply {
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            elevation = dp(8).toFloat()
        }
        bubble = b
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            dp(64), dp(64), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16); y = dp(220)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        b.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    params.x = startX + dx; params.y = startY + dy
                    try { wm?.updateViewLayout(b, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap()
                    true
                }
                else -> false
            }
        }
        b.setOnLongClickListener {
            Toast.makeText(this, "Floating button বন্ধ হলো", Toast.LENGTH_SHORT).show()
            stopSelf(); true
        }
        try { wm?.addView(b, params) } catch (_: Exception) { stopSelf() }
        paint()
    }

    private fun onTap() {
        if (RecorderService.isRecording) {
            startService(Intent(this, RecorderService::class.java).setAction(RecorderService.ACTION_STOP))
            Toast.makeText(this, "রেকর্ডিং বন্ধ হচ্ছে…", Toast.LENGTH_SHORT).show()
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(painter)
        try { bubble?.let { wm?.removeView(it) } } catch (_: Exception) {}
        bubble = null
        super.onDestroy()
    }
}
