package io.github.zhucebuliaomax.retrocontrol.hardware

import android.content.SharedPreferences
import android.util.Log
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import com.topjohnwu.superuser.Shell

/** Selectively enables or suppresses kernel thermal trips bound to the pwm-fan. */
object KernelFanThermalController {
    private const val TAG = "KernelFanThermal"
    private const val THERMAL_BASE = "/sys/class/thermal"
    internal const val DISABLED_TRIP_TEMP_MILLIDEGREES = 125_000

    sealed interface ApplyResult {
        data object Success : ApplyResult
        data class Fault(val code: String) : ApplyResult
    }

    private const val ERROR_NO_TRIPS = "FC-E01"
    private const val ERROR_BACKUP = "FC-E02"
    private const val ERROR_DISABLE_ZONE = "FC-E03"
    private const val ERROR_WRITE_TRIP = "FC-E04"
    private const val ERROR_RESTORE_MODE = "FC-E05"
    private const val ERROR_VERIFY = "FC-E06"
    private const val ERROR_RELEASE_FAN = "FC-E07"

    internal data class FanTrip(
        val zonePath: String,
        val zoneType: String,
        val kind: ThermalKind?,
        val tripIndex: Int,
        val currentTemp: Int?,
    ) {
        val tempPath: String = "$zonePath/trip_point_${tripIndex}_temp"
        val preferenceKey: String = buildString {
            append(Prefs.KERNEL_FAN_TRIP_ORIGINAL_PREFIX)
            append(zoneType.map { if (it.isLetterOrDigit()) it else '_' }.joinToString(""))
            append('_')
            append(tripIndex)
        }
    }

    // The journal is private to the service and survives configuration import and reset.
    // Paths are reconstructed from live pwm-fan bindings before any journal value is used.
    private const val BOOT = "boot"
    private const val ERROR_HANDBACK = "FC-E08"
    private val zonePathRegex = Regex("$THERMAL_BASE/thermal_zone[0-9]+")
    private val policyName = Regex("[A-Za-z0-9_-]+")
    private val modeNames = setOf("enabled", "disabled")

    private fun read(path: String): String? =
        Shell.cmd("cat $path 2>/dev/null").exec().takeIf { it.isSuccess }?.out?.singleOrNull()?.trim()

    private fun bootId(): String? = read("/proc/sys/kernel/random/boot_id")
        ?.takeIf { it.matches(Regex("[0-9a-fA-F-]{36}")) }

    private fun write(path: String, value: String): Boolean {
        val result = Shell.cmd("echo $value > $path 2>/dev/null && cat $path 2>/dev/null").exec()
        return result.isSuccess && result.out.lastOrNull()?.trim() == value
    }

    private fun snapshot(
        trips: List<FanTrip>,
        prefs: SharedPreferences,
        journal: SharedPreferences,
        boot: String,
    ): Boolean {
        val editor = journal.edit().clear().putString(BOOT, boot)
        for ((zone, bindings) in trips.groupBy { it.zonePath }) {
            val mode = read("$zone/mode")?.takeIf { it in modeNames } ?: return false
            val policy = read("$zone/policy")?.takeIf { policyName.matches(it) } ?: return false
            var legacy = false
            for (trip in bindings) {
                val current = trip.currentTemp ?: return false
                val original = if (current == DISABLED_TRIP_TEMP_MILLIDEGREES) {
                    legacy = true
                    prefs.all[trip.preferenceKey] as? Int ?: return false
                } else current
                if (original !in 1 until DISABLED_TRIP_TEMP_MILLIDEGREES) return false
                editor.putInt(trip.tempPath, original)
            }
            editor.putString("$zone/type", bindings.first().zoneType)
            // Older versions only saved temperatures. Re-enable native protection on handback.
            editor.putString("$zone/mode", if (legacy) "enabled" else mode)
            editor.putString("$zone/policy", policy)
        }
        return editor.commit()
    }

    private fun matchesTopology(trips: List<FanTrip>, values: Map<String, *>): Boolean {
        val zones = trips.map { it.zonePath }.toSet()
        return values.size == 1 + trips.size + 3 * zones.size && trips.all {
            values["${it.zonePath}/type"] == it.zoneType &&
                (values[it.tempPath] as? Int ?: 0) in 1 until DISABLED_TRIP_TEMP_MILLIDEGREES &&
                values["${it.zonePath}/mode"] in modeNames &&
                (values["${it.zonePath}/policy"] as? String)?.matches(policyName) == true
        }
    }

