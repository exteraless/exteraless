package app.exteraless.crash

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.annotation.RequiresApi
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.FileLog
import java.time.Instant

object NativeExitCollector {

    private const val PREFS_NAME = "crash_log"
    private const val KEY_LAST_EXIT = "last_exit_reason_ms"
    private const val ANR_TRACE_BYTES = 256 * 1024
    private const val MAX_LENGTH = 32 * 1024
    private const val ABORT_LINES = 3
    private const val ABORT_CHARS = 1000
    private const val OTHER_THREADS = 24
    private const val OTHER_FRAMES = 8
    private const val LOG_LINES = 150

    @JvmStatic
    fun collect(context: Context, alreadyHasJavaCrash: Boolean): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            collectInternal(context, alreadyHasJavaCrash)
        } catch (e: Throwable) {
            FileLog.e(e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectInternal(context: Context, alreadyHasJavaCrash: Boolean): String? {
        if (Application.getProcessName() != context.packageName) return null
        val exit = context.getSystemService(ActivityManager::class.java)
            ?.getHistoricalProcessExitReasons(null, 0, 0)
            ?.firstOrNull { it.processName == context.packageName }
            ?: return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong(KEY_LAST_EXIT, 0L)
        if (exit.timestamp <= lastSeen) return null
        prefs.edit().putLong(KEY_LAST_EXIT, exit.timestamp).apply()
        if (lastSeen == 0L || alreadyHasJavaCrash) return null
        val details = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> describeNativeCrash(exit)
            ApplicationExitInfo.REASON_ANR -> describeAnr(exit)
            else -> return null
        }
        val report = "exteraless ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_COMMIT_ID})\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "Exited ${Instant.ofEpochMilli(exit.timestamp)}, importance ${exit.importance}, pss ${exit.pss}K, rss ${exit.rss}K\n\n" +
            details
        return if (report.length > MAX_LENGTH) report.substring(0, MAX_LENGTH) else report
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun describeNativeCrash(exit: ApplicationExitInfo): String {
        val trace = exit.traceInputStream?.use { it.readBytes() }
            ?: return "NativeCrash: signal ${exit.status}, ${exit.description}\n"
        return try {
            formatTombstone(Proto(trace, 0, trace.size))
        } catch (e: Throwable) {
            "NativeCrash: signal ${exit.status}, ${exit.description}\n\n" +
                "unparsable tombstone ($e), base64:\n" + Base64.encodeToString(trace, Base64.NO_WRAP)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun describeAnr(exit: ApplicationExitInfo): String {
        val head = "ANR: ${exit.description}\n"
        val trace = exit.traceInputStream?.use { stream ->
            val buffer = ByteArray(ANR_TRACE_BYTES)
            var total = 0
            while (total < buffer.size) {
                val read = stream.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            String(buffer, 0, total, Charsets.UTF_8)
        } ?: return head
        return head + "\n" + trace
    }

    private fun StringBuilder.appendAbort(message: String) {
        val lines = message.lines()
        var head = lines.take(ABORT_LINES).joinToString("\n")
        val cut = head.length > ABORT_CHARS
        if (cut) head = head.substring(0, ABORT_CHARS)
        append("Abort message: '").append(head).append("'")
        if (cut || lines.size > ABORT_LINES) append(" ... (").append(message.length).append(" chars total)")
        append("\n")
    }

    private fun formatTombstone(t: Proto): String = buildString {
        val tid = t.getLong(6)
        val threads = t.getMessages(16).mapNotNull { it.getMessage(2) }
            .sortedBy { if (it.getLong(1) == tid) 0 else 1 }
        val signal = t.getMessage(10)
        if (signal != null) {
            append(signal.getString(2).ifEmpty { "NativeCrash" }).append(": signal ").append(signal.getLong(1))
            append(", code ").append(signal.getLong(3).toInt()).append(" (").append(signal.getString(4)).append(")")
            if (signal.getLong(8) != 0L) append(", fault addr 0x").append(java.lang.Long.toHexString(signal.getLong(9)))
            append("\n")
        } else {
            append("NativeCrash: no signal info\n")
        }
        append("pid: ").append(t.getLong(5)).append(", tid: ").append(tid)
        append("  >>> ").append(t.getStrings(9).joinToString(" ")).append(" <<<\n")
        t.getString(14).takeIf { it.isNotEmpty() }?.let { appendAbort(it) }
        t.getMessages(15).forEach { append("Cause: ").append(it.getString(1)).append("\n") }
        threads.take(1 + OTHER_THREADS).forEachIndexed { index, thread ->
            append("\n--- tid ").append(thread.getLong(1)).append(" \"").append(thread.getString(2)).append("\" ---\n")
            thread.getStrings(7).forEach { append("  NOTE: ").append(it).append("\n") }
            val frames = thread.getMessages(4)
            val shown = if (index == 0) frames else frames.take(OTHER_FRAMES)
            shown.forEachIndexed { i, frame ->
                append("  #").append(i.toString().padStart(2, '0'))
                append(" pc ").append(java.lang.Long.toHexString(frame.getLong(1)).padStart(16, '0'))
                append("  ").append(frame.getString(6))
                frame.getString(4).takeIf { it.isNotEmpty() }?.let { append(" (").append(it).append("+").append(frame.getLong(5)).append(")") }
                frame.getString(8).takeIf { it.isNotEmpty() }?.let { append(" (BuildId: ").append(it).append(")") }
                append("\n")
            }
            if (shown.size < frames.size) append("  ... ").append(frames.size - shown.size).append(" more frames\n")
        }
        if (threads.size > 1 + OTHER_THREADS) append("\n... ").append(threads.size - 1 - OTHER_THREADS).append(" more threads\n")
        for (buffer in t.getMessages(18)) {
            append("\n--- log ").append(buffer.getString(1)).append(" ---\n")
            for (log in buffer.getMessages(2).takeLast(LOG_LINES)) {
                append(log.getString(1)).append(" ").append(log.getLong(2)).append(" ").append(log.getLong(3)).append(" ")
                append("VDIWEF".getOrElse(log.getLong(4).toInt() - 2) { '?' }).append(" ")
                append(log.getString(5)).append(": ").append(log.getString(6)).append("\n")
            }
        }
    }

    private class Proto(private val buf: ByteArray, private val start: Int, private val end: Int) {
        private val fields: Map<Int, List<Any>> by lazy {
            val result = HashMap<Int, MutableList<Any>>()
            var pos = start
            fun readVarint(): Long {
                var value = 0L
                var shift = 0
                while (true) {
                    require(pos < end && shift < 64) { "bad varint" }
                    val b = buf[pos++].toInt()
                    value = value or ((b and 0x7f).toLong() shl shift)
                    if (b and 0x80 == 0) return value
                    shift += 7
                }
            }
            fun readFixed(size: Int): Long {
                require(end - pos >= size) { "truncated" }
                var value = 0L
                for (i in 0 until size) value = value or ((buf[pos + i].toLong() and 0xff) shl (8 * i))
                pos += size
                return value
            }
            while (pos < end) {
                val key = readVarint()
                val value: Any = when ((key and 7).toInt()) {
                    0 -> readVarint()
                    1 -> readFixed(8)
                    2 -> {
                        val len = readVarint()
                        require(len in 0..(end - pos).toLong()) { "truncated" }
                        Proto(buf, pos, pos + len.toInt()).also { pos += len.toInt() }
                    }
                    5 -> readFixed(4)
                    else -> throw IllegalArgumentException("wire type ${key and 7}")
                }
                result.getOrPut((key ushr 3).toInt()) { mutableListOf() }.add(value)
            }
            result
        }

        fun getLong(field: Int): Long = fields[field]?.firstOrNull() as? Long ?: 0L
        fun getMessages(field: Int): List<Proto> = fields[field].orEmpty().filterIsInstance<Proto>()
        fun getMessage(field: Int): Proto? = getMessages(field).firstOrNull()
        fun getStrings(field: Int): List<String> = getMessages(field).map { String(it.buf, it.start, it.end - it.start, Charsets.UTF_8) }
        fun getString(field: Int): String = getStrings(field).firstOrNull().orEmpty()
    }
}
