package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.appmetrica.analytics.coreutils.internal.AndroidUtils
import io.appmetrica.analytics.coreutils.internal.services.SafePackageManager
import io.appmetrica.analytics.impl.referrer.common.ReferrerInfo
import io.appmetrica.analytics.impl.referrer.service.ReferrerListener
import io.appmetrica.analytics.impl.referrer.service.ReferrerResult
import io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
import io.appmetrica.analytics.impl.utils.executors.NamedThreadFactory
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Binder client for Xiaomi install referrer service.
 *
 * Tries [XiaomiReferrerPackages.orderedCandidates] until a host answers over IPC
 * (bind + `referrerBundle`). Next candidate only on bind/resolve/IPC failures
 * (including attempt timeout).
 * An empty/null `install_referrer` after a successful call is a terminal store answer
 * (organic / no campaign), same as GP/HMS/RuStore — do not try the next host
 * (avoids false attribution on dual-host devices).
 *
 * Candidate walk and result delivery run on a dedicated worker executor so
 * PackageManager / bindService / listener callbacks stay off the main thread
 * after timeout and bind lifecycle callbacks.
 *
 * Uses Intent action [XiaomiReferrerPackages.SERVICE_ACTION] with [IGetAppsReferrerService]
 * and the original Xiaomi DESCRIPTOR to avoid enforceInterface() failures.
 */
