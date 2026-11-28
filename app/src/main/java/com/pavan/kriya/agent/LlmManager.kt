package com.pavan.kriya.agent

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed class ModelStatus {
    data object NotLoaded : ModelStatus()
    data class Copying(val percent: Int) : ModelStatus()
    data object Loading : ModelStatus()
    data class Ready(val backendName: String) : ModelStatus()
    data class Error(val reason: String) : ModelStatus()
}

/**
 * Singleton manager for the on-device Gemma-4-E2B-it (.litertlm) model via LiteRT-LM.
 * Handles SAF model import, RAM checks, GPU->CPU fallback, pre-warming, and 5-minute idle release.
 */
object LlmManager {

    private const val TAG = "Kriya"
    private const val PREFS_NAME = "kriya_llm_prefs"
    private const val KEY_MODEL_PATH = "model_path"
    private const val KEY_SPECULATIVE_DECODING = "speculative_decoding"
    private const val KEY_TOOL_CALLING = "tool_calling_enabled"
    private const val IDLE_TIMEOUT_MS = 5 * 60 * 1000L
    private const val MIN_FREE_RAM_BYTES = 2_400L * 1024L * 1024L
    const val MAX_NUM_TOKENS = 4000

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineMutex = Mutex()

    private var engine: Engine? = null
    private var activeBackend: String = "None"
    private var idleJob: Job? = null

    private val _status = MutableStateFlow<ModelStatus>(ModelStatus.NotLoaded)
    val status: StateFlow<ModelStatus> = _status.asStateFlow()

