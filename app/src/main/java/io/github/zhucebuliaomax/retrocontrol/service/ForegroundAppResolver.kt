package io.github.zhucebuliaomax.retrocontrol.service

import com.topjohnwu.superuser.Shell

/** Reads Android's resumed activity through the already-required root shell. */
object ForegroundAppResolver {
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