    @Synchronized
    fun restore(journal: SharedPreferences): ApplyResult {
        if (!journal.contains(BOOT)) return ApplyResult.Success
        val boot = bootId() ?: return ApplyResult.Fault(ERROR_HANDBACK)
        if (boot != journal.getString(BOOT, null)) {
            // sysfs is recreated on boot, so previous node numbers and values are obsolete.
            return if (journal.edit().clear().commit()) ApplyResult.Success else ApplyResult.Fault(ERROR_BACKUP)
        }
        val trips = discoverFanTrips()
        val values = journal.all
        val completeTopology = matchesTopology(trips, values)
        val zones = trips.groupBy { it.zonePath }.mapNotNull { (zone, bindings) ->
            if (values["$zone/type"] != bindings.first().zoneType) return@mapNotNull null
            val mode = (values["$zone/mode"] as? String)?.takeIf { it in modeNames } ?: return@mapNotNull null
            val policy = (values["$zone/policy"] as? String)?.takeIf(policyName::matches) ?: return@mapNotNull null
            val temperatures = bindings.mapNotNull readTrip@{ trip ->
                val original = values[trip.tempPath] as? Int ?: return@readTrip null
                if (original in 1 until DISABLED_TRIP_TEMP_MILLIDEGREES) trip.tempPath to original else null
            }.toMap()
            if (temperatures.isEmpty()) null else NativeFanZone(zone, mode, policy, temperatures)
        }
        if (zones.isEmpty()) return ApplyResult.Fault(ERROR_HANDBACK)
        FanController.invalidateDiscovery()
        val restored = restoreNativeFanZones(zones, ::read, ::write) {
            FanController.writePercent(0.0) is FanController.WriteResult.Success
        }
        FanController.invalidateLastAppliedOutput()
        if (!restored || !completeTopology || !journal.edit().clear().commit()) return ApplyResult.Fault(ERROR_HANDBACK)
        Log.i(TAG, "Restored ${trips.size} native fan trips in ${zones.size} zones")
        return ApplyResult.Success
    }

    @Synchronized
    fun apply(prefs: SharedPreferences, journal: SharedPreferences, disableThermalProtection: Boolean): ApplyResult {
        val boot = bootId() ?: return ApplyResult.Fault(ERROR_BACKUP)
        val trips = discoverFanTrips()
        if (trips.isEmpty() || trips.any { it.currentTemp == null }) return ApplyResult.Fault(ERROR_NO_TRIPS)
        if (journal.getString(BOOT, null) != boot && !snapshot(trips, prefs, journal, boot)) {
            return ApplyResult.Fault(ERROR_BACKUP)
        }
        if (!matchesTopology(trips, journal.all)) return ApplyResult.Fault(ERROR_BACKUP)
        val zones = trips.distinctBy { it.zonePath }
        val modes = zones.associate { trip ->
            trip.zonePath to targetZoneMode(trip.kind, disableThermalProtection)
        }
        val error = when {
            !zones.all { write("${it.zonePath}/mode", "disabled") } -> ERROR_DISABLE_ZONE
            !trips.all { write(it.tempPath, DISABLED_TRIP_TEMP_MILLIDEGREES.toString()) } -> ERROR_WRITE_TRIP
            !modes.all { (zone, mode) -> write("$zone/mode", mode) } -> ERROR_RESTORE_MODE
            !releaseFanCoolingDemand() -> ERROR_RELEASE_FAN
            !verify(trips, modes) -> ERROR_VERIFY
            else -> null
        }
        if (error != null) {
            Log.w(TAG, "Acquire failed at $error, restoring native policy")
            val restored = restore(journal)
            return if (restored is ApplyResult.Fault) restored else ApplyResult.Fault(error)
        }
        FanController.invalidateLastAppliedOutput()
        Log.i(TAG, "Acquired ${trips.size} fan trips in ${zones.size} zones")
        return ApplyResult.Success
    }

    @Synchronized
    fun verifyOwnership(disableThermalProtection: Boolean): Boolean {
        val trips = discoverFanTrips()
        if (trips.isEmpty() || trips.any { it.currentTemp != DISABLED_TRIP_TEMP_MILLIDEGREES }) {
            return false
        }
        val actualModes = readZoneModes(trips.map { it.zonePath }.distinct())
        return hasExpectedOwnership(trips, actualModes, disableThermalProtection)
    }

