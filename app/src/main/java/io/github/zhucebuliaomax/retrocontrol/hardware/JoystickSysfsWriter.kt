package io.github.zhucebuliaomax.retrocontrol.hardware

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

internal interface JoystickCommandTransport {
    fun executeCompact(command: String): Boolean
    fun close()
}

internal class ResilientJoystickWriter(
    private val persistentFactory: () -> JoystickCommandTransport?,
    private val fallbackExecutor: (String) -> Boolean,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val reconnectCooldownMs: Long = DEFAULT_RECONNECT_COOLDOWN_MS,
) {
    private var transport: JoystickCommandTransport? = null
    private var hasFailed: Boolean = false
    private var lastFailureAtMs: Long = 0L

    @Synchronized
    fun write(compactCommand: String, fallbackScript: String): Boolean =
        write(compactCommand) { fallbackScript }

    @Synchronized
    fun write(compactCommand: String, fallbackScriptProvider: () -> String): Boolean {
        if (compactCommand.isEmpty()) return true
        if (tryPersistentLocked(compactCommand)) return true
        val fallbackScript = fallbackScriptProvider()
        if (fallbackScript.isEmpty()) return true
        return try {
            fallbackExecutor(fallbackScript)
        } catch (_: Throwable) {
            false
        }
    }

    @Synchronized
    fun close() {
        closeTransportLocked()
        hasFailed = false
    }

    private fun tryPersistentLocked(compactCommand: String): Boolean {
        var active = transport
        if (active == null) {
            val now = clockMs()
            val elapsed = now - lastFailureAtMs
            if (hasFailed && elapsed >= 0L && elapsed < reconnectCooldownMs) {
                return false
            }
            active = try {
                persistentFactory()
            } catch (_: Throwable) {
                null
            }
            if (active == null) {
                hasFailed = true
                lastFailureAtMs = now
                return false
            }
            transport = active
        }
        val ok = try {
            active.executeCompact(compactCommand)
        } catch (_: Throwable) {
            false
        }
        if (ok) {
            hasFailed = false
            return true
        }
        closeTransportLocked()
        hasFailed = true
        lastFailureAtMs = clockMs()
        return false
    }

    private fun closeTransportLocked() {
        val active = transport
        transport = null
        if (active != null) {
            try {
                active.close()
            } catch (_: Throwable) {
                // Best-effort cleanup of broken transport.
            }
        }
    }

    companion object {
        const val DEFAULT_RECONNECT_COOLDOWN_MS: Long = 5_000L
    }
}

internal class PersistentSuJoystickTransport private constructor(
    private val process: Process,
    private val writer: BufferedWriter,
    private val reader: BufferedReader,
) : JoystickCommandTransport {
    private var closed: Boolean = false

    override fun executeCompact(command: String): Boolean {
        if (closed) return false
        if (command.isEmpty()) return true
        if (command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) return false
        return try {
            writer.write(command)
            writer.write("\n")
            writer.flush()
            reader.readLine() == "1"
        } catch (_: IOException) {
            false
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            writer.write("EXIT\n")
            writer.flush()
        } catch (_: Throwable) {
            // Ignore write errors during shutdown.
        }
        try {
            writer.close()
        } catch (_: Throwable) {
            // Ignore close errors.
        }
        try {
            reader.close()
        } catch (_: Throwable) {
            // Ignore close errors.
        }
        try {
            process.destroy()
        } catch (_: Throwable) {
            // Ignore destroy errors.
        }
    }

    companion object {
        private const val READY_TOKEN = "READY"
        private const val MAX_HANDSHAKE_LINES = 8

        internal fun buildInitScript(
            paths: List<String> = JoystickRgbController.ledPaths,
        ): String = buildString(1024) {
            append("set -f\n")
            append("exec 2>/dev/null\n")
            for (i in paths.indices) {
                append('c').append(i).append('=').append(paths[i]).append("/multi_intensity\n")
            }
            for (i in paths.indices) {
                append('b').append(i).append('=').append(paths[i]).append("/brightness\n")
            }
            append("eval_c() {\n")
            append("case \"\$1\" in\n")
            for (i in paths.indices) {
                append(i).append(") print -r -- \"\$2 \$3 \$4\" > \"\$c").append(i).append("\" ;;\n")
            }
            append("*) return 1 ;;\n")
            append("esac\n")
            append("}\n")
            append("eval_b() {\n")
            append("case \"\$1\" in\n")
            for (i in paths.indices) {
                append(i).append(") print -r -- \"\$2\" > \"\$b").append(i).append("\" ;;\n")
            }
            append("*) return 1 ;;\n")
            append("esac\n")
            append("}\n")
            append("run_loop() {\n")
            append("print -r -- ").append(READY_TOKEN).append('\n')
            append("while IFS= read -r line; do\n")
            append("[ \"\$line\" = \"EXIT\" ] && break\n")
            append("ok=1\n")
            append("IFS=';'\n")
            append("for cmd in \$line; do\n")
            append("[ -z \"\$cmd\" ] && continue\n")
            append("IFS=' '\n")
            append("set -- \$cmd\n")
            append("if [ \"\$1\" = \"c\" ] && [ \"\$#\" -eq 5 ]; then eval_c \"\$2\" \"\$3\" \"\$4\" \"\$5\" || ok=0\n")
            append("elif [ \"\$1\" = \"b\" ] && [ \"\$#\" -eq 3 ]; then eval_b \"\$2\" \"\$3\" || ok=0\n")
            append("else ok=0; fi\n")
            append("done\n")
            append("IFS=' '\n")
            append("print -r -- \"\$ok\"\n")
            append("done\n")
            append("}\n")
            append("run_loop; exit 0\n")
        }

        fun open(): PersistentSuJoystickTransport? {
            var process: Process? = null
            var writer: BufferedWriter? = null
            var reader: BufferedReader? = null
            return try {
                process = ProcessBuilder("su")
                    .redirectErrorStream(true)
                    .start()
                writer = BufferedWriter(
                    OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8),
                )
                reader = BufferedReader(
                    InputStreamReader(process.inputStream, StandardCharsets.UTF_8),
                )
                writer.write(buildInitScript())
                writer.flush()
                var ready = false
                for (attempt in 0 until MAX_HANDSHAKE_LINES) {
                    val line = reader.readLine() ?: break
                    if (line == READY_TOKEN) {
                        ready = true
                        break
                    }
                }
                if (!ready) {
                    closeQuietly(writer, reader, process)
                    null
                } else {
                    PersistentSuJoystickTransport(process, writer, reader)
                }
            } catch (_: Throwable) {
                closeQuietly(writer, reader, process)
                null
            }
        }

        private fun closeQuietly(
            writer: BufferedWriter?,
            reader: BufferedReader?,
            process: Process?,
        ) {
            try {
                writer?.close()
            } catch (_: Throwable) {
            }
            try {
                reader?.close()
            } catch (_: Throwable) {
            }
            try {
                process?.destroy()
            } catch (_: Throwable) {
            }
        }
    }
}
