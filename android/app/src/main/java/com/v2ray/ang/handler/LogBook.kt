package com.v2ray.ang.handler

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.service.CoreProxyOnlyService
import com.v2ray.ang.service.CoreRootService
import com.v2ray.ang.service.CoreVpnService
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What went wrong, in words a user understands, and what to do about it. The first match counts. */
enum class LogCause(@StringRes val title: Int, @StringRes val fix: Int, pattern: String) {
    Crash(R.string.log_crash, R.string.log_crash_fix, "FATAL EXCEPTION|Fatal signal|^panic:|fatal error:"),
    Busy(R.string.log_busy, R.string.log_busy_fix, "address already in use|EADDRINUSE"),
    Files(R.string.log_files, R.string.log_files_fix, "geosite|geoip|\\.dat\\b"),
    Config(R.string.log_config, R.string.log_config_fix, "failed to (load|parse|build|get v2ray) config|failed to decode server|No server selected|invalid config|core failed to start"),
    VpnRefused(R.string.log_vpn, R.string.log_vpn_fix, "failed to establish|establish(ing)? (the )?vpn|VPN permission|not prepared"),
    Root(R.string.log_root, R.string.log_root_fix, "\\bsu\\b.*(denied|not found|fail)|iptables|ip6tables|root (access|permission)"),
    Shizuku(R.string.log_shizuku, R.string.log_shizuku_fix, "shizuku|tether"),
    Account(R.string.log_account, R.string.log_account_fix, "invalid (request )?user|user do(es)? not exist|not found in users|authentication failed|proxy auth"),
    Offline(R.string.log_offline, R.string.log_offline_fix, "network is unreachable|no route to host|ENETUNREACH|EHOSTUNREACH|connection abort"),
    Name(R.string.log_name, R.string.log_name_fix, "no such host|unable to resolve host|UnknownHost|failed to resolve|lookup .*(fail|no |server misbehaving)"),
    Refused(R.string.log_refused, R.string.log_refused_fix, "connection refused|ECONNREFUSED|actively refused"),
    Timeout(R.string.log_timeout, R.string.log_timeout_fix, "timeout|timed out|deadline exceeded"),
    Certificate(R.string.log_certificate, R.string.log_certificate_fix, "x509|certificate|tls: |handshake fail|REALITY"),
    Address(R.string.log_address, R.string.log_address_fix, "bad handshake|unexpected (http )?(response )?status|unexpected response|failed to dial websocket|server gave HTTP response"),
    Cut(R.string.log_cut, R.string.log_cut_fix, "connection reset|ECONNRESET|broken pipe|unexpected EOF|EOF$|closed pipe|use of closed"),
    Memory(R.string.log_memory, R.string.log_memory_fix, "OutOfMemory|cannot allocate memory|too many open files"),
    Unknown(R.string.log_unknown, R.string.log_unknown_fix, "");

    private val regex = Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    companion object {
        fun of(text: String) = entries.first { it.regex.containsMatchIn(text) }
    }
}

/** One message of the log with the lines that belong to it, such as a stack trace. */
data class LogMessage(val time: String, val tag: String, val text: String, val isError: Boolean, val raw: String)

/** Messages that say the same, newest first. [cause] is null when they report nothing wrong. */
data class LogGroup(val key: String, val cause: LogCause?, val messages: List<LogMessage>) {
    val last get() = messages.first()
}

/**
 * Reads the app's part of the system log. Errors are also kept in a file, because the system soon drops
 * old lines, and a connection that failed overnight has to be explainable in the morning.
 */
object LogBook {
    private const val MAX_FILE = 256 * 1024
    private const val COLLECT_EVERY_MS = 60_000L