internal class XiaomiReferrerService(
    private val context: Context,
    private val packageManager: SafePackageManager = SafePackageManager(),
    private val installerPackageName: String? = null,
    private val attemptTimeoutMs: Long = DEFAULT_ATTEMPT_TIMEOUT_MS,
    private val timeoutHandler: Handler = Handler(Looper.getMainLooper()),
    private val walkExecutorFactory: () -> ExecutorService = ::defaultWalkExecutor,
    private val ipcExecutorFactory: (String) -> ExecutorService = ::defaultIpcExecutor,
) {

    private val tag = "[XiaomiReferrerService]"

    fun requestReferrer(listener: ReferrerListener) {
        val candidates = XiaomiReferrerPackages.orderedCandidates(installerPackageName)
        val walkExecutor = walkExecutorFactory()
        Fetch(listener, candidates, walkExecutor).start()
    }

    private inner class Fetch(
        private val listener: ReferrerListener,
        private val candidates: List<String>,
        private val walkExecutor: ExecutorService,
    ) {
        private val finished = AtomicBoolean(false)
        private var candidateIndex = 0

        fun start() {
            walkExecutor.execute { walk() }
        }

        private fun walk() {
            while (candidateIndex < candidates.size) {
                if (finished.get()) {
                    return
                }
                val packageName = candidates[candidateIndex++]
                if (tryCandidate(packageName)) {
                    return
                }
            }
            if (finished.get()) {
                return
            }
            val message = "No Xiaomi referrer available (tried ${candidates.joinToString()})"
            DebugLogger.info(tag, message)
            deliver(ReferrerResult.Failure(message))
        }

        private fun tryCandidate(packageName: String): Boolean {
            val versionCode = getPackageVersionCode(packageName)
            if (versionCode == null) {
                DebugLogger.info(tag, "Package $packageName is not installed")
                return false
            }

            val minVersionCode = XiaomiReferrerPackages.minVersionCode(packageName)
            if (minVersionCode != null && versionCode < minVersionCode) {
                DebugLogger.info(
                    tag,
                    "Package $packageName versionCode $versionCode is below required $minVersionCode",
                )
                return false
            }

            val component = findReferrerComponent(packageName)
            if (component == null) {
                DebugLogger.info(tag, "Xiaomi referrer service component not found for $packageName")
                return false
            }
            return bind(packageName, component)
        }

        private fun bind(packageName: String, component: ComponentName): Boolean {
            val intent = Intent(XiaomiReferrerPackages.SERVICE_ACTION).apply {
                setComponent(component)
            }
            val connection = Connection(packageName)
            val bound = try {
                context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            } catch (e: Throwable) {
                DebugLogger.warning(
                    tag,
                    "Failed to bind Xiaomi referrer service for $packageName: ${e.message}",
                )
                connection.releaseWithoutRetry()
                return false
            }
            if (!bound) {
                DebugLogger.warning(
                    tag,
                    "bindService returned false for Xiaomi referrer service: $component",
                )
                connection.releaseWithoutRetry()
                return false
            }
            connection.scheduleAttemptTimeout()
            return true
        }

        private fun deliver(result: ReferrerResult) {
            if (!finished.compareAndSet(false, true)) {
                return
            }
            try {
                listener.onResult(result)
            } finally {
                shutdownWalkExecutor()
            }
        }

        private fun shutdownWalkExecutor() {
            try {
                walkExecutor.shutdownNow()
            } catch (e: Throwable) {
                DebugLogger.error(tag, e, "Failed to shut down Xiaomi walk executor")
            }
        }

        private inner class Connection(
            private val packageName: String,
        ) : ServiceConnection {

            private val done = AtomicBoolean()
            private val ipcExecutor = ipcExecutorFactory(packageName)
            private val timeoutRunnable = Runnable {
                failAndTryNext(
                    "Xiaomi referrer attempt timed out for $packageName after ${attemptTimeoutMs}ms",
                )
            }

            fun scheduleAttemptTimeout() {
                // bindService may deliver onServiceConnected synchronously before we schedule.
                if (done.get() || finished.get()) {
                    return
                }
                timeoutHandler.postDelayed(timeoutRunnable, attemptTimeoutMs)
                if (done.get() || finished.get()) {
                    cancelTimeout()
                }
            }

            fun releaseWithoutRetry() {
                releaseResources()
            }

            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                DebugLogger.info(tag, "Service connected for $packageName: $name")
                if (done.get() || finished.get()) {
                    return
                }
                try {
                    val service = IGetAppsReferrerService.Stub.asInterface(binder)
                    if (service == null) {
                        failAndTryNext("Xiaomi referrer binder is null for $packageName")
                        return
                    }
                    ipcExecutor.execute {
                        if (done.get() || finished.get()) {
                            return@execute
                        }
                        try {
                            val request = Bundle().apply {
                                putString(KEY_PACKAGE_NAME, context.packageName)
                            }
                            // Successful IPC: empty/null referrer is terminal (do not try next host).
                            answer(parseBundle(service.referrerBundle(request)))
                        } catch (e: Throwable) {
                            failAndTryNext(
                                "Failed to get referrer from Xiaomi service for $packageName: ${e.message}",
                            )
                        }
                    }
                } catch (e: Throwable) {
                    failAndTryNext(
                        "Failed to get referrer from Xiaomi service for $packageName: ${e.message}",
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                DebugLogger.warning(tag, "Service disconnected unexpectedly for $packageName: $name")
            }

            override fun onBindingDied(name: ComponentName?) {
                failAndTryNext("Xiaomi referrer service binding died for $packageName: $name")
            }

            override fun onNullBinding(name: ComponentName?) {
                failAndTryNext(
                    "Xiaomi referrer service returned null binding for $packageName: $name",
                )
            }

            private fun answer(result: ReferrerResult) {
                if (!finishAttempt()) {
                    return
                }
                walkExecutor.execute { deliver(result) }
            }

            private fun failAndTryNext(message: String) {
                if (!finishAttempt()) {
                    return
                }
                DebugLogger.warning(tag, "$message; trying next candidate")
                walkExecutor.execute { walk() }
            }

            private fun finishAttempt(): Boolean {
                if (!done.compareAndSet(false, true)) {
                    return false
                }
                releaseResources()
                return true
            }

            private fun releaseResources() {
                cancelTimeout()
                unbindSafely(this)
                shutdownIpcExecutor()
            }

            private fun cancelTimeout() {
                timeoutHandler.removeCallbacks(timeoutRunnable)
            }

            private fun shutdownIpcExecutor() {
                try {
                    ipcExecutor.shutdownNow()
                } catch (e: Throwable) {
                    DebugLogger.error(
                        tag,
                        e,
                        "Failed to shut down Xiaomi IPC executor for $packageName",
                    )
                }
            }
        }
    }

    private fun parseBundle(response: Bundle?): ReferrerResult {
        DebugLogger.info(tag, "Xiaomi return referrer bundle: $response")
        if (response == null) {
            return ReferrerResult.Failure("Xiaomi referrerBundle returned null")
        }
        return try {
            val installReferrer = response.getString(KEY_INSTALL_REFERRER)
            if (installReferrer.isNullOrBlank()) {
                return ReferrerResult.Failure("Xiaomi install_referrer is empty")
            }
            // Xiaomi provides timestamps in seconds already (unlike RuStore milliseconds).
            val referrerClickTimestampSeconds = response.getLong(KEY_REFERRER_CLICK_TIMESTAMP_SECONDS)
            val installBeginTimestampSeconds = response.getLong(KEY_INSTALL_BEGIN_TIMESTAMP_SECONDS)
            ReferrerResult.Success(
                ReferrerInfo(
                    installReferrer,
                    referrerClickTimestampSeconds,
                    installBeginTimestampSeconds,
                    ReferrerInfo.Source.XIAOMI,
                )
            )
        } catch (e: Throwable) {
            val message = "Failed to parse Xiaomi referrer bundle"
            DebugLogger.warning(tag, "$message: ${e.message}")
            ReferrerResult.Failure(message, e)
        }
    }

    private fun getPackageVersionCode(packageName: String): Long? {
        val packageInfo = packageManager.getPackageInfo(context, packageName) ?: return null
        return packageInfoVersionCode(packageInfo)
    }

    private fun findReferrerComponent(packageName: String): ComponentName? {
        return try {
            val intent = Intent(XiaomiReferrerPackages.SERVICE_ACTION).apply {
                `package` = packageName
            }
            val services = context.packageManager.queryIntentServices(intent, 0)
            if (services.isEmpty()) {
                DebugLogger.info(
                    tag,
                    "No Xiaomi service found for $packageName action ${XiaomiReferrerPackages.SERVICE_ACTION}",
                )
                // Fallback to the documented explicit component from Xiaomi referrer API.
                ComponentName(packageName, XiaomiReferrerPackages.SERVICE_CLASS)
            } else {
                val service = services.first()
                val component = ComponentName(service.serviceInfo.packageName, service.serviceInfo.name)
                DebugLogger.info(tag, "Found Xiaomi service component: $component")
                component
            }
        } catch (e: Throwable) {
            DebugLogger.warning(tag, "Failed to query Xiaomi service for $packageName: ${e.message}")
            null
        }
    }

    private fun unbindSafely(connection: ServiceConnection) {
        try {
            context.unbindService(connection)
        } catch (e: Throwable) {
            DebugLogger.error(tag, e, "Failed to unbind Xiaomi referrer service")
        }
    }

    private companion object {
        const val KEY_PACKAGE_NAME = "package_name"
        const val KEY_INSTALL_REFERRER = "install_referrer"
        const val KEY_REFERRER_CLICK_TIMESTAMP_SECONDS = "referrer_click_timestamp_seconds"
        const val KEY_INSTALL_BEGIN_TIMESTAMP_SECONDS = "install_begin_timestamp_seconds"
        const val DEFAULT_ATTEMPT_TIMEOUT_MS = 10_000L

        fun packageInfoVersionCode(packageInfo: PackageInfo): Long {
            return if (AndroidUtils.isApiAchieved(Build.VERSION_CODES.P)) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        }

        fun defaultWalkExecutor(): ExecutorService {
            return Executors.newSingleThreadExecutor { runnable ->
                NamedThreadFactory.newThread(
                    NamedThreadFactory.SERVICE_XIAOMI_REFERRER_THREAD + "-walk",
                    runnable,
                )
            }
        }

        fun defaultIpcExecutor(packageName: String): ExecutorService {
            return Executors.newSingleThreadExecutor { runnable ->
                NamedThreadFactory.newThread(
                    NamedThreadFactory.SERVICE_XIAOMI_REFERRER_THREAD + "-" + packageName,
                    runnable,
                )
            }
        }
    }
}