    /**
     * Flushes step_wise's retained cooling targets across every fan-owning zone
     * (including disabled zones such as usb-therm), clears cur_state to 0, and
     * restores each zone's original governor and mode before returning.
     */
    @Synchronized
    fun releaseFanCoolingDemand(): Boolean {
        val fanPath = FanController.discoverFanPath() ?: return false
        val zonePaths = discoverFanTrips().map { it.zonePath }.distinct()
        if (zonePaths.isEmpty()) return false

        val zoneStates = zonePaths.map { zonePath ->
            val state = Shell.cmd(
                "cat $zonePath/mode 2>/dev/null; cat $zonePath/policy 2>/dev/null"
            ).exec()
            val mode = state.out.getOrNull(0)?.trim()
            val policy = state.out.getOrNull(1)?.trim()
            if (!state.isSuccess || mode !in modeNames) return false
            if (policy.isNullOrEmpty() || !policyName.matches(policy)) {
                return false
            }
            FanZoneRuntimeState(zonePath, mode!!, policy)
        }
        val script = buildReleaseFanCoolingDemandScript(fanPath, zoneStates)
        val released = Shell.cmd(script).exec().isSuccess
        FanController.invalidateLastAppliedOutput()
        return released
    }

    internal fun targetZoneMode(kind: ThermalKind?, disableThermalProtection: Boolean): String =
        when (kind) {
            ThermalKind.USB -> "disabled"
            ThermalKind.CPU, ThermalKind.GPU -> if (disableThermalProtection) "disabled" else "enabled"
            else -> "enabled"
        }

    internal fun buildDiscoverFanTripsScript(): String = buildString {
        append("for z in $THERMAL_BASE/thermal_zone*; do ")
        append("[ -d \"\$z\" ] || continue; ")
        append("for c in \"\$z\"/cdev[0-9]*; do ")
        append("[ -L \"\$c\" ] || continue; ")
        append("[ \"\$(cat \"\$c/type\" 2>/dev/null)\" = pwm-fan ] || continue; ")
        append("t=\$(cat \"\$z/type\" 2>/dev/null); ")
        append("n=\${c##*/cdev}; i=\$(cat \"\$z/cdev\${n}_trip_point\" 2>/dev/null); ")
        append("v=\$(cat \"\$z/trip_point_\${i}_temp\" 2>/dev/null); ")
        append("echo \"\$z|\$t|\$i|\$v\"; done; done")
    }

    internal fun parseDiscoveredFanTrips(lines: List<String>): List<FanTrip> =
        lines.mapNotNull { line ->
            val fields = line.trim().split('|')
            if (fields.size != 4) return@mapNotNull null
            val zonePath = fields[0].trim()
            val zoneType = fields[1].trim()
            if (!zonePathRegex.matches(zonePath) || zoneType.isEmpty()) return@mapNotNull null
            val tripIndex = fields[2].trim().toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
            FanTrip(
                zonePath = zonePath,
                zoneType = zoneType,
                kind = ThermalClassifier.classify(zoneType),
                tripIndex = tripIndex,
                currentTemp = fields[3].trim().toIntOrNull(),
            )
        }.distinctBy { Triple(it.zonePath, it.zoneType, it.tripIndex) }

    internal fun buildReadZoneModesScript(zonePaths: List<String>): String =
        zonePaths.distinct().joinToString("; ") { zonePath ->
            "echo \"$zonePath|\$(cat \"$zonePath/mode\" 2>/dev/null)\""
        }

    internal fun parseZoneModes(lines: List<String>): Map<String, String> =
        lines.mapNotNull { line ->
            val fields = line.trim().split('|')
            if (fields.size != 2) return@mapNotNull null
            val zonePath = fields[0].trim()
            val mode = fields[1].trim()
            if (!zonePathRegex.matches(zonePath) || mode !in modeNames) return@mapNotNull null
            zonePath to mode
        }.toMap()

