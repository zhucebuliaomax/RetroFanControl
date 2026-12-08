package io.github.zhucebuliaomax.retrocontrol.service

import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure, deterministic adaptive-backoff polling schedule used when the root event-log stream is
 * unavailable or exits unexpectedly.
 */
internal class AdaptiveForegroundPollPolicy(
    private val fastIntervalMs: Long = FAST_INTERVAL_MS,
    private val mediumIntervalMs: Long = MEDIUM_INTERVAL_MS,
    private val slowIntervalMs: Long = SLOW_INTERVAL_MS,
    private val fastPollCount: Int = FAST_POLL_COUNT,
    private val mediumBackoffAfterMs: Long = MEDIUM_BACKOFF_AFTER_MS,
    private val slowBackoffAfterMs: Long = SLOW_BACKOFF_AFTER_MS,
) {
    companion object {
        const val FAST_INTERVAL_MS = 1_500L
        const val MEDIUM_INTERVAL_MS = 2_500L
        const val SLOW_INTERVAL_MS = 4_000L
        const val FAST_POLL_COUNT = 3
        const val MEDIUM_BACKOFF_AFTER_MS = 10_000L
        const val SLOW_BACKOFF_AFTER_MS = 30_000L
    }

    private var lastPackage: String? = null
    private var stableSinceMs: Long = 0L
    private var fastPollsRemaining: Int = 0
    private var initialized: Boolean = false

    fun resetToFast(nowMs: Long) {
        fastPollsRemaining = fastPollCount
        stableSinceMs = nowMs
    }

    fun nextDelayMs(observedPackage: String?, nowMs: Long): Long {
        if (!initialized || observedPackage != lastPackage) {
            initialized = true
            lastPackage = observedPackage
            stableSinceMs = nowMs
            fastPollsRemaining = fastPollCount
            return fastIntervalMs
        }
        if (fastPollsRemaining > 0) {
            fastPollsRemaining--
            return fastIntervalMs
        }
        val stableMs = (nowMs - stableSinceMs).coerceAtLeast(0L)
        return when {
            stableMs >= slowBackoffAfterMs -> slowIntervalMs
            stableMs >= mediumBackoffAfterMs -> mediumIntervalMs
            else -> fastIntervalMs
        }
    }
}

/** Line-oriented event stream for Android's `events` logcat buffer. */
internal interface ForegroundEventStream {
    /** Starts or resumes event emission. Returns false if the underlying stream cannot start. */
    fun startStreaming(): Boolean

    /** Stops active logcat emission without tearing down the reusable root shell. */
    fun stopStreaming()

    /** Blocks until the next log line arrives, or returns null on stop/EOF/error. */
    fun readLine(): String?

    /** Permanently shuts down the stream and any child processes. */
    fun close()
}

/**
 * Streams ActivityManager/WindowManager events via a single lazily spawned persistent `su` shell.
 *
 * Pausing terminates only the background `logcat` child (0 CPU/wakeups while screen-off) while
 * keeping the parent `su` shell alive so unlocking does not re-spawn `su` or repeat root toasts.
 * Only one reader thread ever consumes stdout at a time; control markers carry session IDs so
 * stale markers from an earlier pause never disrupt a resumed session.
 */
