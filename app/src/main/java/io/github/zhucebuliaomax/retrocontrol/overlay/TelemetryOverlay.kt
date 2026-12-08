package io.github.zhucebuliaomax.retrocontrol.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.core.content.edit
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.data.CpuFrequencyPolicy
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.hardware.TelemetryRepository
import io.github.zhucebuliaomax.retrocontrol.hardware.TemperatureSummary
import io.github.zhucebuliaomax.retrocontrol.util.formatTemperature
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

class TelemetryOverlay(
    private val context: Context,
    private val onAdjustFan: (Int) -> Unit,
    private val onAdjustFrequency: (Int, Int) -> Unit,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val showGeneration = AtomicLong(0L)

    @Volatile
    var isVisible: Boolean = false
        private set

    private var host: OverlayViewHost? = null
    private var params: WindowManager.LayoutParams? = null
    private var posX = 100
    private var posY = 100

    fun show() {
        val generation = synchronized(showGeneration) {
            if (isVisible) return
            isVisible = true
            showGeneration.incrementAndGet()
        }
        val initialX = prefs.getInt(Prefs.OVERLAY_X, Prefs.DEFAULT_OVERLAY_X)
        val initialY = prefs.getInt(Prefs.OVERLAY_Y, Prefs.DEFAULT_OVERLAY_Y)

        mainHandler.post {
            if (showGeneration.get() != generation || !isVisible || host != null) return@post
            posX = initialX
            posY = initialY
            val newHost = OverlayViewHost(context)
            val layout = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = posX
                y = posY
            }
            newHost.setContent {
                OverlayContent(
                    onDrag = ::moveBy,
                    onDragFinished = ::persistPosition,
                    onAdjustFan = onAdjustFan,
                    onAdjustFrequency = onAdjustFrequency,
                    onClose = {
                        prefs.edit { putBoolean(Prefs.OVERLAY_ENABLED, false) }
                    },
                )
            }
            runCatching {
                windowManager.addView(newHost.composeView, layout)
                newHost.onResumed()
                host = newHost
                params = layout
            }.onFailure {
                runCatching { windowManager.removeViewImmediate(newHost.composeView) }
                newHost.onDestroyed()
                synchronized(showGeneration) {
                    if (showGeneration.get() == generation) {
                        isVisible = false
                    }
                }
            }
        }
    }

    fun hide() {
        synchronized(showGeneration) {
            showGeneration.incrementAndGet()
            isVisible = false
        }
        mainHandler.post {
            val current = host
            host = null
            params = null
            current?.let {
                runCatching { windowManager.removeView(it.composeView) }
                it.onDestroyed()
            }
        }
    }

    private fun moveBy(dx: Float, dy: Float) {
        val layout = params ?: return
        val currentHost = host ?: return
        posX += dx.roundToInt()
        posY += dy.roundToInt()
        layout.x = posX
        layout.y = posY
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { windowManager.updateViewLayout(currentHost.composeView, layout) }
        } else {
            mainHandler.post {
                host?.let {
                    runCatching { windowManager.updateViewLayout(it.composeView, layout) }
                }
            }
        }
    }

    private fun persistPosition() {
        prefs.edit {
            putInt(Prefs.OVERLAY_X, posX)
            putInt(Prefs.OVERLAY_Y, posY)
        }
    }
}

/**
 * Ordered layout registry for the floating window. Adding another presentation
 * later only requires one enum entry and one rendering branch; cycling remains
 * unchanged and every newly opened overlay still starts in data-only mode.
 */
private enum class OverlayDisplayMode {
    DATA_ONLY,
    FAN_CONTROL,
    FREQUENCY_CONTROL;

    fun next(): OverlayDisplayMode = entries[(ordinal + 1) % entries.size]
}

private data class OverlayCoreGroup(
    val labelRes: Int,
    val cpuIds: Set<Int>,
)

private val overlayCoreGroups = listOf(
    OverlayCoreGroup(R.string.e_cores, setOf(0, 1, 2)),
    OverlayCoreGroup(R.string.p_cores, setOf(3, 4, 5, 6)),
    OverlayCoreGroup(R.string.x_core, setOf(7)),
)

