package com.erikraft.tool.network.ethdos

import android.content.Context
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Sends frames through a small root helper bound to one interface.
 *
 * Android apps cannot open `AF_PACKET` sockets in their own process, so the frame bytes are
 * streamed to an executable that holds `CAP_NET_RAW`. The helper is looked up in the app's
 * native library directory first, then in the two conventional user-installed locations. If
 * none exists, [start] throws with the exact paths it tried — nothing is silently skipped.
 */
class RootPacketSink(
    private val context: Context,
    private val iface: String,
) : FrameSink {
    private var process: Process? = null
    private var output: DataOutputStream? = null
    private var stderrDrain: Thread? = null

    @Volatile
    var lastHelperError: String? = null
        private set

    override val description: String = "raw AF_PACKET on $iface"

    override fun send(frame: ByteArray) {
        val stream = output ?: throw IOException("Helper is not running.")
        synchronized(stream) {
            stream.writeInt(frame.size)
            stream.write(frame)
            stream.flush()
        }
    }

    fun start() {
        check(process == null) { "Sink already started." }
        val helper = helperPath(context)
            ?: throw IOException(
                "No ethdos helper found. Looked in: ${candidatePaths(context).joinToString()}",
            )
        val builder = ProcessBuilder("su", "-c", "${helper.absolutePath} --iface $iface")
            .redirectErrorStream(false)
        val started = try {
            builder.start()
        } catch (error: IOException) {
            throw IOException("Could not start su: ${error.message}", error)
        }
        process = started
        output = DataOutputStream(started.outputStream.buffered())
        stderrDrain = Thread({ drain(started.errorStream) }, "ethdos-helper-stderr").apply {
            isDaemon = true
            start()
        }
        // `su` can take a moment to fail; give it 150 ms to die before the first frame.
        Thread.sleep(150)
        if (!started.isAlive) {
            val exit = started.exitValue()
            output = null
            process = null
            throw IOException("Helper exited immediately (code $exit). ${lastHelperError.orEmpty()}".trim())
        }
    }

    override fun close() {
        val stream = output
        output = null
        runCatching { stream?.close() }
        val running = process
        process = null
        if (running != null) {
            runCatching {
                if (!running.waitFor(2, TimeUnit.SECONDS)) running.destroyForcibly()
            }
        }
        stderrDrain?.interrupt()
        stderrDrain = null
    }

    private fun drain(stream: InputStream) {
        stream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.isNotBlank()) lastHelperError = line
            }
        }
    }

    companion object {
        private const val PACKAGED_HELPER = "libethdos.so"

        fun candidatePaths(context: Context): List<File> = listOf(
            File(context.applicationInfo.nativeLibraryDir, PACKAGED_HELPER),
            File("/data/local/tmp/ethdos"),
            File("/data/data/com.termux/files/usr/bin/ethdos"),
        )

        fun helperPath(context: Context): File? =
            candidatePaths(context).firstOrNull { it.isFile && it.canExecute() }

        /** Runs `su -c id` on a worker thread. Callers must not invoke this from the main thread. */
        fun isRootAvailable(): Boolean = runCatching {
            val probe = ProcessBuilder("su", "-c", "id").start()
            val finished = probe.waitFor(3, TimeUnit.SECONDS)
            if (!finished) probe.destroyForcibly()
            finished && probe.exitValue() == 0
        }.getOrDefault(false)
    }
}
