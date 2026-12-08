package io.github.zhucebuliaomax.retrocontrol.hardware

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import io.github.zhucebuliaomax.retrocontrol.data.AmbilightPreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfile
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin

internal fun isBrightnessOnlyUpdate(
    previous: JoystickProfile?,
    next: JoystickProfile?,
    force: Boolean,
): Boolean {
    if (force || previous == null || next == null) return false
    return previous.mode == next.mode &&
        previous.mode != JoystickRgbMode.OFF &&
        previous.red == next.red &&
        previous.green == next.green &&
        previous.blue == next.blue &&
        previous.brightness != next.brightness
}

internal fun hsvToPackedRgb(
    hue: Float,
    saturation: Float = 1f,
    value: Float = 1f,
): Int {
    val normalizedHue = (hue % 360f + 360f) % 360f
    val chroma = value * saturation
    val x = chroma * (1f - abs((normalizedHue / 60f) % 2f - 1f))
    val offset = value - chroma
    val r: Float
    val g: Float
    val b: Float
    when {
        normalizedHue < 60f -> {
            r = chroma
            g = x
            b = 0f
        }
        normalizedHue < 120f -> {
            r = x
            g = chroma
            b = 0f
        }
        normalizedHue < 180f -> {
            r = 0f
            g = chroma
            b = x
        }
        normalizedHue < 240f -> {
            r = 0f
            g = x
            b = chroma
        }
        normalizedHue < 300f -> {
            r = x
            g = 0f
            b = chroma
        }
        else -> {
            r = chroma
            g = 0f
            b = x
        }
    }
    val red = ((r + offset) * 255f).toInt().coerceIn(0, 255)
    val green = ((g + offset) * 255f).toInt().coerceIn(0, 255)
    val blue = ((b + offset) * 255f).toInt().coerceIn(0, 255)
    return (red shl 16) or (green shl 8) or blue
}

private fun packRgb(red: Int, green: Int, blue: Int): Int =
    (red.coerceIn(0, 255) shl 16) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)

private fun unpackRed(rgb: Int): Int = (rgb ushr 16) and 0xFF

private fun unpackGreen(rgb: Int): Int = (rgb ushr 8) and 0xFF

private fun unpackBlue(rgb: Int): Int = rgb and 0xFF