    fun getSavedModelPath(context: Context): String? {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MODEL_PATH, null)
        return path?.takeIf { File(it).exists() }
    }

    private fun saveModelPath(context: Context, path: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODEL_PATH, path)
            .apply()
    }

    fun isSpeculativeDecodingEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SPECULATIVE_DECODING, false)
    }

    fun setSpeculativeDecodingEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPECULATIVE_DECODING, enabled)
            .apply()
        Log.i(TAG, "Speculative decoding set to $enabled")
    }

    /**
     * Hidden setting: LiteRT-LM tool calling is OFF by default in favor of plain-text
     * plan-once-then-execute generation.
     */
    fun isToolCallingEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_TOOL_CALLING, false)
    }

    fun setToolCallingEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TOOL_CALLING, enabled)
            .apply()
        Log.i(TAG, "LiteRT-LM tool calling set to $enabled")
    }

    fun isReady(): Boolean = engine != null && _status.value is ModelStatus.Ready

    fun currentBackendName(): String = activeBackend

    fun getEngine(): Engine? {
        touchIdleTimer()
        return engine
    }

    /**
     * Copies a .litertlm model selected via SAF into getExternalFilesDir("models") with progress.
     */
    suspend fun copyModelFromUri(
        context: Context,
        uri: Uri,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val modelsDir = context.getExternalFilesDir("models")
                ?: File(context.filesDir, "models")
            if (!modelsDir.exists()) modelsDir.mkdirs()

            val fileName = resolveFileName(context, uri) ?: "gemma-4-e2b-it.litertlm"
            val destFile = File(modelsDir, fileName)
            val totalSize = resolveFileSize(context, uri)

            _status.value = ModelStatus.Copying(0)
            onProgress(0)

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(1024 * 1024) // 1 MB buffer
                    var bytesCopied = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        bytesCopied += read
                        if (totalSize > 0) {
                            val pct = ((bytesCopied * 100) / totalSize).toInt().coerceIn(0, 100)
                            if (pct != lastPercent) {
                                lastPercent = pct
                                _status.value = ModelStatus.Copying(pct)
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            } ?: return@withContext Result.failure(IllegalStateException("Could not open selected file"))

            saveModelPath(context, destFile.absolutePath)
            Log.i(TAG, "Copied model to ${destFile.absolutePath} (${destFile.length() / (1024 * 1024)} MB)")
            _status.value = ModelStatus.NotLoaded
            Result.success(destFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy model: ${e.message}", e)
            _status.value = ModelStatus.Error("Copy failed: ${e.localizedMessage}")
            Result.failure(e)
        }
    }

    /**
     * Loads the saved model into memory (GPU first, falling back to CPU).
     */
    suspend fun loadModel(context: Context): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (engine != null && _status.value is ModelStatus.Ready) {
                touchIdleTimer()
                return@withLock true
            }

            val modelPath = getSavedModelPath(context)
            if (modelPath == null) {
                _status.value = ModelStatus.Error("No model file loaded")
                return@withLock false
            }

            val availRam = getAvailableRamBytes(context)
            val availMb = availRam / (1024L * 1024L)
            Log.d(TAG, "Available RAM before model load: ${availMb} MB")
            if (availRam < MIN_FREE_RAM_BYTES) {
                val msg = "Low free RAM (${availMb} MB free). Close other apps before loading (~2.4 GB needed)."
                Log.w(TAG, msg)
                _status.value = ModelStatus.Error(msg)
                return@withLock false
            }

            _status.value = ModelStatus.Loading
            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            val cacheDir = context.cacheDir.absolutePath

            // Default to CPU on this device; speculative decoding is disabled on CPU.
            if (isSpeculativeDecodingEnabled(context)) {
                Log.i(TAG, "Disabling speculative decoding while running on CPU backend")
            }

            val cpuResult = runCatching {
                val cfg = EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU(),
                    maxNumTokens = MAX_NUM_TOKENS,
                    cacheDir = cacheDir
                )
                Engine(cfg).also { it.initialize() }
            }

            if (cpuResult.isSuccess) {
                engine = cpuResult.getOrThrow()
                activeBackend = "CPU"
                _status.value = ModelStatus.Ready("CPU")
                Log.i(TAG, "LiteRT-LM initialized on CPU backend (maxTokens=$MAX_NUM_TOKENS, speculative=false)")
                touchIdleTimer()
                return@withLock true
            }

            val err = cpuResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"
            Log.e(TAG, "LiteRT-LM failed to initialize on CPU: $err")
            _status.value = ModelStatus.Error("Init failed: $err")
            false
        }
    }

    /**
     * Releases a failing GPU engine and reloads the model on CPU, updating status to
     * "Ready (CPU – GPU unavailable)".
     */
    suspend fun fallbackToCpu(context: Context): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            val modelPath = getSavedModelPath(context)
            if (modelPath == null) {
                _status.value = ModelStatus.Error("No model file loaded")
                return@withLock false
            }

            Log.w(TAG, "GPU inference failed; releasing GPU engine and reloading on CPU")
            runCatching { engine?.close() }
            engine = null
            activeBackend = "None"
            _status.value = ModelStatus.Loading

            val cpuResult = runCatching {
                val cfg = EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU(),
                    maxNumTokens = MAX_NUM_TOKENS,
                    cacheDir = context.cacheDir.absolutePath
                )
                Engine(cfg).also { it.initialize() }
            }

            if (cpuResult.isSuccess) {
                engine = cpuResult.getOrThrow()
                activeBackend = "CPU"
                _status.value = ModelStatus.Ready("CPU – GPU unavailable")
                Log.i(TAG, "Reloaded LiteRT-LM on CPU (GPU unavailable)")
                touchIdleTimer()
                true
            } else {
                val err = cpuResult.exceptionOrNull()?.localizedMessage ?: "CPU fallback failed"
                Log.e(TAG, "CPU fallback failed: $err")
                _status.value = ModelStatus.Error("CPU fallback failed: $err")
                false
            }
        }
    }

    /**
     * Quick diagnostic check from the setup screen: sends "Reply with OK" and reports latency & backend.
     */
    suspend fun testModel(context: Context): Result<String> = withContext(Dispatchers.IO) {
        if (!isReady() && !loadModel(context)) {
            val reason = (status.value as? ModelStatus.Error)?.reason ?: "Model not loaded"
            return@withContext Result.failure(IllegalStateException(reason))
        }

        suspend fun runOnce(): String {
            val eng = getEngine() ?: throw IllegalStateException("Engine not initialized")
            val config = ConversationConfig(
                samplerConfig = SamplerConfig(temperature = 0.1, topK = 10, topP = 0.95)
            )
            return eng.createConversation(config).use { conv ->
                conv.sendMessageAsync("Reply with OK").toList().joinToString("").trim()
            }
        }

        val startMs = System.currentTimeMillis()
        val firstAttempt = runCatching { runOnce() }
        if (firstAttempt.isSuccess) {
            val latencyMs = System.currentTimeMillis() - startMs
            val backend = currentBackendName()
            val reply = firstAttempt.getOrThrow()
            Log.i(TAG, "Test model OK | backend=$backend | latency=${latencyMs}ms | reply=\"$reply\"")
            return@withContext Result.success("Reply: \"$reply\" • ${latencyMs}ms • backend=$backend")
        }

        val err = firstAttempt.exceptionOrNull()
        if (currentBackendName() == "GPU") {
            Log.w(TAG, "Test model failed on GPU (${err?.message}); retrying on CPU")
            if (fallbackToCpu(context)) {
                val retryStartMs = System.currentTimeMillis()
                val retryAttempt = runCatching { runOnce() }
                if (retryAttempt.isSuccess) {
                    val latencyMs = System.currentTimeMillis() - retryStartMs
                    val backend = currentBackendName()
                    val reply = retryAttempt.getOrThrow()
                    Log.i(TAG, "Test model OK (CPU fallback) | backend=$backend | latency=${latencyMs}ms | reply=\"$reply\"")
                    return@withContext Result.success("Reply: \"$reply\" • ${latencyMs}ms • backend=$backend")
                }
                val retryErr = retryAttempt.exceptionOrNull()
                Log.e(TAG, "Test model failed on CPU retry: ${retryErr?.message}", retryErr)
                return@withContext Result.failure(retryErr ?: IllegalStateException("Test failed"))
            }
        }

        Log.e(TAG, "Test model failed: ${err?.message}", err)
        Result.failure(err ?: IllegalStateException("Test failed"))
    }

    /**
     * Pre-warms the model in the background (e.g. when the bubble command box opens).
     */
    fun prewarmAsync(context: Context) {
        val appCtx = context.applicationContext
        if (getSavedModelPath(appCtx) == null) return
        if (isReady()) {
            touchIdleTimer()
            return
        }
        managerScope.launch {
            Log.d(TAG, "Pre-warming LiteRT-LM model...")
            loadModel(appCtx)
        }
    }

    fun touchIdleTimer() {
        idleJob?.cancel()
        idleJob = managerScope.launch {
            delay(IDLE_TIMEOUT_MS)
            Log.i(TAG, "Model idle for 5 minutes; releasing LiteRT-LM engine")
            release()
        }
    }

    suspend fun release() {
        engineMutex.withLock {
            idleJob?.cancel()
            idleJob = null
            runCatching { engine?.close() }
            engine = null
            activeBackend = "None"
            if (_status.value is ModelStatus.Ready) {
                _status.value = ModelStatus.NotLoaded
            }
            Log.i(TAG, "LiteRT-LM engine released")
        }
    }

    private fun getAvailableRamBytes(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem
    }

    private fun resolveFileName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getString(0)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun resolveFileSize(context: Context, uri: Uri): Long {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    return cursor.getLong(0)
                }
            }
        return -1L
    }
}