    internal fun hasExpectedOwnership(
        trips: List<FanTrip>,
        zoneModes: Map<String, String>,
        disableThermalProtection: Boolean,
    ): Boolean {
        if (trips.isEmpty()) return false
        if (trips.any { it.currentTemp != DISABLED_TRIP_TEMP_MILLIDEGREES }) return false
        return trips.distinctBy { it.zonePath }.all { trip ->
            zoneModes[trip.zonePath] == targetZoneMode(trip.kind, disableThermalProtection)
        }
    }

    private fun discoverFanTrips(): List<FanTrip> =
        parseDiscoveredFanTrips(Shell.cmd(buildDiscoverFanTripsScript()).exec().out)

    private fun readZoneModes(zonePaths: List<String>): Map<String, String> {
        if (zonePaths.isEmpty()) return emptyMap()
        val result = Shell.cmd(buildReadZoneModesScript(zonePaths)).exec()
        if (!result.isSuccess) return emptyMap()
        return parseZoneModes(result.out)
    }

    private fun verify(
        trips: List<FanTrip>,
        targetModes: Map<String, String>,
    ): Boolean {
        val tripsMatch = trips.all { trip ->
            Shell.cmd("cat ${trip.tempPath} 2>/dev/null").exec().out
                .lastOrNull()?.trim()?.toIntOrNull() == DISABLED_TRIP_TEMP_MILLIDEGREES
        }
        val actualModes = readZoneModes(targetModes.keys.toList())
        val modesMatch = targetModes.all { (zonePath, expected) ->
            actualModes[zonePath] == expected
        }
        if (!tripsMatch || !modesMatch) {
            Log.w(TAG, "pwm-fan ownership readback verification failed")
        }
        return tripsMatch && modesMatch
    }
}

internal data class FanZoneRuntimeState(
    val path: String,
    val mode: String,
    val policy: String,
)

/**
 * Builds a single-shell transaction that clears stale step_wise instance targets
 * on every fan-owning zone (including disabled ones like usb-therm) while
 * restoring every zone's original governor and mode on both success and failure.
 */
internal fun buildReleaseFanCoolingDemandScript(
    fanPath: String,
    zones: List<FanZoneRuntimeState>,
): String = buildString {
    val rebindZones = zones.filter { it.policy != "user_space" }
    append("restore_fan_zones() { rc=0; ")
    zones.forEach { zone ->
        append("echo ${zone.policy} > ${zone.path}/policy 2>/dev/null || rc=1; ")
        append("echo ${zone.mode} > ${zone.path}/mode 2>/dev/null || rc=1; ")
    }
    append("return \$rc; }; trap restore_fan_zones EXIT; ")
    zones.forEach { zone ->
        if (zone.mode != "disabled") {
            append("echo disabled > ${zone.path}/mode 2>/dev/null || exit 1; ")
        }
    }
    zones.forEach { zone ->
        append("echo 0 > $fanPath/cur_state 2>/dev/null || exit 1; ")
        append("echo enabled > ${zone.path}/mode 2>/dev/null || exit 1; ")
        append("echo disabled > ${zone.path}/mode 2>/dev/null || exit 1; ")
    }
    rebindZones.forEach { zone ->
        append("echo user_space > ${zone.path}/policy 2>/dev/null || exit 1; ")
    }
    append("echo 0 > $fanPath/cur_state 2>/dev/null || exit 1; ")
    append("restore_fan_zones || exit 1; trap - EXIT; ")
    append("[ \"\$(cat $fanPath/cur_state 2>/dev/null)\" = 0 ]")
}

internal data class NativeFanZone(
    val path: String,
    val mode: String,
    val governor: String,
    val temperatures: Map<String, Int>,
)

/** Attempt every reachable node even if one write fails; the caller retains the journal for retry. */
internal fun restoreNativeFanZones(
    zones: List<NativeFanZone>,
    read: (String) -> String?,
    write: (String, String) -> Boolean,
    stopDirectPwm: () -> Boolean,
): Boolean {
    var success = true
    for (zone in zones) {
        if (!write("${zone.path}/mode", "disabled")) success = false
    }
    if (!stopDirectPwm()) success = false
    for (zone in zones) {
        for ((path, temperature) in zone.temperatures) {
            if (!write(path, temperature.toString())) success = false
        }
        val policyPath = "${zone.path}/policy"
        if (read(policyPath) != zone.governor && !write(policyPath, zone.governor)) success = false
        if (!write("${zone.path}/mode", zone.mode)) success = false
    }
    return success
}
