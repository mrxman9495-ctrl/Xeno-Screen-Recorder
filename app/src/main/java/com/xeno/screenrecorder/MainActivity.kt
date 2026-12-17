package com.xeno.screenrecorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var recordBtn: Button
    private lateinit var internalSwitch: Switch
    private lateinit var micSwitch: Switch
    private lateinit var rootSwitch: Switch
    private lateinit var qualitySpinner: Spinner
    private lateinit var fpsSpinner: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(0xFF0B0F1A.toInt())
        }
        fun label(text: String, size: Float = 18f, color: Int = 0xFFFFFFFF.toInt()) =
            TextView(this).apply { this.text = text; textSize = size; setTextColor(color); setPadding(0, 18, 0, 8) }
        fun toggle(text: String, key: String, def: Boolean) = Switch(this).apply {
            this.text = text; textSize = 18f; setTextColor(0xFFFFFFFF.toInt())
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
        }

        root.addView(label("XENO Screen Recorder", 28f, 0xFF00E5FF.toInt()))
        root.addView(label("Internal audio + Microphone একসাথে রেকর্ড করুন", 16f, 0xFFB0BEC5.toInt()))

        internalSwitch = toggle("Internal Audio (গেম/ভিডিওর শব্দ)", "internal", true)
        micSwitch = toggle("Microphone (আপনার গলা)", "mic", true)
        rootSwitch = toggle("Root Mode (KernelSU, optional)", "root", false)
        root.addView(internalSwitch); root.addView(micSwitch); root.addView(rootSwitch)
        root.addView(label("Root Mode শুধু তখনই চালু করুন যখন কোনো app internal audio block করে। Restart দিলে temporary root চলে যাবে।", 13f, 0xFFFFCC80.toInt()))

        root.addView(label("Quality"))
        qualitySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1080p", "720p"))
            setSelection(prefs.getInt("quality", 0))
        }
        root.addView(qualitySpinner)
        root.addView(label("FPS"))
        fpsSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("30 FPS", "60 FPS"))
            setSelection(prefs.getInt("fps", 0))
        }
        root.addView(fpsSpinner)

        recordBtn = Button(this).apply {
            textSize = 22f
            setPadding(0, 36, 0, 36)
            setOnClickListener { onRecordClicked() }
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = 48
        root.addView(recordBtn, lp)

        status = label("", 15f, 0xFFB0BEC5.toInt()).apply { gravity = Gravity.CENTER }
        root.addView(status)
        root.addView(label("ভিডিও সেভ হবে: Movies/XenoRecorder\nকিছু app (banking, DRM video) internal audio block করে — এটা Android-এর নিয়ম।", 13f, 0xFF90A4AE.toInt()))

        setContentView(ScrollView(this).apply { addView(root) })
        updateUi()
    }

    override fun onResume() { super.onResume(); updateUi() }

    private fun updateUi() {
        val rec = RecorderService.isRecording
        recordBtn.text = if (rec) "■  STOP / বন্ধ করুন" else "●  RECORD / রেকর্ড শুরু"
        recordBtn.setBackgroundColor(if (rec) 0xFF424242.toInt() else 0xFFE53935.toInt())
        recordBtn.setTextColor(0xFFFFFFFF.toInt())
        status.text = if (rec) "রেকর্ডিং চলছে… notification থেকেও বন্ধ করা যাবে।" else "Ready"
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
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().putInt("quality", qualitySpinner.selectedItemPosition)
            .putInt("fps", fpsSpinner.selectedItemPosition).apply()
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
            putExtra(RecorderService.EXTRA_HEIGHT, if (qualitySpinner.selectedItemPosition == 0) 1080 else 720)
            putExtra(RecorderService.EXTRA_FPS, if (fpsSpinner.selectedItemPosition == 0) 30 else 60)
        }
        startForegroundService(intent)
        status.text = "রেকর্ডিং শুরু হচ্ছে…"
        recordBtn.postDelayed({ updateUi() }, 1000)
    }
}
