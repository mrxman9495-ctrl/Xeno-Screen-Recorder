package com.xeno.screenrecorder

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class RecorderService : Service() {
    companion object {
        const val ACTION_START = "com.xeno.screenrecorder.START"
        const val ACTION_STOP = "com.xeno.screenrecorder.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_INTERNAL = "internal"
        const val EXTRA_MIC = "mic"
        const val EXTRA_ROOT = "root"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_FPS = "fps"
        const val EXTRA_BITRATE = "bitrate"
        const val EXTRA_LANDSCAPE = "landscape"
        @Volatile var isRecording = false
        @Volatile var startedAtMs = 0L
        private const val SAMPLE_RATE = 48000
        private const val CHANNELS = 2
        private const val CHUNK_FRAMES = 1024
    }

    private val running = AtomicBoolean(false)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var videoTrack = -1
    private var audioTrack = -1
    @Volatile private var muxerStarted = false
    private val muxerLock = Any()
    private var hasAudio = false
    private var rootProcess: Process? = null
    private val threads = mutableListOf<Thread>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopRecording(); return START_NOT_STICKY }
            ACTION_START -> {
                if (running.get()) return START_STICKY
                startForegroundWithNotification()
                try {
                    startRecording(intent)
                } catch (e: Exception) {
                    toast("রেকর্ড শুরু হয়নি: ${e.message}")
                    cleanup(deleteOutput = true)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundWithNotification() {
        val channelId = "xeno_recorder"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "XENO Recorder", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("XENO Screen Recorder")
            .setContentText("রেকর্ডিং চলছে… বন্ধ করতে STOP চাপুন")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "STOP", stopIntent).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notification)
        }
    }

    private fun startRecording(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data: Intent = intent.getParcelableExtra(EXTRA_RESULT_DATA)
            ?: throw IllegalStateException("No projection data")
        val useInternal = intent.getBooleanExtra(EXTRA_INTERNAL, true)
        val useMic = intent.getBooleanExtra(EXTRA_MIC, true)
        val useRoot = intent.getBooleanExtra(EXTRA_ROOT, false)
        val maxHeight = intent.getIntExtra(EXTRA_HEIGHT, 1080)
        val fps = intent.getIntExtra(EXTRA_FPS, 30)
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 8_000_000)
        val landscape = intent.getBooleanExtra(EXTRA_LANDSCAPE, true)

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (running.get()) stopRecording() }
        }, Handler(Looper.getMainLooper()))

        // Output file in Movies/XenoRecorder via MediaStore
        val name = "XENO_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/XenoRecorder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Cannot create output file")
        outputPfd = contentResolver.openFileDescriptor(outputUri!!, "w")
            ?: throw IllegalStateException("Cannot open output file")
        muxer = MediaMuxer(outputPfd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        // Display size: fit into quality box, honour orientation, even dimensions
        val wm = getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(metrics)
        var width = metrics.widthPixels
        var height = metrics.heightPixels
        if (landscape && height > width) { val t = width; width = height; height = t }
        if (!landscape && width > height) { val t = width; width = height; height = t }
        val longCap = if (maxHeight >= 1080) 1920 else 1280
        val boxW = if (landscape) longCap else maxHeight
        val boxH = if (landscape) maxHeight else longCap
        val scale = min(boxW.toFloat() / width, boxH.toFloat() / height)
        if (scale < 1f) { width = (width * scale).toInt(); height = (height * scale).toInt() }
        width = max(2, width / 2 * 2); height = max(2, height / 2 * 2)

        // Video encoder (H.264, surface input)
        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        videoCodec!!.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = videoCodec!!.createInputSurface()
        videoCodec!!.start()

        virtualDisplay = projection!!.createVirtualDisplay(
            "XenoRecorder", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null
        )

        hasAudio = useInternal || useMic
        running.set(true)
        isRecording = true
        startedAtMs = android.os.SystemClock.elapsedRealtime()

        threads.add(Thread({ drainVideo() }, "xeno-video").apply { start() })
        if (hasAudio) startAudio(useInternal, useMic, useRoot)
        toast("রেকর্ডিং শুরু হয়েছে")
    }

    // ---------- Audio: internal (playback capture) + mic, mixed, AAC ----------

    private fun audioFormat(): AudioFormat = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
        .build()

    private fun makeMicRecord(): AudioRecord? = try {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(audioFormat())
            .setBufferSizeInBytes(max(minBuf, SAMPLE_RATE))
            .build().takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    } catch (e: Exception) { null }

    private fun makeInternalRecord(): AudioRecord? = try {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection!!)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(config)
            .setAudioFormat(audioFormat())
            .setBufferSizeInBytes(max(minBuf, SAMPLE_RATE))
            .build().takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    } catch (e: Exception) { null }

    /**
     * Optional root fallback. Best effort only: if KernelSU root (su) and tinycap
     * exist, capture raw PCM from the audio HAL to a side WAV file. Device support
     * varies a lot, so any failure falls back to normal playback capture.
     * Returns a PCM byte source, or null if root capture is not available.
     */
    private fun tryRootPcmSource(): (() -> ByteArray?)? {
        return try {
            val probe = ProcessBuilder("su", "-c", "id; which tinycap").redirectErrorStream(true).start()
            val out = probe.inputStream.bufferedReader().readText()
            probe.waitFor()
            if (!out.contains("uid=0") || !out.contains("tinycap")) {
                toast("Root Mode: su/tinycap পাওয়া যায়নি, normal internal audio চলবে")
                return null
            }
            // tinycap to stdout is not supported on all builds; capture to file and
            // tell the user. Live mixing from HAL is device-specific.
            val sideFile = File(getExternalFilesDir(null), "xeno_root_audio.wav")
            rootProcess = ProcessBuilder("su", "-c", "tinycap ${sideFile.absolutePath} -r $SAMPLE_RATE -c 2 -b 16")
                .redirectErrorStream(true).start()
            toast("Root Mode: HAL audio আলাদা WAV ফাইলে রেকর্ড হচ্ছে (experimental)")
            null // main MP4 keeps normal internal+mic path; side file is the fallback
        } catch (e: Exception) {
            toast("Root Mode কাজ করেনি, normal internal audio চলবে")
            null
        }
    }

    private fun startAudio(useInternal: Boolean, useMic: Boolean, useRoot: Boolean) {
        if (useRoot) tryRootPcmSource()

        val mic = if (useMic) makeMicRecord() else null
        val internal = if (useInternal) makeInternalRecord() else null
        if (useMic && mic == null) toast("Microphone পাওয়া যায়নি")
        if (useInternal && internal == null) toast("Internal audio পাওয়া যায়নি")

        if (mic == null && internal == null) {
            hasAudio = false
            maybeStartMuxer()
            return
        }

        // AAC encoder
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audioCodec!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        audioCodec!!.start()

        val chunkBytes = CHUNK_FRAMES * CHANNELS * 2
        val micQueue = ConcurrentLinkedQueue<ByteArray>()
        val intQueue = ConcurrentLinkedQueue<ByteArray>()

        fun reader(record: AudioRecord, queue: ConcurrentLinkedQueue<ByteArray>, name: String) {
            threads.add(Thread({
                try {
                    record.startRecording()
                    while (running.get()) {
                        val buf = ByteArray(chunkBytes)
                        var read = 0
                        while (read < chunkBytes && running.get()) {
                            val n = record.read(buf, read, chunkBytes - read)
                            if (n <= 0) break
                            read += n
                        }
                        if (read > 0) {
                            if (queue.size > 100) queue.poll()
                            queue.add(if (read == chunkBytes) buf else buf.copyOf(read))
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { record.stop() } catch (_: Exception) {}
                    record.release()
                }
            }, name).apply { start() })
        }
        mic?.let { reader(it, micQueue, "xeno-mic") }
        internal?.let { reader(it, intQueue, "xeno-internal") }

        threads.add(Thread({
            var framesWritten = 0L
            val info = MediaCodec.BufferInfo()
            try {
                while (running.get() || micQueue.isNotEmpty() || intQueue.isNotEmpty()) {
                    val micChunk = if (mic != null) micQueue.poll() else null
                    val intChunk = if (internal != null) intQueue.poll() else null
                    if (micChunk == null && intChunk == null) {
                        if (!running.get()) break
                        Thread.sleep(5); continue
                    }
                    val mixed = mix(micChunk, intChunk, chunkBytes)
                    val ptsUs = framesWritten * 1_000_000L / SAMPLE_RATE
                    framesWritten += CHUNK_FRAMES
                    feedAudio(mixed, ptsUs)
                    drainAudio(info, endOfStream = false)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    feedAudio(ByteArray(0), framesWritten * 1_000_000L / SAMPLE_RATE, eos = true)
                    drainAudio(info, endOfStream = true)
                } catch (_: Exception) {}
            }
        }, "xeno-audio-mix").apply { start() })
    }

    private fun mix(a: ByteArray?, b: ByteArray?, size: Int): ByteArray {
        if (a == null && b == null) return ByteArray(size)
        if (a == null) return pad(b!!, size)
        if (b == null) return pad(a, size)
        val out = ByteArray(size)
        val ba = ByteBuffer.wrap(pad(a, size)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val bb = ByteBuffer.wrap(pad(b, size)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val bo = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (bo.hasRemaining()) {
            val v = ba.get().toInt() + bb.get().toInt()
            bo.put(max(-32768, min(32767, v)).toShort())
        }
        return out
    }

    private fun pad(data: ByteArray, size: Int): ByteArray =
        if (data.size == size) data else data.copyOf(size)

    private fun feedAudio(data: ByteArray, ptsUs: Long, eos: Boolean = false) {
        val codec = audioCodec ?: return
        val idx = codec.dequeueInputBuffer(10_000)
        if (idx < 0) return
        val buf = codec.getInputBuffer(idx) ?: return
        buf.clear()
        if (data.isNotEmpty()) buf.put(data, 0, min(data.size, buf.capacity()))
        codec.queueInputBuffer(
            idx, 0, min(data.size, buf.capacity()), ptsUs,
            if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
        )
    }

    private fun drainAudio(info: MediaCodec.BufferInfo, endOfStream: Boolean) {
        val codec = audioCodec ?: return
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrack < 0) audioTrack = muxer!!.addTrack(codec.outputFormat)
                    }
                    maybeStartMuxer()
                }
                idx >= 0 -> {
                    val buf = codec.getOutputBuffer(idx)
                    if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        writeSample(audioTrack, buf, info)
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(idx, false)
                    if (eos) return
                }
                else -> return
            }
        }
    }

    // ---------- Video drain ----------

    private fun drainVideo() {
        val codec = videoCodec ?: return
        val info = MediaCodec.BufferInfo()
        var firstPts = -1L
        try {
            while (running.get()) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (videoTrack < 0) videoTrack = muxer!!.addTrack(codec.outputFormat)
                        }
                        maybeStartMuxer()
                    }
                    idx >= 0 -> {
                        val buf = codec.getOutputBuffer(idx)
                        if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            if (firstPts < 0) firstPts = info.presentationTimeUs
                            val outInfo = MediaCodec.BufferInfo().apply {
                                set(info.offset, info.size, max(0, info.presentationTimeUs - firstPts), info.flags)
                            }
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            writeSample(videoTrack, buf, outInfo)
                        }
                        codec.releaseOutputBuffer(idx, false)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun maybeStartMuxer() {
        synchronized(muxerLock) {
            if (muxerStarted) return
            if (videoTrack >= 0 && (!hasAudio || audioTrack >= 0)) {
                muxer?.start()
                muxerStarted = true
            }
        }
    }

    private fun writeSample(track: Int, buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (track < 0) return
        // Wait briefly for muxer start so early samples are not lost
        var waited = 0
        while (!muxerStarted && waited < 200) { Thread.sleep(10); waited++ }
        if (!muxerStarted) return
        synchronized(muxerLock) {
            try { muxer?.writeSampleData(track, buf, info) } catch (_: Exception) {}
        }
    }

    // ---------- Stop / cleanup ----------

    @Synchronized
    private fun stopRecording() {
        if (!running.getAndSet(false)) { cleanup(deleteOutput = false); stopSelf(); return }
        isRecording = false
        try { rootProcess?.destroy() } catch (_: Exception) {}
        // Give audio/video threads a moment to flush
        Thread.sleep(600)
        cleanup(deleteOutput = false)
        toast("সেভ হয়েছে: Movies/XenoRecorder")
        stopSelf()
    }

    private fun cleanup(deleteOutput: Boolean) {
        running.set(false)
        isRecording = false
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { videoCodec?.stop(); videoCodec?.release() } catch (_: Exception) {}
        try { audioCodec?.stop(); audioCodec?.release() } catch (_: Exception) {}
        synchronized(muxerLock) {
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            muxerStarted = false
        }
        try { outputPfd?.close() } catch (_: Exception) {}
        outputUri?.let { uri ->
            try {
                if (deleteOutput) contentResolver.delete(uri, null, null)
                else contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
            } catch (_: Exception) {}
        }
        projection = null; virtualDisplay = null; videoCodec = null; audioCodec = null
        muxer = null; outputUri = null; outputPfd = null
        videoTrack = -1; audioTrack = -1; threads.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        if (running.get()) cleanup(deleteOutput = false)
        super.onDestroy()
    }

    private fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }
}