internal class RootLogcatEventStream : ForegroundEventStream {
    companion object {
        private const val STREAM_READY_PREFIX = "__RC_STREAM_READY__:"
        private const val STREAM_STOPPED_PREFIX = "__RC_STREAM_STOPPED__:"
        private const val STREAM_EXITED_PREFIX = "__RC_STREAM_EXITED__:"
        private const val CLOSE_WAIT_TIMEOUT_MS = 300L
        private const val DESTROY_WAIT_TIMEOUT_MS = 100L

        private val SHELL_INIT_SCRIPT = """
            LOGCAT_PID=""
            stop_lc() {
              if [ -n "${'$'}LOGCAT_PID" ]; then
                kill -TERM "${'$'}LOGCAT_PID" 2>/dev/null
                wait "${'$'}LOGCAT_PID" 2>/dev/null
                LOGCAT_PID=""
              fi
            }
            start_lc() {
              SESSION_ID="${'$'}1"
              stop_lc
              (
                CHILD=""
                STOPPED=0
                trap 'STOPPED=1; [ -n "${'$'}CHILD" ] && kill -TERM "${'$'}CHILD" 2>/dev/null' TERM INT HUP
                logcat -b events -v tag -T 1 -s wm_set_resumed_activity wm_focused_root_task </dev/null &
                CHILD=${'$'}!
                if [ "${'$'}STOPPED" -eq 1 ]; then
                  kill -TERM "${'$'}CHILD" 2>/dev/null
                  wait "${'$'}CHILD" 2>/dev/null
                  exit 0
                fi
                wait "${'$'}CHILD" 2>/dev/null
                if [ "${'$'}STOPPED" -eq 1 ]; then
                  [ -n "${'$'}CHILD" ] && kill -TERM "${'$'}CHILD" 2>/dev/null
                  wait "${'$'}CHILD" 2>/dev/null
                  exit 0
                fi
                echo "${STREAM_EXITED_PREFIX}${'$'}SESSION_ID"
              ) &
              LOGCAT_PID=${'$'}!
              echo "${STREAM_READY_PREFIX}${'$'}SESSION_ID"
            }
            trap 'stop_lc' EXIT HUP TERM
        """.trimIndent() + "\n"
    }

    private data class ShellHandles(
        val process: Process?,
        val writer: BufferedWriter?,
        val reader: BufferedReader?,
    )

    private val controlLock = Any()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    @Volatile
    private var reader: BufferedReader? = null
    @Volatile
    private var activeSessionId: Int = 0
    private var streaming: Boolean = false
    private var closed: Boolean = false

    override fun startStreaming(): Boolean {
        var staleHandles: ShellHandles? = null
        var failedHandles: ShellHandles? = null
        val started = synchronized(controlLock) {
            if (closed) return@synchronized false
            val (w, replaced) = ensureShellLocked()
            staleHandles = replaced
            if (w == null) return@synchronized false
            val sessionId = activeSessionId + 1
            activeSessionId = sessionId
            streaming = true
            val ok = writeCommandLocked(w, "start_lc $sessionId")
            if (!ok) {
                streaming = false
                failedHandles = detachHandlesLocked()
            }
            ok
        }
        staleHandles?.let(::shutdownHandles)
        failedHandles?.let(::shutdownHandles)
        return started
    }

    override fun stopStreaming() {
        var failedHandles: ShellHandles? = null
        synchronized(controlLock) {
            val w = writer
            val proc = process
            val sessionId = activeSessionId
            val wasStreaming = streaming
            streaming = false
            if (w == null || proc == null || !proc.isAlive) return
            if (!wasStreaming) return
            val ok = writeCommandLocked(
                w,
                "stop_lc; echo \"${STREAM_STOPPED_PREFIX}$sessionId\"",
            )
            if (!ok) {
                failedHandles = detachHandlesLocked()
            }
        }
        failedHandles?.let(::shutdownHandles)
    }

    override fun readLine(): String? {
        val currentReader = reader ?: return null
        val sessionId = activeSessionId
        while (true) {
            val line = try {
                currentReader.readLine()
            } catch (_: IOException) {
                null
            }
            if (line == null) {
                val handlesToClose = synchronized(controlLock) {
                    if (reader === currentReader) {
                        streaming = false
                        detachHandlesLocked()
                    } else {
                        null
                    }
                }
                handlesToClose?.let(::shutdownHandles)
                return null
            }
            when {
                line.startsWith(STREAM_READY_PREFIX) -> continue
                line.startsWith(STREAM_STOPPED_PREFIX) -> {
                    val markerId = line.substring(STREAM_STOPPED_PREFIX.length).trim().toIntOrNull()
                    if (markerId == null || markerId >= sessionId) {
                        return null
                    }
                    continue
                }
                line.startsWith(STREAM_EXITED_PREFIX) -> {
                    val markerId = line.substring(STREAM_EXITED_PREFIX.length).trim().toIntOrNull()
                    if (markerId == null || markerId >= sessionId) {
                        synchronized(controlLock) {
                            if (activeSessionId == sessionId) {
                                streaming = false
                            }
                        }
                        return null
                    }
                    continue
                }
                else -> return line
            }
        }
    }

