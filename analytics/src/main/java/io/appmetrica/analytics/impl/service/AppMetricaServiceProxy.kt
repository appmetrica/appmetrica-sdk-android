package io.appmetrica.analytics.impl.service

import android.app.Service.START_NOT_STICKY
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import androidx.annotation.VisibleForTesting
import io.appmetrica.analytics.impl.AppMetricaServiceCoreExecutionDispatcher
import io.appmetrica.analytics.impl.AppMetricaServiceCoreImpl
import io.appmetrica.analytics.impl.GlobalServiceLocator
import io.appmetrica.analytics.impl.SelfProcessReporter
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger

internal class AppMetricaServiceProxy(
    private val context: Context,
    private val serviceCallback: AppMetricaServiceCallback
) : AppMetricaServiceDelegate {

    private companion object {
        private const val TAG = "[AppMetricaServiceProxy]"

        private var serviceDispatcher: AppMetricaServiceCoreExecutionDispatcher? = null

        private fun registerAppMetricaServiceCoreIfNeed(
            context: Context,
            serviceCallback: AppMetricaServiceCallback
        ) {
            if (serviceDispatcher == null) {
                val coreImpl = AppMetricaServiceCoreImpl(context, serviceCallback)
                GlobalServiceLocator.getInstance().serviceDataReporterHolder.registerServiceDataReporter(
                    AppMetricaServiceDataReporter.TYPE_CORE,
                    AppMetricaServiceDataReporter(coreImpl)
                )
                serviceDispatcher = AppMetricaServiceCoreExecutionDispatcher(coreImpl)
            }
        }
    }

    private lateinit var coreBinder: Binder

    override fun onCreate() {
        DebugLogger.info(TAG, "AppMetricaService#onCreate()")
        GlobalServiceLocator.init(context)
        PublicLogger.init(context)
        DebugLogger.info(
            TAG,
            "Service proxy was created for owner with package ${context.packageName}"
        )
        registerAppMetricaServiceCoreIfNeed(context, serviceCallback)
        serviceDispatcher?.let {
            coreBinder = AppMetricaServiceBinder(it)
            GlobalServiceLocator.getInstance()
                .initSelfDiagnosticReporterStorage(SelfProcessReporter(it))
            it.onCreate()
        }
    }

    override fun onStart(intent: Intent, startId: Int) {
        DebugLogger.info(TAG, "AppMetricaService#onStart: $intent")
        serviceDispatcher?.onStart(intent, startId)
    }

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        DebugLogger.info(TAG, "AppMetricaService#onStartCommand: $intent")
        serviceDispatcher?.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent): IBinder {
        DebugLogger.info(TAG, "Bind to the service with data: $intent")
        serviceDispatcher?.onBind(intent.action, intent.data, intent.copyClientExtras())
        val binder = if (intent.isWakelockAction()) WakeLockBinder() else coreBinder
        DebugLogger.info(
            TAG,
            "onBind returning binder: type=${binder.javaClass.simpleName}, " +
                "identity=${System.identityHashCode(binder)}, " +
                "coreBinderInitialized=${::coreBinder.isInitialized}, " +
                "isWakelockAction=${intent.isWakelockAction()}"
        )
        return binder
    }

    override fun onRebind(intent: Intent) {
        DebugLogger.info(TAG, "Rebind to service with data: $intent")
        serviceDispatcher?.onRebind(intent.action, intent.data, intent.copyClientExtras())
    }

    override fun onUnbind(intent: Intent): Boolean {
        DebugLogger.info(TAG, "Unbind from the service with data: $intent")
        serviceDispatcher?.onUnbind(intent.action, intent.data)
        if (intent.isWakelockAction()) {
            DebugLogger.info(TAG, "Wakelock action")
            return false
        }
        if (intent.isInvalidIntentData()) {
            DebugLogger.info(TAG, "Invalid intent data")
            return true
        }
        return false
    }

    override fun onDestroy() {
        DebugLogger.info(TAG, "Service has been destroyed")
        serviceDispatcher?.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        DebugLogger.info(TAG, "Service configuration changed")
        serviceDispatcher?.onConfigurationChanged(newConfig)
    }

    private fun Intent.copyClientExtras(): Bundle? {
        if (action != AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION) {
            return null
        }
        return try {
            // getExtras() copies the Bundle. Only the worker should unpack this copy.
            extras
        } catch (e: Throwable) {
            DebugLogger.error(TAG, e)
            null
        }
    }

    private fun Intent.isWakelockAction(): Boolean {
        return action?.startsWith(AppMetricaConnectionConstants.ACTION_SERVICE_WAKELOCK) == true
    }

    private fun Intent?.isInvalidIntentData(): Boolean = this == null || this.data == null

    @VisibleForTesting
    fun reset() {
        serviceDispatcher = null
    }
}
