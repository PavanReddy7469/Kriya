package com.pavan.kriya.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pavan.kriya.MainActivity
import com.pavan.kriya.R
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.service.BubbleService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream

/**
 * Offline "Hey Kriya" wake-word listener using Vosk in a microphone foreground service.
 * Respects headset-only, Bluetooth toggle, TTS speaking guard, phone call guard,
 * 2-match false-trigger reduction, and 30-minute screen-off auto-stop.
 */
class WakeWordService : Service() {

    companion object {
        private const val TAG = "Kriya"
        private const val CHANNEL_ID = "kriya_wake_word"
        private const val NOTIF_ID = 2002
        const val ACTION_START = "com.pavan.kriya.WAKE_START"
        const val ACTION_STOP = "com.pavan.kriya.WAKE_STOP"
        private const val SAMPLE_RATE = 16000
        private const val ASSET_MODEL_DIR = "vosk-model-small-en-in"
        private const val GRAMMAR = "[\"hey kriya\", \"[unk]\"]"
        private const val SCREEN_OFF_AUTO_STOP_MS = 30 * 60 * 1000L

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null
    private var voskModel: Model? = null
    private var headsetCallback: AudioDeviceCallback? = null
    private var activeSource: HeadsetAudioHelper.HeadsetSource = HeadsetAudioHelper.HeadsetSource.None

    @Volatile
    private var screenOffAtMs: Long = 0L

    @Volatile
    private var pauseUntilMs: Long = 0L

    private var lastListeningFlushMs: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOffAtMs = System.currentTimeMillis()
                    Log.d(TAG, "WakeWordService: screen off, 30-min idle timer started")
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOffAtMs = 0L
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        startForegroundWithMicType(buildNotification("Starting wake-word listener…"))

        activeSource = HeadsetAudioHelper.getActiveSource(this)
        Log.i(TAG, "WakeWordService started; active audio source=${HeadsetAudioHelper.getActiveSourceLabel(this)}")

        headsetCallback = HeadsetAudioHelper.registerHeadsetCallback(this) { newSource ->
            activeSource = newSource
            Log.i(TAG, "WakeWordService audio source changed: ${HeadsetAudioHelper.getActiveSourceLabel(this)}")
            updateNotification(statusTextForSource(newSource))
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Log.i(TAG, "WakeWordService stopping by user action")
            stopSelf()
            return START_NOT_STICKY
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "WakeWordService: RECORD_AUDIO permission missing")
            stopSelf()
            return START_NOT_STICKY
        }