    override fun close() {
        val handles = synchronized(controlLock) {
            closed = true
            streaming = false
            detachHandlesLocked()
        }
        handles?.let(::shutdownHandles)
    }

    private fun ensureShellLocked(): Pair<BufferedWriter?, ShellHandles?> {
        val existingProc = process
        val existingWriter = writer
        val existingReader = reader
        if (existingProc != null && existingProc.isAlive && existingWriter != null && existingReader != null) {
            return existingWriter to null
        }
        val stale = detachHandlesLocked()
        var newProc: Process? = null
        var newWriter: BufferedWriter? = null
        var newReader: BufferedReader? = null
        return try {
            newProc = ProcessBuilder("su")
                .redirectErrorStream(true)
                .start()
            newWriter = BufferedWriter(OutputStreamWriter(newProc.outputStream, Charsets.UTF_8))
            newReader = BufferedReader(InputStreamReader(newProc.inputStream, Charsets.UTF_8))
            newWriter.write(SHELL_INIT_SCRIPT)
            newWriter.flush()
            process = newProc
            writer = newWriter
            reader = newReader
            newWriter to stale
        } catch (_: Throwable) {
            if (newProc != null || newWriter != null || newReader != null) {
                shutdownHandles(ShellHandles(newProc, newWriter, newReader))
            }
            null to stale
        }
    }

    private fun writeCommandLocked(target: BufferedWriter, command: String): Boolean = try {
        target.write(command)
        target.write("\n")
        target.flush()
        true
    } catch (_: IOException) {
        false
    }

    private fun detachHandlesLocked(): ShellHandles? {
        val proc = process
        val w = writer
        val r = reader
        if (proc == null && w == null && r == null) return null
        process = null
        writer = null
        reader = null
        return ShellHandles(process = proc, writer = w, reader = r)
    }

