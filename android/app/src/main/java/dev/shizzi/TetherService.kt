package dev.shizzi

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import com.v2ray.ang.BuildConfig
import kotlin.system.exitProcess

class TetherService : ITetherService.Stub {

    private val context: Context

    private val shellContext: Context by lazy { asShellContext(context) }
    private val session: TetherSession by lazy { TetherSession(shellContext) }
    private val teardown: SessionTeardown by lazy { SessionTeardown(shellContext) }
    private val compatibility: CompatibilityCheck by lazy { CompatibilityCheck(shellContext) }
    private val succession: HelperSuccession by lazy { HelperSuccession() }

    @Suppress("unused")
    constructor() : this(acquireSystemContext())

    constructor(context: Context) {
        this.context = context
        liveInstance = this
    }

    override fun getContractVersion(): Int = CONTRACT_VERSION

    /**
     * Shizuku stops a user service only by asking it to exit, when the app
     * unbinds it or a newer version replaces it. A session still running here
     * would otherwise be left with nothing controlling it.
     */
    override fun destroy() {
        Log.i(TAG, "destroy: helper replaced or unbound, exiting")
        if (session.isActive) runCatching { session.stop() }
            .onFailure { failure -> Log.e(TAG, "destroy: session teardown failed", failure) }
        exitProcess(0)
    }

    override fun start(
        logging: Boolean,
        vpnMode: String?,
        wiredTethering: String?,
        isWifiHotspotOn: Boolean,
        dnsServers: String?,
    ): String {
        SessionLog.setEnabled(logging)
        return runCatching {
            succession.retirePredecessors()
            session.start(
                parseVpnMode(vpnMode),
                SharingSetup(parseWiredTethering(wiredTethering), isWifiHotspotOn),
                customDnsServers(dnsServers.orEmpty()),
            )
        }
            .getOrElse { failure -> sessionError("start", failure) }
    }

    override fun stop(): String {
        return runCatching { session.stop() }
            .getOrElse { failure -> sessionError("stop", failure) }
    }

    /** Null once released; otherwise what is still up. */
    override fun releaseOrphanedDownstream(types: Array<String>?): String? =
        runCatching {
            val orphaned = types.orEmpty().map(TetheringType::valueOf)
            val problem = teardown.releaseDownstream(orphaned)
            teardown.releaseUpstreamSelection(null)
            problem
        }.getOrElse { failure ->
            "releaseOrphanedDownstream: ${failure.javaClass.simpleName}: ${failure.message}"
        }

    override fun getStatus(): String =
        runCatching { session.status() }
            .getOrElse { failure -> sessionError("getStatus", failure) }

    override fun setLogging(enabled: Boolean) {
        SessionLog.setEnabled(enabled)
    }

    override fun checkCompatibility(): String =
        runCatching { compatibility.run().toJson() }
            .getOrElse { failure -> errorReport("checkCompatibility", failure) }

    override fun clearLog() {
        runCatching { SessionLog.clear() }
            .onFailure { failure -> Log.w(TAG, "clearLog: ${failure.message}") }
    }

    private fun sessionError(operation: String, failure: Throwable): String {
        Log.e(TAG, "$operation failed", failure)
        return org.json.JSONObject().apply {
            put("state", SessionState.ERROR.name)
            put("detail", "$operation: ${failure.javaClass.simpleName}: ${failure.message}")
        }.toString()
    }

    private fun errorReport(operation: String, failure: Throwable): String {
        Log.e(TAG, "$operation failed", failure)
        return org.json.JSONObject().apply {
            put("verdict", "ERROR")
            put("operation", operation)
            put("error", "${failure.javaClass.name}: ${failure.message}")
            put("stackTrace", failure.stackTraceToString().take(STACK_TRACE_CHARS))
        }.toString(2)
    }

    companion object {

        const val CONTRACT_VERSION = BuildConfig.VERSION_CODE

        @Suppress("unused")
        @JvmStatic
        private var liveInstance: TetherService? = null

        private const val TAG = "TetherService"
        private const val STACK_TRACE_CHARS = 4000

        private const val SHELL_PACKAGE = "com.android.shell"

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
        private fun acquireSystemContext(): Context {
            val activityThread = Class.forName("android.app.ActivityThread")
            val systemMain = activityThread.getMethod("systemMain").invoke(null)
            return activityThread.getMethod("getSystemContext").invoke(systemMain) as Context
        }

        private fun asShellContext(context: Context): Context {
            val rebased = runCatching { context.createPackageContext(SHELL_PACKAGE, 0) }
                .getOrElse { failure ->
                    throw IllegalStateException(
                        "asShellContext: could not rebase context (package=" +
                            "${context.packageName}) onto $SHELL_PACKAGE",
                        failure,
                    )
                }
            forceOpPackageName(rebased)
            return rebased
        }

        private fun forceOpPackageName(context: Context) {
            runCatching {
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                        rebaseAttributionSource(context)

                    else -> rebaseOpPackageName(context)
                }
            }.getOrElse { failure ->
                throw IllegalStateException(
                    "forceOpPackageName: could not attribute context to $SHELL_PACKAGE",
                    failure,
                )
            }
        }

        private fun rebaseAttributionSource(context: Context) {
            val field = context.javaClass.getDeclaredField("mAttributionSource")
            field.isAccessible = true

            val current = field.get(context) ?: error("mAttributionSource was null")
            val rebased = current.javaClass
                .getMethod("withPackageName", String::class.java)
                .invoke(current, SHELL_PACKAGE)

            field.set(context, rebased)
        }

        private fun rebaseOpPackageName(context: Context) {
            val field = context.javaClass.getDeclaredField("mOpPackageName")
            field.isAccessible = true
            field.set(context, SHELL_PACKAGE)
        }
    }
}