@Composable
private fun OverlayContent(
    onDrag: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onAdjustFan: (Int) -> Unit,
    onAdjustFrequency: (Int, Int) -> Unit,
    onClose: () -> Unit,
) {
    val telemetry by TelemetryRepository.state.collectAsState()
    val thermal = telemetry.thermal
    var displayMode by remember { mutableStateOf(OverlayDisplayMode.DATA_ONLY) }

    fun cycleDisplayMode() {
        displayMode = displayMode.next()
    }

    Box(
        modifier = Modifier
            .width(168.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xE6151B1C))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
            .padding(horizontal = 9.dp, vertical = 10.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = onDragFinished,
                    onDragCancel = onDragFinished,
                ) { change, amount ->
                    change.consume()
                    onDrag(amount.x, amount.y)
                }
            }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = Color(0xFFFFB000),
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onClose),
                )
            }
            Column(
                modifier = Modifier.clickable(onClick = ::cycleDisplayMode),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                OverlayTemperatureGroup(stringResource(R.string.cpu), thermal.cpuSummary)
                OverlayTemperatureGroup(stringResource(R.string.gpu), thermal.gpuSummary)
                OverlayThermalMetricsGroup(
                    metrics = listOf(
                        stringResource(R.string.ddr_short) to thermal.ddr
                            ?.let { formatTemperature(it.tempC) },
                        stringResource(R.string.battery_short) to thermal.battery
                            ?.let { formatTemperature(it.tempC) },
                        stringResource(R.string.usb_therm) to thermal.usb
                            ?.let { formatTemperature(it.tempC) },
                    ),
                )
                if (displayMode != OverlayDisplayMode.FAN_CONTROL) {
                    OverlayFrequencyGroup(
                        groups = overlayCoreGroups,
                        currentFrequenciesKhz = telemetry.frequency.currentFrequenciesKhz,
                    )
                }
            }
            if (displayMode == OverlayDisplayMode.FAN_CONTROL) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OverlayFanButton(
                        increase = false,
                        enabled = telemetry.fanAdjustEnabled,
                        onClick = { onAdjustFan(-5) },
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.fan_speed),
                            color = Color(0xFFFFB000),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${telemetry.fanPercent}%",
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OverlayFanButton(
                        increase = true,
                        enabled = telemetry.fanAdjustEnabled,
                        onClick = { onAdjustFan(5) },
                    )
                }
                Spacer(Modifier.height(4.dp))
                OverlayCurvePreview(
                    name = telemetry.activeCurveName,
                    points = telemetry.activeCurvePoints,
                    currentTempC = thermal.controlTempC,
                )
            }
            if (displayMode == OverlayDisplayMode.FREQUENCY_CONTROL) {
                Text(
                    text = telemetry.frequency.activeProfileName,
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFFFB000),
                    fontSize = 9.5.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                overlayCoreGroups.forEach { group ->
                    val policy = telemetry.frequency.policies.policyFor(group.cpuIds)
                    OverlayFrequencyControl(
                        title = stringResource(group.labelRes),
                        policy = policy,
                        targetFrequencyKhz = policy?.let {
                            telemetry.frequency.targetMaxFrequenciesKhz[it.id]
                        },
                        enabled = telemetry.frequency.adjustEnabled,
                        onAdjust = { direction ->
                            policy?.let { onAdjustFrequency(it.id, direction) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayCurvePreview(
    name: String,
    points: List<FanCurvePoint>,
    currentTempC: Double,
) {
    val sortedPoints = remember(points) { points.sortedBy { it.tempC } }
    val curvePath = remember { Path() }
    val density = LocalDensity.current
    val curveStroke = remember(density) {
        Stroke(width = with(density) { 3.dp.toPx() }, cap = StrokeCap.Round)
    }
    val pointRadiusPx = remember(density) { with(density) { 2.2.dp.toPx() } }
    val markerStrokeWidthPx = remember(density) { with(density) { 1.5.dp.toPx() } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x1AFFFFFF), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
    ) {
        Text(
            text = name,
            color = Color(0xFFFFB000),
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        val lineColor = Color(0xFFFFB000)
        val markerColor = Color(0xFFFF5D6C)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            if (sortedPoints.size < 2) return@Canvas
            fun x(temp: Int): Float = ((temp - 20f) / 80f * size.width)
                .coerceIn(0f, size.width)
            fun y(percent: Int): Float = size.height -
                (percent / 100f * size.height).coerceIn(0f, size.height)

            drawLine(
                color = Color(0x24FFFFFF),
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
            )
            curvePath.reset()
            sortedPoints.forEachIndexed { index, point ->
                val pointX = x(point.tempC)
                val pointY = y(point.speedPercent)
                if (index == 0) curvePath.moveTo(pointX, pointY) else curvePath.lineTo(pointX, pointY)
            }
            drawPath(
                path = curvePath,
                color = lineColor,
                style = curveStroke,
            )
            sortedPoints.forEach { point ->
                drawCircle(
                    color = Color.White,
                    radius = pointRadiusPx,
                    center = Offset(x(point.tempC), y(point.speedPercent)),
                )
            }
            if (currentTempC in 20.0..100.0) {
                val currentX = ((currentTempC.toFloat() - 20f) / 80f * size.width)
                    .coerceIn(0f, size.width)
                drawLine(
                    color = markerColor,
                    start = Offset(currentX, 0f),
                    end = Offset(currentX, size.height),
                    strokeWidth = markerStrokeWidthPx,
                )
            }
        }
    }
}

@Composable
private fun OverlayFanButton(
    increase: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(42.dp),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) Color(0x99FFFFFF) else Color(0x33FFFFFF),
        ),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color(0x55FFFFFF),
        ),
    ) {
        Icon(
            imageVector = if (increase) Icons.Default.Add else Icons.Default.Remove,
            contentDescription = stringResource(
                if (increase) R.string.increase_fan_speed else R.string.decrease_fan_speed
            ),
            modifier = Modifier.size(23.dp),
        )
    }
}