        if (listenJob == null || listenJob?.isActive != true) {
            listenJob = scope.launch { runWakeWordLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        flushListeningTime()
        listenJob?.cancel()
        headsetCallback?.let { cb ->
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.unregisterAudioDeviceCallback(cb)
        }
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        HeadsetAudioHelper.clearPreferredMic(this)
        try {
            voskModel?.close()
        } catch (_: Exception) {
        }
        voskModel = null
        scope.cancel()
        Log.i(TAG, "WakeWordService destroyed")
        super.onDestroy()
    }

    private fun startForegroundWithMicType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private suspend fun runWakeWordLoop() {
        val modelDir = resolveOrUnpackModelDir()
        if (modelDir == null) {
            Log.w(TAG, "Vosk model not found in assets/$ASSET_MODEL_DIR or external files")
            updateNotification("Wake-word model missing (see assets/$ASSET_MODEL_DIR/README.txt)")
            delay(4000)
            stopSelf()
            return
        }

        val model = try {
            Model(modelDir.absolutePath).also { voskModel = it }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load Vosk model from ${modelDir.absolutePath}: ${e.message}", e)
            stopSelf()
            return
        }

        val recognizer = try {
            Recognizer(model, SAMPLE_RATE.toFloat(), GRAMMAR)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create Vosk recognizer: ${e.message}", e)
            stopSelf()
            return
        }

        updateNotification(statusTextForSource(activeSource))
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val buffer = ShortArray(minBuf / 2)

        var firstHitAtMs = 0L
        var consecutiveHits = 0
        lastListeningFlushMs = System.currentTimeMillis()

        try {
            while (scope.isActive) {
                if (shouldAutoStopForScreenOff()) {
                    Log.i(TAG, "WakeWordService auto-stopping after 30 min idle with screen off")
                    stopSelf()
                    break
                }

                if (!canListenNow()) {
                    HeadsetAudioHelper.clearPreferredMic(this)
                    flushListeningTime()
                    delay(500)
                    lastListeningFlushMs = System.currentTimeMillis()
                    continue
                }

                HeadsetAudioHelper.preferHeadsetMic(this)
                val record = createAudioRecord(minBuf)
                if (record == null) {
                    Log.w(TAG, "WakeWordService: AudioRecord failed to initialize")
                    delay(1000)
                    continue
                }

                try {
                    record.startRecording()
                    Log.d(TAG, "WakeWordService AudioRecord active (${HeadsetAudioHelper.getActiveSourceLabel(this)})")

                    while (scope.isActive && canListenNow() && !shouldAutoStopForScreenOff()) {
                        val read = record.read(buffer, 0, buffer.size)
                        if (read <= 0) {
                            delay(20)
                            continue
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastListeningFlushMs >= 10_000L) {
                            SettingsStore.addListeningTimeMs(this, now - lastListeningFlushMs)
                            lastListeningFlushMs = now
                        }

                        val isFinal = recognizer.acceptWaveForm(buffer, read)
                        val jsonStr = if (isFinal) recognizer.result else recognizer.partialResult
                        val detectedText = extractText(jsonStr, isFinal)

                        if (detectedText.contains("hey kriya")) {
                            if (VoiceFeedback.isCurrentlySpeaking || isInPhoneCall()) {
                                Log.d(TAG, "Wake word ignored (TTS/call active): '$detectedText'")
                                continue
                            }

                            val windowMs = sensitivityWindowMs()
                            if (firstHitAtMs == 0L || now - firstHitAtMs > windowMs) {
                                if (firstHitAtMs != 0L) {
                                    Log.d(TAG, "False trigger guess: single 'hey kriya' hit expired after ${now - firstHitAtMs}ms")
                                }
                                firstHitAtMs = now
                                consecutiveHits = 1
                                Log.d(TAG, "Wake word candidate hit #1 ('$detectedText')")
                            } else {
                                consecutiveHits++
                                if (consecutiveHits >= 2) {
                                    val latencyMs = now - firstHitAtMs
                                    Log.i(TAG, "Wake word CONFIRMED ('hey kriya'), hits=$consecutiveHits, latency=${latencyMs}ms, source=${HeadsetAudioHelper.getActiveSourceLabel(this)}")
                                    firstHitAtMs = 0L
                                    consecutiveHits = 0
                                    screenOffAtMs = 0L
                                    triggerBubbleSpeechCommand()
                                    pauseUntilMs = System.currentTimeMillis() + 7_500L
                                    break
                                }
                            }
                        } else if (firstHitAtMs != 0L && now - firstHitAtMs > sensitivityWindowMs()) {
                            Log.d(TAG, "False trigger guess: candidate expired without 2nd match")
                            firstHitAtMs = 0L
                            consecutiveHits = 0
                        }
                    }
                } finally {
                    try {
                        record.stop()
                    } catch (_: Exception) {
                    }
                    record.release()
                }
            }
        } finally {
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun sensitivityWindowMs(): Long = when (SettingsStore.getWakeSensitivity(this)) {
        "low" -> 1000L
        "high" -> 2200L
        else -> 1500L
    }

    private fun extractText(jsonStr: String, isFinal: Boolean): String {
        return try {
            val obj = JSONObject(jsonStr)
            val key = if (isFinal) "text" else "partial"
            obj.optString(key, "").trim().lowercase()
        } catch (_: Exception) {
            ""
        }
    }

    private fun canListenNow(): Boolean {
        if (System.currentTimeMillis() < pauseUntilMs) return false
        if (VoiceFeedback.isCurrentlySpeaking) return false
        if (isInPhoneCall()) return false

        val source = HeadsetAudioHelper.getActiveSource(this)
        activeSource = source
        if (SettingsStore.isListenHeadsetOnly(this) && source == HeadsetAudioHelper.HeadsetSource.None) {
            return false
        }
        if (source == HeadsetAudioHelper.HeadsetSource.Bluetooth && !SettingsStore.isWakeWordOverBluetooth(this)) {
            return false
        }
        return true
    }

    private fun shouldAutoStopForScreenOff(): Boolean {
        if (!SettingsStore.isAutoStopScreenOff30Min(this)) return false
        val offAt = screenOffAtMs
        return offAt > 0L && System.currentTimeMillis() - offAt >= SCREEN_OFF_AUTO_STOP_MS
    }

    private fun isInPhoneCall(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            val mode = am.mode
            if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE) {
                return true
            }
        }
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return false
        return try {
            @Suppress("DEPRECATION")
            tm.callState != TelephonyManager.CALL_STATE_IDLE
        } catch (_: SecurityException) {
            false
        }
    }

    private fun createAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        return try {
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
            if (record.state == AudioRecord.STATE_INITIALIZED) record else {
                record.release()
                null
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "AudioRecord permission error: ${e.message}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord init error: ${e.message}")
            null
        }
    }

