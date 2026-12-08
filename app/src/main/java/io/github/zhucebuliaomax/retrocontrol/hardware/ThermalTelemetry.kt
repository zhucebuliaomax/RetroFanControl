package io.github.zhucebuliaomax.retrocontrol.hardware

import java.io.File
import java.io.FileInputStream

enum class ThermalKind { CPU, GPU, DDR, BATTERY, USB }

enum class SocThermalMode { HOTSPOT, AVERAGE }

data class ThermalReading(
    val zone: String,
    val name: String,
    val kind: ThermalKind,
    val tempC: Double,
)

data class TemperatureSummary(
    val averageC: Double = 0.0,
    val maxC: Double = 0.0,
    val count: Int = 0,
    val hottest: ThermalReading? = null,
    val hotspotAverageC: Double = 0.0,
)

data class ThermalSnapshot(
    val readings: List<ThermalReading> = emptyList(),
) {
    val cpu: List<ThermalReading>
    val gpu: List<ThermalReading>
    val ddr: ThermalReading?
    val battery: ThermalReading?
    val usbReadings: List<ThermalReading>

    init {
        val cpuList = ArrayList<ThermalReading>()
        val gpuList = ArrayList<ThermalReading>()
        val usbList = ArrayList<ThermalReading>()
        var firstDdr: ThermalReading? = null
        var firstBattery: ThermalReading? = null
        for (reading in readings) {
            if (!reading.tempC.isFinite()) continue
            when (reading.kind) {
                ThermalKind.CPU -> cpuList.add(reading)
                ThermalKind.GPU -> gpuList.add(reading)
                ThermalKind.DDR -> if (firstDdr == null) firstDdr = reading
                ThermalKind.BATTERY -> if (firstBattery == null) firstBattery = reading
                ThermalKind.USB -> usbList.add(reading)
            }
        }
        cpu = cpuList
        gpu = gpuList
        ddr = firstDdr
        battery = firstBattery
        usbReadings = usbList
    }

    val usb: ThermalReading? = ThermalSensorReader.selectUsbReading(usbReadings)
    val usbHotspot: ThermalReading? =
        usbReadings.firstOrNull { it.name.trim().lowercase() == "usb" && it != usb }
            ?: usbReadings.firstOrNull { it != usb }

    val cpuSummary: TemperatureSummary = summarize(cpu)
    val gpuSummary: TemperatureSummary = summarize(gpu)
    val computeSummary: TemperatureSummary by lazy(LazyThreadSafetyMode.PUBLICATION) {
        summarize(cpu + gpu)
    }

    /** The fan curve follows the hotter of the CPU and GPU average temperatures. */
    val controlTempC: Double = controlTempC(SocThermalMode.AVERAGE)

    fun controlTempC(mode: SocThermalMode): Double {
        val cpuTemp = if (cpuSummary.count > 0) {
            when (mode) {
                SocThermalMode.HOTSPOT -> cpuSummary.hotspotAverageC
                SocThermalMode.AVERAGE -> cpuSummary.averageC
            }
        } else {
            null
        }
        val gpuTemp = if (gpuSummary.count > 0) {
            when (mode) {
                SocThermalMode.HOTSPOT -> gpuSummary.hotspotAverageC
                SocThermalMode.AVERAGE -> gpuSummary.averageC
            }
        } else {
            null
        }
        return when {
            cpuTemp != null && gpuTemp != null -> maxOf(cpuTemp, gpuTemp)
            cpuTemp != null -> cpuTemp
            gpuTemp != null -> gpuTemp
            else -> 0.0
        }
    }

    companion object {
        const val HOTSPOT_SENSOR_COUNT = 2

        private fun summarize(items: List<ThermalReading>): TemperatureSummary {
            if (items.isEmpty()) return TemperatureSummary()
            var count = 0
            var sum = 0.0
            var hottest: ThermalReading? = null
            var top1 = Double.NEGATIVE_INFINITY
            var top2 = Double.NEGATIVE_INFINITY
            for (item in items) {
                val temp = item.tempC
                if (!temp.isFinite()) continue
                count++
                sum += temp
                if (temp > top1) {
                    top2 = top1
                    top1 = temp
                    hottest = item
                } else if (temp > top2) {
                    top2 = temp
                }
            }
            if (count == 0 || hottest == null) return TemperatureSummary()
            val hotspotAverageC = if (count >= HOTSPOT_SENSOR_COUNT) {
                (top1 + top2) / 2.0
            } else {
                top1
            }
            return TemperatureSummary(
                averageC = sum / count,
                maxC = top1,
                count = count,
                hottest = hottest,
                hotspotAverageC = hotspotAverageC,
            )
        }
    }
}