@Composable
private fun OverlayFrequencyControl(
    title: String,
    policy: CpuFrequencyPolicy?,
    targetFrequencyKhz: Int?,
    enabled: Boolean,
    onAdjust: (Int) -> Unit,
) {
    val frequencies = policy?.supportedFrequencies.orEmpty()
    val selectedIndex = targetFrequencyKhz?.let { target ->
        frequencies.indices.minByOrNull { index ->
            abs(frequencies[index].toLong() - target.toLong())
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OverlayFrequencyButton(
            increase = false,
            enabled = enabled && selectedIndex != null && selectedIndex > 0,
            description = stringResource(R.string.decrease_core_frequency, title),
            onClick = { onAdjust(-1) },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = Color(0xFFFFB000),
                fontSize = 9.5.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = targetFrequencyKhz?.let(::formatOverlayFrequency)
                    ?: stringResource(R.string.not_available),
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        OverlayFrequencyButton(
            increase = true,
            enabled = enabled && selectedIndex != null && selectedIndex < frequencies.lastIndex,
            description = stringResource(R.string.increase_core_frequency, title),
            onClick = { onAdjust(1) },
        )
    }
}

@Composable
private fun OverlayFrequencyButton(
    increase: Boolean,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(34.dp),
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) Color(0x99FFFFFF) else Color(0x33FFFFFF),
        ),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            contentColor = Color.White,
            disabledContentColor = Color(0x55FFFFFF),
        ),
    ) {
        Icon(
            imageVector = if (increase) Icons.Default.Add else Icons.Default.Remove,
            contentDescription = description,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun OverlayTemperatureGroup(
    title: String,
    summary: TemperatureSummary,
) {
    val maxColor = tempColor(summary.maxC)
    val averageLabel = stringResource(R.string.average_short)
    val maximumLabel = stringResource(R.string.maximum_short)
    val unavailable = stringResource(R.string.not_available)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x1AFFFFFF), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = Color(0xFFFFB000), fontWeight = FontWeight.Bold)) {
                    append("$title: ")
                }
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                    append(
                        if (summary.count > 0) {
                            "$averageLabel ${formatTemperature(summary.averageC)}"
                        } else {
                            "$averageLabel $unavailable"
                        }
                    )
                }
            },
            fontSize = 10.sp,
            maxLines = 1,
        )
        Text(
            if (summary.count > 0) {
                "$maximumLabel: ${summary.hottest?.name ?: unavailable}  " +
                    formatTemperature(summary.maxC)
            } else {
                "$maximumLabel: $unavailable"
            },
            color = maxColor,
            fontSize = 9.5.sp,
            lineHeight = 10.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun OverlayThermalMetricsGroup(
    metrics: List<Pair<String, String?>>,
) {
    val unavailable = stringResource(R.string.not_available)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x1AFFFFFF), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        metrics.forEach { (title, value) ->
            OverlayCompactMetric(title, value ?: unavailable)
        }
    }
}

@Composable
private fun OverlayFrequencyGroup(
    groups: List<OverlayCoreGroup>,
    currentFrequenciesKhz: Map<Int, Int>,
) {
    val unavailable = stringResource(R.string.not_available)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x1AFFFFFF), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        groups.forEach { group ->
            val title = stringResource(group.labelRes)
            val frequencyKhz = averageFrequency(currentFrequenciesKhz, group.cpuIds)
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(color = Color(0xFFFFB000), fontWeight = FontWeight.Bold)
                    ) {
                        append("$title: ")
                    }
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                        append(frequencyKhz?.let(::formatOverlayFrequency) ?: unavailable)
                    }
                },
                fontSize = 10.sp,
                lineHeight = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OverlayCompactMetric(title: String, value: String) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xFFFFB000), fontWeight = FontWeight.Bold)) {
                append("$title: ")
            }
            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                append(value)
            }
        },
        fontSize = 10.sp,
        lineHeight = 11.sp,
        maxLines = 1,
    )
}

private fun averageFrequency(values: Map<Int, Int>, cpuIds: Set<Int>): Int? = cpuIds
    .mapNotNull(values::get)
    .filter { it > 0 }
    .takeIf { it.isNotEmpty() }
    ?.average()
    ?.roundToInt()

private fun List<CpuFrequencyPolicy>.policyFor(cpuIds: Set<Int>): CpuFrequencyPolicy? =
    filter { policy -> policy.cpuIds.any(cpuIds::contains) }
        .maxByOrNull { policy -> policy.cpuIds.count(cpuIds::contains) }

private fun formatOverlayFrequency(frequencyKhz: Int): String = when {
    frequencyKhz >= 1_000_000 -> String.format(
        Locale.getDefault(),
        "%.2f GHz",
        frequencyKhz / 1_000_000.0,
    )
    else -> String.format(Locale.getDefault(), "%.0f MHz", frequencyKhz / 1_000.0)
}

private fun tempColor(value: Double): Color = when {
    value >= 80.0 -> Color(0xFFFF5D6C)
    value >= 65.0 -> Color(0xFFFFB000)
    else -> Color.White
}