    private fun shutdownHandles(handles: ShellHandles) {
        if (handles.writer != null) {
            runCatching {
                handles.writer.write("stop_lc; exit 0\n")
                handles.writer.flush()
            }
            runCatching { handles.writer.close() }
        }
        if (handles.process != null) {
            runCatching {
                if (!handles.process.waitFor(CLOSE_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    handles.process.destroy()
                    if (!handles.process.waitFor(DESTROY_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                        handles.process.destroyForcibly()
                    }
                }
            }
        }
        if (handles.reader != null) {
            runCatching { handles.reader.close() }
        }
    }
}

/**
 * Monitors foreground application changes with an event-driven root `logcat -b events` stream and
 * falls back seamlessly to adaptive-backoff `dumpsys` polling if the stream is unavailable or exits.
 */
internal class ForegroundAppMonitor(
    private val scope: CoroutineScope,
    private val ignoredPackages: Set<String>,
    private val currentUserId: Int = 0,
    private val resolveCurrentPackage: () -> String? = ForegroundAppResolver::currentPackageName,
    private val eventStreamFactory: () -> ForegroundEventStream = ::RootLogcatEventStream,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val focusedTaskVerifyDelayMs: Long = 150L,
    private val eventStreamRetryCooldownMs: Long = 60_000L,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onForegroundChanged: suspend (String?) -> Unit,
) {
    enum class Mode { IDLE, EVENT_STREAM, ADAPTIVE_POLLING }

    companion object {
        private const val TAG = "ForegroundAppMonitor"
        private const val PREVIOUS_JOB_JOIN_TIMEOUT_MS = 2_000L
    }

    private val lifecycleLock = Any()
    private val emitMutex = Mutex()
    private val generation = AtomicLong(0L)
    private val focusVerifyToken = AtomicLong(0L)

    private var monitorJob: Job? = null
    private var focusVerifyJob: Job? = null
    private var eventStream: ForegroundEventStream? = null
    @Volatile
    private var destroyed: Boolean = false

    @Volatile
    private var lastStreamFailureMs: Long? = null

    @Volatile
    private var lastEmittedPackage: String? = null

    @Volatile
    var activeMode: Mode = Mode.IDLE
        private set

    fun startOrResume() {
        synchronized(lifecycleLock) {
            if (destroyed) return
            val gen = generation.incrementAndGet()
            focusVerifyToken.incrementAndGet()
            focusVerifyJob?.cancel()
            focusVerifyJob = null
            val previousJob = monitorJob
            if (previousJob?.isActive == true) {
                previousJob.cancel()
                runCatching { eventStream?.stopStreaming() }
            }
            monitorJob = scope.launch(ioDispatcher) {
                runMonitorLoop(gen = gen, previousJob = previousJob)
            }
        }
    }

    fun pause() {
        synchronized(lifecycleLock) {
            generation.incrementAndGet()
            focusVerifyToken.incrementAndGet()
            focusVerifyJob?.cancel()
            focusVerifyJob = null
            monitorJob?.cancel()
            activeMode = Mode.IDLE
            runCatching { eventStream?.stopStreaming() }
        }
    }

    fun destroy() {
        val streamToClose: ForegroundEventStream?
        synchronized(lifecycleLock) {
            destroyed = true
            generation.incrementAndGet()
            focusVerifyToken.incrementAndGet()
            focusVerifyJob?.cancel()
            focusVerifyJob = null
            monitorJob?.cancel()
            monitorJob = null
            activeMode = Mode.IDLE
            streamToClose = eventStream
            eventStream = null
        }
        if (streamToClose != null) {
            runCatching { streamToClose.close() }
        }
    }

    fun currentPackage(): String? = lastEmittedPackage

    private suspend fun runMonitorLoop(gen: Long, previousJob: Job?) {
        try {
            if (previousJob != null) {
                previousJob.cancel()
                withTimeoutOrNull(PREVIOUS_JOB_JOIN_TIMEOUT_MS) {
                    previousJob.join()
                }
            }
            if (!isGenerationActive(gen)) return

            val initialResult = runCatching { resolveCurrentPackage() }
            if (!isGenerationActive(gen)) return
            if (initialResult.isSuccess) {
                emitIfChanged(initialResult.getOrNull(), gen)
            } else {
                logWarn("Initial foreground package sync failed", initialResult.exceptionOrNull())
            }

            while (isGenerationActive(gen)) {
                if (canAttemptEventStream(clockMs())) {
                    runEventStreamPhase(gen)
                }
                if (!isGenerationActive(gen)) return
                runAdaptivePollingPhase(gen)
            }
        } finally {
            cancelFocusVerifyJob()
            synchronized(lifecycleLock) {
                if (generation.get() == gen) {
                    activeMode = Mode.IDLE
                }
            }
        }
    }

    private suspend fun runEventStreamPhase(gen: Long) {
        val stream = synchronized(lifecycleLock) {
            if (destroyed || generation.get() != gen) return
            eventStream ?: eventStreamFactory().also { eventStream = it }
        }
        val started = runCatching { stream.startStreaming() }.getOrDefault(false)
        if (!isGenerationActive(gen)) {
            if (started) {
                runCatching { stream.stopStreaming() }
            }
            return
        }
        if (!started) {
            logWarn("Event stream failed to start; falling back to adaptive polling")
            recordStreamFailure(stream)
            return
        }
        synchronized(lifecycleLock) {
            if (destroyed || generation.get() != gen) {
                runCatching { stream.stopStreaming() }
                return
            }
            activeMode = Mode.EVENT_STREAM
        }
        logInfo("Foreground monitor active in EVENT_STREAM mode")

        var receivedAnyLine = false
        while (isGenerationActive(gen)) {
            val line = runCatching { stream.readLine() }.getOrNull()
            if (!isGenerationActive(gen)) return
            if (line == null) {
                logWarn("Event stream ended unexpectedly; falling back to adaptive polling")
                recordStreamFailure(stream)
                return
            }
            if (!receivedAnyLine) {
                receivedAnyLine = true
                lastStreamFailureMs = null
            }
            handleEventLogLine(line, gen)
        }
    }

    private suspend fun runAdaptivePollingPhase(gen: Long) {
        synchronized(lifecycleLock) {
            if (destroyed || generation.get() != gen) return
            activeMode = Mode.ADAPTIVE_POLLING
        }
        logInfo("Foreground monitor active in ADAPTIVE_POLLING mode")

        val policy = AdaptiveForegroundPollPolicy()
        policy.resetToFast(clockMs())
        var lastObserved = lastEmittedPackage

        while (isGenerationActive(gen)) {
            val nowMs = clockMs()
            if (canAttemptEventStream(nowMs)) {
                return
            }
            val delayMs = policy.nextDelayMs(lastObserved, nowMs)
            delay(delayMs)
            if (!isGenerationActive(gen)) return

            val resolved = runCatching { resolveCurrentPackage() }
            if (!isGenerationActive(gen)) return
            if (resolved.isFailure) {
                logWarn("Adaptive foreground poll failed", resolved.exceptionOrNull())
                continue
            }
            val observed = resolved.getOrNull()
            if (observed == null || observed !in ignoredPackages) {
                lastObserved = observed
                emitIfChanged(observed, gen)
            }
        }
    }

    private suspend fun handleEventLogLine(line: String, gen: Long) {
        when (val event = ForegroundAppResolver.parseEventsLogLine(line)) {
            is ForegroundActivityEvent.Resumed -> {
                if (event.userId != currentUserId) return
                cancelFocusVerifyJob()
                emitIfChanged(event.packageName, gen)
            }
            ForegroundActivityEvent.FocusedTaskChanged -> {
                scheduleFocusVerify(gen)
            }
            null -> Unit
        }
    }

    private fun scheduleFocusVerify(gen: Long) {
        val token = focusVerifyToken.incrementAndGet()
        synchronized(lifecycleLock) {
            if (destroyed || generation.get() != gen) return
            focusVerifyJob?.cancel()
            focusVerifyJob = scope.launch(ioDispatcher) {
                delay(focusedTaskVerifyDelayMs)
                if (!isGenerationActive(gen) || focusVerifyToken.get() != token) return@launch
                val resolved = runCatching { resolveCurrentPackage() }
                if (!isGenerationActive(gen) || focusVerifyToken.get() != token) return@launch
                if (resolved.isFailure) {
                    logWarn("Focused-task verification failed", resolved.exceptionOrNull())
                    return@launch
                }
                emitIfChanged(resolved.getOrNull(), gen, requiredFocusToken = token)
            }
        }
    }

    private fun cancelFocusVerifyJob() {
        focusVerifyToken.incrementAndGet()
        synchronized(lifecycleLock) {
            focusVerifyJob?.cancel()
            focusVerifyJob = null
        }
    }

    private suspend fun emitIfChanged(
        packageName: String?,
        gen: Long,
        requiredFocusToken: Long? = null,
    ) {
        if (packageName != null && packageName in ignoredPackages) return
        emitMutex.withLock {
            if (!isGenerationActive(gen)) return@withLock
            if (requiredFocusToken != null && focusVerifyToken.get() != requiredFocusToken) {
                return@withLock
            }
            if (packageName == lastEmittedPackage) return@withLock
            lastEmittedPackage = packageName
            try {
                onForegroundChanged(packageName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                logWarn("Foreground change callback failed for $packageName", error)
            }
        }
    }

    private fun recordStreamFailure(failedStream: ForegroundEventStream) {
        lastStreamFailureMs = clockMs()
        val shouldClose = synchronized(lifecycleLock) {
            if (eventStream === failedStream) {
                eventStream = null
                true
            } else {
                false
            }
        }
        if (shouldClose) {
            runCatching { failedStream.close() }
        }
    }

    private fun canAttemptEventStream(nowMs: Long): Boolean {
        val failedAt = lastStreamFailureMs ?: return true
        return (nowMs - failedAt) >= eventStreamRetryCooldownMs
    }

    private suspend fun isGenerationActive(gen: Long): Boolean =
        !destroyed && generation.get() == gen && currentCoroutineContext().isActive

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun logWarn(message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }
}