    private val HEADER = Regex("""^((?:\d{4}-)?\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) ([VDIWEF])/(.*?)\s*\(\s*\d+\): ?(.*)$""")
    private val GO_LEVEL = Regex("""\[(Debug|Info|Warning|Error)]""")
    private val GO_DATE = Regex("""^\d{4}/\d\d/\d\d \d\d:\d\d:\d\d(\.\d+)? """)
    private val TROUBLE = Regex("fail|error|refused|timeout|timed out|reset|denied|rejected|unreachable|EOF|invalid", RegexOption.IGNORE_CASE)
    /** The core announces what later versions will drop. Nothing is wrong. */
    private val NOTICE = Regex("is deprecated|going to be removed|will be removed", RegexOption.IGNORE_CASE)
    private val THROWN = Regex("""^(?:[A-Za-z_]\w*\.)+[\w$]+(?:: .*)?$""")
    private val CHANGING = Regex("""\[?[0-9a-fA-F]{0,4}(?::[0-9a-fA-F]{0,4}){3,}]?|\b[\w-]+(?:\.[\w-]+)+\b|0x[0-9a-fA-F]+|\d+""")

    /** Whoever has the UUID or the link has the plan, and people send their log to others. */
    private val SECRET = Regex("""\b([0-9a-fA-F]{8})-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b|(/sub/)[\w-]{8,}""")

    @Volatile
    private var collectedAt = 0L

    private fun file(context: Context) = File(context.filesDir, "errors.log")

    /** Holds when the first connection since the app was opened began. Only what came later is shown. */
    private fun since(context: Context) = File(context.filesDir, "log-since")

    @Volatile
    private var opened = false

    /** The log starts empty with the app, unless a connection is running. Only the first call in a process counts. */
    @Synchronized
    fun open(context: Context) {
        if (opened) return
        opened = true
        if (isConnected(context)) return
        since(context).delete()
        runCatching { clear(context) }
    }