/**
 * Dynamically discovers only CPU, GPU, DDR, battery and USB thermal zones.
 * Zone indices are deliberately never hardcoded.
 */
object ThermalSensorReader {
    private const val THERMAL_BASE = "/sys/class/thermal"
    private const val USB_PRIMARY_TYPE = "usb-therm"
    private const val USB_PREFIX = "usb-"

    private data class Sensor(val zone: String, val type: String, val kind: ThermalKind, val temp: File)

    @Volatile
    private var sensors: List<Sensor>? = null

    fun read(): ThermalSnapshot {
        return readSensors(discover())
    }

    /** Reads only the explicitly selected USB control sensor. */
    fun readUsb(): ThermalSnapshot {
        val usb = selectUsbSensor(discover().filter { it.kind == ThermalKind.USB })
        return readSensors(listOfNotNull(usb))
    }

    fun invalidateDiscovery() {
        sensors = null
    }

    private fun readSensors(selected: List<Sensor>): ThermalSnapshot {
        if (selected.isEmpty()) return ThermalSnapshot()
        val buffer = ByteArray(64)
        val values = ArrayList<ThermalReading>(selected.size)
        for (sensor in selected) {
            val text = readSmallText(sensor.temp, buffer) ?: continue
            val raw = text.toDoubleOrNull() ?: continue
            val celsius = normalize(raw)
            if (!celsius.isFinite() || celsius !in 0.1..125.0) continue
            values.add(
                ThermalReading(
                    zone = sensor.zone,
                    name = sensor.type,
                    kind = sensor.kind,
                    tempC = celsius,
                )
            )
        }
        return ThermalSnapshot(values)
    }

    private fun readSmallText(file: File, buffer: ByteArray): String? = runCatching {
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < buffer.size) {
                val read = input.read(buffer, offset, buffer.size - offset)
                if (read <= 0) break
                offset += read
            }
            var start = 0
            var end = offset
            while (start < end && (buffer[start].toInt() and 0xFF) <= 0x20) start++
            while (end > start && (buffer[end - 1].toInt() and 0xFF) <= 0x20) end--
            if (start >= end) return@runCatching null
            String(buffer, start, end - start, Charsets.UTF_8)
        }
    }.getOrNull()

    fun selectUsbReading(readings: List<ThermalReading>): ThermalReading? =
        selectPreferredUsb(readings) { it.name }

    private fun selectUsbSensor(items: List<Sensor>): Sensor? =
        selectPreferredUsb(items) { it.type }

    internal fun selectUsbType(types: List<String>): String? =
        selectPreferredUsb(types.map { it.trim().lowercase() }) { it }

    private inline fun <T> selectPreferredUsb(items: List<T>, typeOf: (T) -> String): T? =
        items.firstOrNull { typeOf(it).trim().lowercase() == USB_PRIMARY_TYPE }
            ?: items.firstOrNull { typeOf(it).trim().lowercase().startsWith(USB_PREFIX) }
            ?: items.firstOrNull()

    internal fun normalize(raw: Double): Double =
        if (kotlin.math.abs(raw) >= 1_000.0) raw / 1_000.0 else raw

    private fun discover(): List<Sensor> {
        sensors?.let { return it }
        val discovered = File(THERMAL_BASE).listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("thermal_zone") }
            ?.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
            ?.mapNotNull { zone ->
                val type = runCatching { File(zone, "type").readText().trim() }.getOrNull()
                    ?.lowercase()
                    ?: return@mapNotNull null
                val kind = ThermalClassifier.classify(type)
                    ?: return@mapNotNull null
                val temp = File(zone, "temp").takeIf { it.exists() } ?: return@mapNotNull null
                Sensor(zone.name, type, kind, temp)
            }
            .orEmpty()
        sensors = discovered.takeIf { it.isNotEmpty() }
        return discovered
    }

    internal fun classify(type: String): ThermalKind? =
        ThermalClassifier.classify(type)
}
