package io.github.zhucebuliaomax.retrocontrol.service

import com.topjohnwu.superuser.Shell

/** Foreground activity-state signal parsed from Android's `events` logcat buffer. */
internal sealed interface ForegroundActivityEvent {
    data class Resumed(val userId: Int, val packageName: String) : ForegroundActivityEvent
    data object FocusedTaskChanged : ForegroundActivityEvent
}

/** Reads Android's resumed activity through the already-required root shell. */
object ForegroundAppResolver {
    private const val TAG_WM_SET_RESUMED_ACTIVITY = "wm_set_resumed_activity"
    private const val TAG_WM_FOCUSED_ROOT_TASK = "wm_focused_root_task"

    private val componentPattern = Regex(
        "(?:u\\d+\\s+)?([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/[A-Za-z0-9_.$]+"
    )

    fun currentPackageName(): String? = resolvePackageName(
        readActivityLines = { Shell.cmd("dumpsys activity activities").exec().out },
        readWindowDisplayLines = { Shell.cmd("dumpsys window displays").exec().out },
        readWindowLines = { Shell.cmd("dumpsys window windows").exec().out },
    )

    internal fun resolvePackageName(
        readActivityLines: () -> List<String>,
        readWindowDisplayLines: () -> List<String>,
        readWindowLines: () -> List<String>,
    ): String? {
        parseActivityPackage(readActivityLines())?.let { return it }
        parseWindowPackage(readWindowDisplayLines())?.let { return it }
        return parseWindowPackage(readWindowLines())
    }

    internal fun parseActivityPackage(lines: List<String>): String? =
        parsePackage(lines, activityFieldPriority)

    internal fun parseWindowPackage(lines: List<String>): String? =
        parsePackage(lines, windowFieldPriority)

    internal fun parseEventsLogLine(line: String): ForegroundActivityEvent? {
        val resumedIdx = line.indexOf(TAG_WM_SET_RESUMED_ACTIVITY)
        if (resumedIdx >= 0) {
            val bracketStart = line.indexOf('[', startIndex = resumedIdx + TAG_WM_SET_RESUMED_ACTIVITY.length)
            if (bracketStart < 0) return null
            val firstComma = line.indexOf(',', startIndex = bracketStart + 1)
            if (firstComma < 0) return null
            val userId = line.substring(bracketStart + 1, firstComma).trim().toIntOrNull()
                ?.takeIf { it >= 0 }
                ?: return null
            val secondComma = line.indexOf(',', startIndex = firstComma + 1)
            if (secondComma < 0) return null
            val bracketEnd = line.indexOf(']', startIndex = firstComma + 1)
            if (bracketEnd in 0 until secondComma) return null
            val component = line.substring(firstComma + 1, secondComma).trim()
            val slashIdx = component.indexOf('/')
            if (slashIdx <= 0 || slashIdx + 1 >= component.length) return null
            val pkg = component.substring(0, slashIdx)
            if (!isValidPackageName(pkg)) return null
            return ForegroundActivityEvent.Resumed(userId = userId, packageName = pkg)
        }
        if (line.contains(TAG_WM_FOCUSED_ROOT_TASK)) {
            return ForegroundActivityEvent.FocusedTaskChanged
        }
        return null
    }

    private fun isValidPackageName(pkg: String): Boolean {
        if (pkg.isEmpty() || pkg.first() == '.' || pkg.last() == '.') return false
        var hasDot = false
        var previousWasDot = false
        for (ch in pkg) {
            when {
                ch == '.' -> {
                    if (previousWasDot) return false
                    hasDot = true
                    previousWasDot = true
                }
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' -> {
                    previousWasDot = false
                }
                else -> return false
            }
        }
        return hasDot
    }

    private fun parsePackage(lines: List<String>, fieldPriority: List<String>): String? =
        fieldPriority.firstNotNullOfOrNull { field ->
            lines.firstNotNullOfOrNull { line ->
                val tokenIdx = line.indexOf(field)
                if (tokenIdx >= 0) {
                    componentPattern.find(line.substring(tokenIdx + field.length))
                        ?.groupValues
                        ?.get(1)
                } else {
                    null
                }
            }
        }

    private val activityFieldPriority = listOf(
        "topResumedActivity=",
        "mResumedActivity:",
        "ResumedActivity:",
    )

    private val windowFieldPriority = listOf(
        "mCurrentFocus=",
        "mFocusedApp=",
    )
}