    private fun triggerBubbleSpeechCommand() {
        val intent = Intent(this, BubbleService::class.java).apply {
            action = BubbleService.ACTION_WAKE_WORD_TRIGGER
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun flushListeningTime() {
        if (lastListeningFlushMs > 0L) {
            val now = System.currentTimeMillis()
            val delta = now - lastListeningFlushMs
            if (delta in 1..60_000L) {
                SettingsStore.addListeningTimeMs(this, delta)
            }
            lastListeningFlushMs = now
        }
    }

    private fun resolveOrUnpackModelDir(): File? {
        val internalDir = File(filesDir, "vosk-model")
        if (hasValidModelFiles(internalDir)) return internalDir

        val externalDir = getExternalFilesDir("vosk-model")
        if (externalDir != null && hasValidModelFiles(externalDir)) return externalDir

        val assetEntries = try {
            assets.list(ASSET_MODEL_DIR)?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        if (assetEntries.contains("am") && assetEntries.contains("conf")) {
            copyAssetDir(ASSET_MODEL_DIR, internalDir)
            if (hasValidModelFiles(internalDir)) return internalDir
        }
        return null
    }

    private fun hasValidModelFiles(dir: File): Boolean {
        return File(dir, "am/final.mdl").exists() || File(dir, "conf/model.conf").exists()
    }

    private fun copyAssetDir(assetPath: String, destDir: File) {
        val children = assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output ->
                    input.copyTo(output)
                }
            }
        } else {
            destDir.mkdirs()
            for (child in children) {
                copyAssetDir("$assetPath/$child", File(destDir, child))
            }
        }
    }

    private fun statusTextForSource(source: HeadsetAudioHelper.HeadsetSource): String {
        return when (source) {
            is HeadsetAudioHelper.HeadsetSource.Wired -> "Listening on Wired headset for \"Hey Kriya\""
            is HeadsetAudioHelper.HeadsetSource.Bluetooth -> {
                if (SettingsStore.isWakeWordOverBluetooth(this)) {
                    "Listening on Bluetooth (${source.deviceName}) for \"Hey Kriya\""
                } else {
                    "Paused — Bluetooth wake word disabled in Settings"
                }
            }
            HeadsetAudioHelper.HeadsetSource.None -> {
                if (SettingsStore.isListenHeadsetOnly(this)) {
                    "Paused — plug in or connect a headset"
                } else {
                    "Paused — built-in mic disabled"
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kriya Wake Word",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Kriya Wake Word")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }
}