/** Owns the currently resolved joystick effect inside RetroControl's service scope. */
class JoystickEffectEngine(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private data class BrightnessWriteTarget(
        val brightness: Int,
        val sessionToken: Long,
        val hasStaticColor: Boolean = false,
        val staticColorRgb: Int = 0,
    )

    private var effectJob: Job? = null
    private val pendingBrightnessLock = Any()
    private var pendingBrightnessTarget: BrightnessWriteTarget? = null
    private var brightnessWriteJob: Job? = null
    @Volatile
    private var activeProfile: JoystickProfile? = null
    private var activeSignature: JoystickProfile? = null
    private var suspended = false
    private val ambilightLock = Any()
    private var ambilightSessionId = 0L
    @Volatile
    private var projectionIntent: Intent? = null
    @Volatile
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var ambilightThread: HandlerThread? = null
    @Volatile
    private var ambilightLeftStickLayout = AmbilightPreferences.LeftStickLayout.UPPER

    fun apply(profile: JoystickProfile?, force: Boolean = false) {
        val previousProfile = activeSignature
        activeProfile = profile
        if (
            projection != null &&
            previousProfile?.mode == JoystickRgbMode.AMBILIGHT &&
            profile?.mode == JoystickRgbMode.AMBILIGHT
        ) {
            activeSignature = profile
            if (profile.brightness != previousProfile.brightness) {
                scheduleBrightnessWrite(profile.brightness)
            }
            return
        }
        if (!force && profile == activeSignature) return
        if (!suspended && isBrightnessOnlyUpdate(previousProfile, profile, force)) {
            val targetProfile = profile!!
            if (targetProfile.mode != JoystickRgbMode.AMBILIGHT) {
                activeSignature = targetProfile
                when (targetProfile.mode) {
                    JoystickRgbMode.STATIC -> scheduleBrightnessWrite(
                        brightness = targetProfile.brightness,
                        hasStaticColor = true,
                        staticColorRgb = packRgb(
                            targetProfile.red,
                            targetProfile.green,
                            targetProfile.blue,
                        ),
                    )
                    JoystickRgbMode.BATTERY,
                    JoystickRgbMode.THERMAL -> scheduleBrightnessWrite(targetProfile.brightness)
                    else -> {
                        if (effectJob?.isActive != true) {
                            stopEffect()
                            start(targetProfile)
                        }
                    }
                }
                return
            }
        }
        activeSignature = profile
        stopEffect()
        if (force) JoystickRgbController.invalidate()
        if (suspended || profile == null || profile.mode == JoystickRgbMode.OFF) {
            captureRequired = suspended && profile?.mode == JoystickRgbMode.AMBILIGHT
            scope.launch { JoystickRgbController.turnOff() }
            return
        }
        start(profile)
    }

    fun setMediaProjectionIntent(intent: Intent) {
        captureRequired = false
        synchronized(ambilightLock) {
            projectionIntent = intent
        }
        apply(activeProfile, force = true)
    }

    fun setAmbilightLeftStickLayout(layout: AmbilightPreferences.LeftStickLayout) {
        ambilightLeftStickLayout = layout
    }

    val hasMediaProjectionIntent: Boolean
        get() = projectionIntent != null

    fun onBatteryLevelChanged(percent: Int) {
        val profile = activeProfile
        if (!suspended && profile?.mode == JoystickRgbMode.BATTERY) {
            scope.launch {
                val current = activeProfile
                if (!suspended && current?.mode == JoystickRgbMode.BATTERY) {
                    applyBatteryColor(current, percent)
                }
            }
        }
    }

    val requiresThermalSampling: Boolean
        get() = !suspended && activeProfile?.mode == JoystickRgbMode.THERMAL

    fun onThermalSnapshot(snapshot: ThermalSnapshot) {
        val profile = activeProfile
        if (!suspended && profile?.mode == JoystickRgbMode.THERMAL && snapshot.controlTempC > 0.0) {
            scope.launch {
                val current = activeProfile
                if (!suspended && current?.mode == JoystickRgbMode.THERMAL) {
                    val rgb = thermalColor(snapshot.controlTempC.toInt())
                    JoystickRgbController.setAll(
                        unpackRed(rgb),
                        unpackGreen(rgb),
                        unpackBlue(rgb),
                        current.brightness,
                    )
                }
            }
        }
    }

    fun suspendForScreenOff() {
        if (suspended) return
        suspended = true
        stopEffect()
        scope.launch { JoystickRgbController.turnOff() }
    }

    fun resumeAfterScreenOn() {
        if (!suspended) return
        suspended = false
        apply(activeProfile, force = true)
    }

    fun destroy() {
        stopEffect()
        captureRequired = false
        val session = JoystickRgbController.currentSession()
        CoroutineScope(Dispatchers.IO).launch {
            if (JoystickRgbController.currentSession() == session) {
                JoystickRgbController.turnOff()
                JoystickRgbController.closeWriter()
            }
        }
    }

    private fun stopEffect() {
        JoystickRgbController.newSession()
        synchronized(pendingBrightnessLock) {
            pendingBrightnessTarget = null
            brightnessWriteJob?.cancel()
            brightnessWriteJob = null
        }
        effectJob?.cancel()
        effectJob = null
        releaseAmbilightResources()
    }

    private fun releaseAmbilightResources(
        expectedSessionId: Long? = null,
        forceClearIntent: Boolean = false,
    ): Boolean {
        val currentReader: ImageReader?
        val currentDisplay: android.hardware.display.VirtualDisplay?
        val currentProjection: MediaProjection?
        val currentCallback: MediaProjection.Callback?
        val currentThread: HandlerThread?

        synchronized(ambilightLock) {
            if (expectedSessionId != null && expectedSessionId != ambilightSessionId) {
                return false
            }
            ambilightSessionId++
            currentReader = imageReader
            currentDisplay = virtualDisplay
            currentProjection = projection
            currentCallback = projectionCallback
            currentThread = ambilightThread
            imageReader = null
            virtualDisplay = null
            projection = null
            projectionCallback = null
            ambilightThread = null
            mediaProjectionActive = false
            if (forceClearIntent || currentProjection != null || currentDisplay != null) {
                projectionIntent = null
            }
        }

        runCatching { currentReader?.setOnImageAvailableListener(null, null) }
        runCatching { currentDisplay?.release() }
        runCatching { currentReader?.close() }
        if (currentProjection != null && currentCallback != null) {
            runCatching { currentProjection.unregisterCallback(currentCallback) }
        }
        runCatching { currentProjection?.stop() }
        runCatching { currentThread?.quitSafely() }
        return true
    }

    private fun handleMediaProjectionRevoked(sessionId: Long, job: Job?) {
        if (!releaseAmbilightResources(expectedSessionId = sessionId, forceClearIntent = true)) {
            return
        }
        Log.i(TAG, "MediaProjection stopped by system; disabling Ambilight")
        job?.cancel()
        if (effectJob === job) {
            effectJob = null
        }
        val session = JoystickRgbController.newSession()
        val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        if (AmbilightPreferences.isEnabled(prefs)) {
            AmbilightPreferences.setEnabled(prefs, false)
        }
        scope.launch {
            if (JoystickRgbController.currentSession() == session) {
                JoystickRgbController.turnOff()
            }
        }
    }

    private fun currentBrightness(fallback: JoystickProfile): Int =
        activeProfile?.brightness ?: fallback.brightness

    private fun scheduleBrightnessWrite(
        brightness: Int,
        hasStaticColor: Boolean = false,
        staticColorRgb: Int = 0,
    ) {
        val target = BrightnessWriteTarget(
            brightness = brightness,
            sessionToken = JoystickRgbController.currentSession(),
            hasStaticColor = hasStaticColor,
            staticColorRgb = staticColorRgb,
        )
        synchronized(pendingBrightnessLock) {
            pendingBrightnessTarget = target
            if (brightnessWriteJob?.isActive == true) return
            brightnessWriteJob = scope.launch {
                while (isActive) {
                    val next = synchronized(pendingBrightnessLock) {
                        val current = pendingBrightnessTarget
                        pendingBrightnessTarget = null
                        current
                    } ?: break
                    if (suspended || next.sessionToken != JoystickRgbController.currentSession()) {
                        break
                    }
                    if (next.hasStaticColor) {
                        JoystickRgbController.setAll(
                            unpackRed(next.staticColorRgb),
                            unpackGreen(next.staticColorRgb),
                            unpackBlue(next.staticColorRgb),
                            next.brightness,
                            sessionToken = next.sessionToken,
                        )
                    } else {
                        JoystickRgbController.setBrightness(
                            next.brightness,
                            sessionToken = next.sessionToken,
                        )
                    }
                }
            }
        }
    }

    private fun start(profile: JoystickProfile) {
        captureRequired = false
        when (profile.mode) {
            JoystickRgbMode.OFF -> scope.launch { JoystickRgbController.turnOff() }
            JoystickRgbMode.STATIC -> {
                val ledSession = JoystickRgbController.currentSession()
                effectJob = scope.launch {
                    JoystickRgbController.setAll(
                        profile.red,
                        profile.green,
                        profile.blue,
                        profile.brightness,
                        sessionToken = ledSession,
                    )
                }
            }
            JoystickRgbMode.RAINBOW -> rotatingRainbow(profile)
            JoystickRgbMode.BREATHE -> breathe(profile)
            JoystickRgbMode.AMBILIGHT -> ambilight(profile)
            JoystickRgbMode.BATTERY -> battery(profile)
            JoystickRgbMode.THERMAL -> thermal(profile)
            JoystickRgbMode.WAVE -> wave(profile)
            JoystickRgbMode.COLOR_CYCLE -> colorCycle(profile)
            JoystickRgbMode.METEOR -> meteor(profile)
            JoystickRgbMode.FIRE -> fire(profile)
            JoystickRgbMode.AURORA -> aurora(profile)
            JoystickRgbMode.OCEAN -> ocean(profile)
            JoystickRgbMode.STARLIGHT -> starlight(profile)
        }
    }

    private fun rotatingRainbow(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var hue = 0f
            var nextFrameAt = SystemClock.elapsedRealtime()
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val brightness = currentBrightness(profile)
                frame.clear()
                for (index in 0 until JoystickFrameBuffer.LED_COUNT) {
                    val rgb = hsvToPackedRgb((hue + RAINBOW_PHASES[index]) % 360f)
                    frame.set(index, unpackRed(rgb), unpackGreen(rgb), unpackBlue(rgb), brightness)
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                hue = (hue - RAINBOW_DEGREES_PER_FRAME + 360f) % 360f
                nextFrameAt += RAINBOW_FRAME_INTERVAL_MS
                val remainingMs = nextFrameAt - SystemClock.elapsedRealtime()
                if (remainingMs > 0L) {
                    delay(remainingMs)
                } else {
                    nextFrameAt = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    private fun breathe(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var progress = 0.1f
            var increment = 0.05f
            while (isActive) {
                JoystickRgbController.setAll(
                    profile.red,
                    profile.green,
                    profile.blue,
                    (currentBrightness(profile) * progress).toInt(),
                    sessionToken = ledSession,
                )
                progress += increment
                if (progress >= 1f) {
                    progress = 1f
                    increment = -0.05f
                } else if (progress <= 0.1f) {
                    progress = 0.1f
                    increment = 0.05f
                    delay(400L)
                }
                delay(120L)
            }
        }
    }

    private fun battery(profile: JoystickProfile) {
        effectJob = scope.launch {
            val manager = context.getSystemService(android.os.BatteryManager::class.java)
            applyBatteryColor(
                activeProfile ?: profile,
                manager.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY),
            )
        }
    }

    private fun applyBatteryColor(profile: JoystickProfile, percent: Int) {
        val rgb = batteryColor(percent)
        JoystickRgbController.setAll(
            unpackRed(rgb),
            unpackGreen(rgb),
            unpackBlue(rgb),
            profile.brightness,
        )
    }

    private fun thermal(@Suppress("UNUSED_PARAMETER") profile: JoystickProfile) = Unit

    private fun wave(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var hue = 0f
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val brightness = currentBrightness(profile)
                frame.clear()
                for (index in sequentialIndices.indices) {
                    val rgb = hsvToPackedRgb((hue + index * 45f) % 360f)
                    frame.set(
                        sequentialIndices[index],
                        unpackRed(rgb),
                        unpackGreen(rgb),
                        unpackBlue(rgb),
                        brightness,
                    )
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                hue = (hue + 3f) % 360f
                delay(100L)
            }
        }
    }

    private fun colorCycle(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var hue = 0f
            while (isActive) {
                val rgb = hsvToPackedRgb(hue)
                JoystickRgbController.setAll(
                    unpackRed(rgb),
                    unpackGreen(rgb),
                    unpackBlue(rgb),
                    currentBrightness(profile),
                    sessionToken = ledSession,
                )
                hue = (hue + 1f) % 360f
                delay(120L)
            }
        }
    }

    private fun meteor(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var head = 0
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val baseBrightness = currentBrightness(profile)
                frame.clear()
                for (index in sequentialIndices.indices) {
                    val distance = (head - index + sequentialIndices.size) % sequentialIndices.size
                    val brightness = when (distance) {
                        0 -> baseBrightness
                        1 -> (baseBrightness * 0.6f).toInt()
                        2 -> (baseBrightness * 0.3f).toInt()
                        3 -> (baseBrightness * 0.1f).toInt()
                        else -> 0
                    }
                    frame.set(
                        sequentialIndices[index],
                        profile.red,
                        profile.green,
                        profile.blue,
                        brightness,
                    )
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                head = (head + 1) % sequentialIndices.size
                delay(120L)
            }
        }
    }

    private fun fire(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            val random = Random()
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val baseBrightness = currentBrightness(profile)
                frame.clear()
                for (index in 0 until JoystickFrameBuffer.LED_COUNT) {
                    frame.set(
                        index,
                        200 + random.nextInt(56),
                        random.nextInt(120),
                        random.nextInt(20),
                        (baseBrightness * (0.4f + random.nextFloat() * 0.6f)).toInt(),
                    )
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                delay(100L + random.nextInt(60))
            }
        }
    }

    private fun aurora(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var time = 0f
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val baseBrightness = currentBrightness(profile)
                frame.clear()
                for (index in 0 until JoystickFrameBuffer.LED_COUNT) {
                    val phase = time + index * 0.8f
                    val hue = 120f + 120f * sin(phase.toDouble()).toFloat()
                    val rgb = hsvToPackedRgb(hue.coerceIn(0f, 359f), 0.8f)
                    val brightness = (
                        baseBrightness *
                            (0.5f + 0.5f * sin((phase * 0.7f).toDouble()).toFloat())
                        ).toInt()
                    frame.set(index, unpackRed(rgb), unpackGreen(rgb), unpackBlue(rgb), brightness)
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                time += 0.05f
                delay(100L)
            }
        }
    }

    private fun ocean(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            var time = 0f
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val baseBrightness = currentBrightness(profile)
                frame.clear()
                for (index in 0 until JoystickFrameBuffer.LED_COUNT) {
                    val wave = sin((time + index * 0.9f).toDouble()).toFloat()
                    frame.set(
                        index,
                        0,
                        (80 + 80 * wave).toInt(),
                        (180 + 75 * wave).toInt(),
                        (baseBrightness * (0.3f + 0.7f * ((wave + 1f) / 2f))).toInt(),
                    )
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                time += 0.08f
                delay(100L)
            }
        }
    }

    private fun starlight(profile: JoystickProfile) {
        val ledSession = JoystickRgbController.currentSession()
        effectJob = scope.launch {
            val random = Random()
            val frame = JoystickFrameBuffer()
            while (isActive) {
                val baseBrightness = currentBrightness(profile)
                frame.clear()
                for (index in sequentialIndices.indices) {
                    val ledIndex = sequentialIndices[index]
                    val twinkle = random.nextFloat()
                    if (twinkle > 0.6f) {
                        val rgb = hsvToPackedRgb(random.nextFloat() * 360f, 0.2f)
                        frame.set(
                            ledIndex,
                            unpackRed(rgb),
                            unpackGreen(rgb),
                            unpackBlue(rgb),
                            baseBrightness,
                        )
                    } else {
                        frame.set(
                            ledIndex,
                            200,
                            200,
                            255,
                            (baseBrightness * twinkle * 0.3f).toInt(),
                        )
                    }
                }
                JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                delay(100L + random.nextInt(100))
            }
        }
    }

    private fun ambilight(profile: JoystickProfile) {
        val token = projectionIntent
        if (token == null) {
            captureRequired = true
            scope.launch { JoystickRgbController.turnOff() }
            return
        }
        val ledSession = JoystickRgbController.currentSession()
        val sessionId = synchronized(ambilightLock) { ++ambilightSessionId }
        effectJob = scope.launch {
            val currentJob = coroutineContext[Job]
            try {
                val manager = context.getSystemService(MediaProjectionManager::class.java)
                val localProjection = manager.getMediaProjection(Activity.RESULT_OK, token)
                    ?: throw IllegalStateException("MediaProjection unavailable")
                val projectionAttached = synchronized(ambilightLock) {
                    if (sessionId != ambilightSessionId) {
                        false
                    } else {
                        projection = localProjection
                        mediaProjectionActive = true
                        true
                    }
                }
                if (!projectionAttached) {
                    runCatching { localProjection.stop() }
                    return@launch
                }
                val width = 16
                val height = 9
                val thread = HandlerThread("RetroControl Ambilight").also { it.start() }
                val threadAttached = synchronized(ambilightLock) {
                    if (sessionId != ambilightSessionId) {
                        false
                    } else {
                        ambilightThread = thread
                        true
                    }
                }
                if (!threadAttached) {
                    runCatching { thread.quitSafely() }
                    return@launch
                }
                val handler = Handler(thread.looper)
                val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                val readerAttached = synchronized(ambilightLock) {
                    if (sessionId != ambilightSessionId) {
                        false
                    } else {
                        imageReader = reader
                        true
                    }
                }
                if (!readerAttached) {
                    runCatching { reader.close() }
                    return@launch
                }
                val callback = object : MediaProjection.Callback() {
                    override fun onStop() {
                        handleMediaProjectionRevoked(sessionId, currentJob)
                    }
                }
                val callbackAttached = synchronized(ambilightLock) {
                    if (sessionId != ambilightSessionId) {
                        false
                    } else {
                        projectionCallback = callback
                        true
                    }
                }
                if (!callbackAttached) return@launch
                localProjection.registerCallback(callback, handler)
                val display = localProjection.createVirtualDisplay(
                    "RetroControl Ambilight",
                    width,
                    height,
                    160,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    null,
                )
                val displayAttached = synchronized(ambilightLock) {
                    if (sessionId != ambilightSessionId) {
                        false
                    } else {
                        virtualDisplay = display
                        true
                    }
                }
                if (!displayAttached) {
                    runCatching { display?.release() }
                    return@launch
                }
                val smoothedRgb = FloatArray(JoystickFrameBuffer.LED_COUNT * 3)
                val previousRgb = IntArray(JoystickFrameBuffer.LED_COUNT * 3)
                val hasPrevious = BooleanArray(JoystickFrameBuffer.LED_COUNT)
                val hsvScratch = FloatArray(3)
                val frame = JoystickFrameBuffer()
                var lastFrameAt = 0L
                reader.setOnImageAvailableListener({ availableReader ->
                    val image = runCatching { availableReader.acquireLatestImage() }.getOrNull()
                        ?: return@setOnImageAvailableListener
                    val hasUpdates = try {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastFrameAt < AMBILIGHT_FRAME_INTERVAL_MS) {
                            return@setOnImageAvailableListener
                        }
                        lastFrameAt = now
                        val plane = image.planes[0]
                        val buffer = plane.buffer
                        val rowStride = plane.rowStride
                        val pixelStride = plane.pixelStride
                        val zones = ambilightZones(ambilightLeftStickLayout)
                        val brightness = activeProfile?.brightness ?: profile.brightness
                        frame.clear()
                        for (index in zones.indices) {
                            val zone = zones[index]
                            val sampledRgb = averageZoneColor(buffer, rowStride, pixelStride, zone)
                            val targetRgb = enhanceLowSaturation(sampledRgb, hsvScratch)
                            val targetR = unpackRed(targetRgb)
                            val targetG = unpackGreen(targetRgb)
                            val targetB = unpackBlue(targetRgb)
                            val base = index * 3
                            val smoothR: Float
                            val smoothG: Float
                            val smoothB: Float
                            if (!hasPrevious[index]) {
                                smoothR = targetR.toFloat()
                                smoothG = targetG.toFloat()
                                smoothB = targetB.toFloat()
                            } else {
                                smoothR = smoothedRgb[base] +
                                    (targetR - smoothedRgb[base]) * AMBILIGHT_SMOOTHING_ALPHA
                                smoothG = smoothedRgb[base + 1] +
                                    (targetG - smoothedRgb[base + 1]) * AMBILIGHT_SMOOTHING_ALPHA
                                smoothB = smoothedRgb[base + 2] +
                                    (targetB - smoothedRgb[base + 2]) * AMBILIGHT_SMOOTHING_ALPHA
                            }
                            smoothedRgb[base] = smoothR
                            smoothedRgb[base + 1] = smoothG
                            smoothedRgb[base + 2] = smoothB
                            val smoothedTargetR = smoothR.toInt()
                            val smoothedTargetG = smoothG.toInt()
                            val smoothedTargetB = smoothB.toInt()
                            val outR: Int
                            val outG: Int
                            val outB: Int
                            val changed: Boolean
                            if (!hasPrevious[index]) {
                                outR = smoothedTargetR
                                outG = smoothedTargetG
                                outB = smoothedTargetB
                                changed = true
                            } else {
                                val prevR = previousRgb[base]
                                val prevG = previousRgb[base + 1]
                                val prevB = previousRgb[base + 2]
                                outR = smoothedTargetR.coerceIn(
                                    prevR - AMBILIGHT_MAX_CHANNEL_STEP,
                                    prevR + AMBILIGHT_MAX_CHANNEL_STEP,
                                )
                                outG = smoothedTargetG.coerceIn(
                                    prevG - AMBILIGHT_MAX_CHANNEL_STEP,
                                    prevG + AMBILIGHT_MAX_CHANNEL_STEP,
                                )
                                outB = smoothedTargetB.coerceIn(
                                    prevB - AMBILIGHT_MAX_CHANNEL_STEP,
                                    prevB + AMBILIGHT_MAX_CHANNEL_STEP,
                                )
                                changed = outR != prevR || outG != prevG || outB != prevB
                            }
                            if (changed) {
                                frame.set(zone.ledIndex, outR, outG, outB, brightness)
                                previousRgb[base] = outR
                                previousRgb[base + 1] = outG
                                previousRgb[base + 2] = outB
                                hasPrevious[index] = true
                            }
                        }
                        !frame.isEmpty()
                    } catch (error: Exception) {
                        Log.w(TAG, "Failed to sample Ambilight frame", error)
                        return@setOnImageAvailableListener
                    } finally {
                        image.close()
                    }
                    if (hasUpdates) {
                        JoystickRgbController.applyFrame(frame, sessionToken = ledSession)
                    }
                }, handler)
                while (isActive) delay(1_000L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Ambilight effect failed", error)
                if (releaseAmbilightResources(expectedSessionId = sessionId, forceClearIntent = true)) {
                    captureRequired = true
                }
            } finally {
                releaseAmbilightResources(expectedSessionId = sessionId)
            }
        }
    }

    private fun ambilightZones(
        layout: AmbilightPreferences.LeftStickLayout,
    ): Array<AmbilightZone> = when (layout) {
        AmbilightPreferences.LeftStickLayout.UPPER -> AMBILIGHT_UPPER_STICK_ZONES
        AmbilightPreferences.LeftStickLayout.LOWER -> AMBILIGHT_LOWER_STICK_ZONES
    }

    private fun averageZoneColor(
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        zone: AmbilightZone,
    ): Int {
        var red = 0
        var green = 0
        var blue = 0
        for (row in 0 until AMBILIGHT_ZONE_SIZE) {
            val rowOffset = (zone.y + row) * rowStride
            for (column in 0 until AMBILIGHT_ZONE_SIZE) {
                val offset = rowOffset + (zone.x + column) * pixelStride
                red += buffer.get(offset).toInt() and 0xff
                green += buffer.get(offset + 1).toInt() and 0xff
                blue += buffer.get(offset + 2).toInt() and 0xff
            }
        }
        val sampleCount = AMBILIGHT_ZONE_SIZE * AMBILIGHT_ZONE_SIZE
        return packRgb(red / sampleCount, green / sampleCount, blue / sampleCount)
    }

    private fun enhanceLowSaturation(
        packedRgb: Int,
        hsvScratch: FloatArray,
    ): Int {
        android.graphics.Color.RGBToHSV(
            unpackRed(packedRgb),
            unpackGreen(packedRgb),
            unpackBlue(packedRgb),
            hsvScratch,
        )
        val saturation = hsvScratch[1]
        if (saturation <= AMBILIGHT_MIN_RELIABLE_SATURATION) return packedRgb
        val mappedSaturation = if (saturation < AMBILIGHT_SATURATION_THRESHOLD) {
            AMBILIGHT_MAPPED_MIN_SATURATION +
                saturation / AMBILIGHT_SATURATION_THRESHOLD *
                (AMBILIGHT_SATURATION_THRESHOLD - AMBILIGHT_MAPPED_MIN_SATURATION)
        } else {
            saturation
        }
        val confidence = (
            (saturation - AMBILIGHT_MIN_RELIABLE_SATURATION) /
                (AMBILIGHT_FULL_HUE_CONFIDENCE - AMBILIGHT_MIN_RELIABLE_SATURATION)
            ).coerceIn(0f, 1f)
        return hsvToPackedRgb(
            hue = hsvScratch[0],
            saturation = saturation + (mappedSaturation - saturation) * confidence,
            value = hsvScratch[2],
        )
    }

    private fun batteryColor(percent: Int): Int = when {
        percent >= 100 -> packRgb(0, 255, 0)
        percent >= 50 -> lerpRgb(
            packRgb(255, 190, 0),
            packRgb(0, 255, 0),
            (percent - 50) / 50f,
        )
        percent >= 0 -> lerpRgb(
            packRgb(255, 0, 0),
            packRgb(255, 190, 0),
            percent / 50f,
        )
        else -> packRgb(255, 0, 0)
    }

    private fun thermalColor(temp: Int): Int = when {
        temp <= 35 -> packRgb(0, 80, 255)
        temp <= 55 -> lerpRgb(
            packRgb(0, 80, 255),
            packRgb(255, 140, 0),
            (temp - 35) / 20f,
        )
        temp <= 75 -> lerpRgb(
            packRgb(255, 140, 0),
            packRgb(160, 0, 0),
            (temp - 55) / 20f,
        )
        else -> packRgb(160, 0, 0)
    }

    private fun lerpRgb(
        first: Int,
        second: Int,
        fraction: Float,
    ): Int {
        val amount = fraction.coerceIn(0f, 1f)
        val r1 = unpackRed(first)
        val g1 = unpackGreen(first)
        val b1 = unpackBlue(first)
        val r = (r1 + (unpackRed(second) - r1) * amount).toInt()
        val g = (g1 + (unpackGreen(second) - g1) * amount).toInt()
        val b = (b1 + (unpackBlue(second) - b1) * amount).toInt()
        return packRgb(r, g, b)
    }

    companion object {
        private const val TAG = "JoystickEffectEngine"
        private const val RAINBOW_FRAME_INTERVAL_MS = 83L
        private const val AMBILIGHT_FRAME_INTERVAL_MS = 83L
        private const val RAINBOW_DEGREES_PER_FRAME = 4f
        private const val AMBILIGHT_ZONE_SIZE = 2
        private const val AMBILIGHT_MAX_CHANNEL_STEP = 17
        private const val AMBILIGHT_SMOOTHING_ALPHA = 0.2f
        private const val AMBILIGHT_MIN_RELIABLE_SATURATION = 0.02f
        private const val AMBILIGHT_FULL_HUE_CONFIDENCE = 0.08f
        private const val AMBILIGHT_MAPPED_MIN_SATURATION = 0.25f
        private const val AMBILIGHT_SATURATION_THRESHOLD = 0.75f
        private val RAINBOW_PHASES = floatArrayOf(0f, 270f, 180f, 90f, 180f, 90f, 0f, 270f)

        @Volatile
        var mediaProjectionActive = false
            private set

        @Volatile
        var captureRequired = false
            private set

        private data class AmbilightZone(val ledIndex: Int, val x: Int, val y: Int)

        private val AMBILIGHT_UPPER_STICK_ZONES = arrayOf(
            AmbilightZone(0, 1, 1),
            AmbilightZone(3, 4, 1),
            AmbilightZone(1, 1, 4),
            AmbilightZone(2, 4, 4),
            AmbilightZone(6, 10, 3),
            AmbilightZone(5, 13, 3),
            AmbilightZone(7, 10, 6),
            AmbilightZone(4, 13, 6),
        )
        private val AMBILIGHT_LOWER_STICK_ZONES = arrayOf(
            AmbilightZone(0, 1, 3),
            AmbilightZone(3, 4, 3),
            AmbilightZone(1, 1, 6),
            AmbilightZone(2, 4, 6),
            AmbilightZone(6, 10, 3),
            AmbilightZone(5, 13, 3),
            AmbilightZone(7, 10, 6),
            AmbilightZone(4, 13, 6),
        )
        private val sequentialIndices = intArrayOf(0, 3, 6, 5, 4, 7, 2, 1)
    }
}