    /** Call it when a connection starts. */
    fun begin(context: Context) {
        val file = since(context)
        if (!file.exists()) runCatching { file.writeText(SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())) }
    }

    // The service lives in another process. For the app's own services this still answers.
    @Suppress("DEPRECATION")
    private fun isConnected(context: Context) = context.getSystemService(ActivityManager::class.java)
        .getRunningServices(Int.MAX_VALUE)
        .any { it.service.className in setOf(CoreVpnService::class.java.name, CoreProxyOnlyService::class.java.name, CoreRootService::class.java.name) }

    /** The raw lines of the system log, oldest first. */
    @Throws(IOException::class)
    fun readSystem(): List<String> =
        logcat("-d", "-v", "time", "-v", "year", "-s", "GoLog,${AppConfig.ANG_PACKAGE},AndroidRuntime")

    /** Saves the errors since the last time. Cheap to call often: it does nothing within a minute. */
    fun collect(context: Context, now: Boolean = false) {
        val time = SystemClock.elapsedRealtime()
        if (!now && collectedAt != 0L && time - collectedAt < COLLECT_EVERY_MS) return
        collectedAt = time
        // Logging a failure here would only make the next one.
        runCatching { save(file(context), parse(readSystem())) }
    }

    /** Everything there is to show, newest first: the saved errors and what the system still has. */
    fun read(context: Context): List<LogMessage> {
        open(context)
        val since = since(context).takeIf { it.exists() }?.readText() ?: return emptyList()
        val system = parse(readSystem())
        runCatching { save(file(context), system) }
        return merge(parse(saved(context)), system).filter { it.time >= since }
    }

    fun clear(context: Context) {
        logcat("-c")
        file(context).delete()
    }

    private fun saved(context: Context): List<String> = file(context).takeIf { it.exists() }?.readLines().orEmpty()

    internal fun merge(saved: List<LogMessage>, system: List<LogMessage>): List<LogMessage> {
        val known = system.mapTo(HashSet()) { it.raw }
        return (saved.filter { it.raw !in known } + system).sortedBy { it.time }.asReversed()
    }

    /** Appends the errors newer than the last saved one. The app and its service may do so at the same time. */
    internal fun save(file: File, messages: List<LogMessage>) {
        val errors = messages.filter { it.isError }
        if (errors.isEmpty()) return
        RandomAccessFile(file, "rw").use { out ->
            out.channel.lock().use {
                val old = ByteArray(out.length().toInt()).also(out::readFully).toString(Charsets.UTF_8)
                val before = parse(old.lines())
                val last = before.maxOfOrNull { it.time }.orEmpty()
                val known = before.mapTo(HashSet()) { it.raw }
                val new = errors.filter { it.time >= last && it.raw !in known }
                if (new.isEmpty()) return
                var text = old + new.joinToString("") { it.raw + "\n" }
                if (text.length > MAX_FILE) text = text.takeLast(MAX_FILE / 2).substringAfter('\n')
                out.setLength(0)
                out.write(text.toByteArray())
            }
        }
    }

    /** Puts the lines of one message together. Lines before the first header are left out. */
    fun parse(lines: List<String>): List<LogMessage> {
        val messages = ArrayList<LogMessage>()
        for (whole in lines) {
            val line = SECRET.replace(whole, "$1$2…")
            val match = HEADER.find(line) ?: continue
            val (time, level, tag, body) = match.destructured
            val before = messages.lastOrNull()
            val continues = before != null && before.tag == tag &&
                (body.startsWith("\tat ") || body.startsWith("    at ") || body.startsWith("Caused by: ") || body.startsWith("\t...") ||
                    before.isError && before.time.take(19) == time.take(19) && THROWN.matches(body) ||
                    tag == "AndroidRuntime" && before.time.take(19) == time.take(19))
            if (continues) {
                messages[messages.lastIndex] = before.copy(text = "${before.text}\n$body", raw = "${before.raw}\n$line")
                continue
            }
            val goLevel = if (tag == "GoLog") GO_LEVEL.find(body)?.groupValues?.get(1) else null
            val isError = when (goLevel ?: level) {
                "E", "F", "Error" -> true
                // Sites and apps end single connections all the time, and the core warns of each.
                // System.err was still kept by the first builds; the phone's own theme writes there.
                "W", "Warning" -> tag != "System.err" && TROUBLE.containsMatchIn(body) && !NOTICE.containsMatchIn(body) &&
                    !(tag == "GoLog" && LogCause.of(body) == LogCause.Cut)
                else -> tag == "GoLog" && goLevel == null && TROUBLE.containsMatchIn(body) && " accepted " !in body
            }
            messages += LogMessage(time, tag, body.replace(GO_DATE, ""), isError, line)
        }
        return messages
    }

    /** Errors first, then the usual lines, each kind with the newest on top. [messages] are newest first. */
    fun group(messages: List<LogMessage>): List<LogGroup> {
        val (errors, normal) = messages.partition { it.isError }
        fun shape(text: String) = text.lineSequence().first().replace(CHANGING, "#").take(200)
        return errors.groupBy { LogCause.of(it.text).let { cause -> if (cause == LogCause.Unknown) "e:" + shape(it.text) else "e:$cause" } }
            .map { (key, list) -> LogGroup(key, LogCause.of(list.first().text), list) } +
            normal.groupBy { "n:" + it.tag + shape(it.text) }.map { (key, list) -> LogGroup(key, null, list) }
    }

    /** The text file for support: what is wrong first, then every line. */
    fun export(context: Context, messages: List<LogMessage>): String = buildString {
        appendLine("Neko v2ray ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine()
        val errors = group(messages).filter { it.cause != null }
        appendLine("=== ${context.getString(R.string.log_errors, errors.size)} ===")
        errors.forEach { group ->
            appendLine()
            appendLine("[×${group.messages.size}] ${context.getString(group.cause!!.title)} (${group.last.time})")
            appendLine("  → ${context.getString(group.cause.fix)}")
            appendLine("  ${group.last.text.lineSequence().first()}")
        }
        appendLine()
        appendLine("=== ${context.getString(R.string.log_all, messages.size)} ===")
        messages.asReversed().forEach { appendLine(it.raw) }
    }

    @Throws(IOException::class)
    private fun logcat(vararg args: String): List<String> {
        val process = ProcessBuilder("logcat", *args).redirectErrorStream(true).start()
        try {
            val output = process.inputStream.bufferedReader().use { it.readLines() }
            val status = process.waitFor()
            if (status != 0) throw IOException("logcat exited with status $status")
            return output
        } finally {
            process.destroy()
        }
    }
}
