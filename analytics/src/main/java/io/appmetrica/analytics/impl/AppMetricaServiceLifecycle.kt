package io.appmetrica.analytics.impl

import android.content.Intent
import android.content.res.Configuration
import android.os.Process
import android.text.TextUtils
import io.appmetrica.analytics.impl.service.AppMetricaConnectionConstants
import io.appmetrica.analytics.impl.service.ServiceConnectionData
import io.appmetrica.analytics.impl.utils.collection.HashMultimap
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger

internal class AppMetricaServiceLifecycle : AppMetricaServiceLifecycleCallback {

    internal fun interface LifecycleObserver {
        fun onEvent(connection: ServiceConnectionData)
    }

    internal fun interface Condition {
        fun match(connection: ServiceConnectionData): Boolean
    }

    private val tag = "[AppMetricaServiceLifecycle]"

    private val boundProcesses = HashMultimap<String, Int>()
    private val connectObservers = linkedMapOf<LifecycleObserver, Condition>()
    private val disconnectObservers = linkedMapOf<LifecycleObserver, Condition>()

    private val clientPids: Collection<Int>?
        get() = boundProcesses[AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION]

    private val clientCounts: Int
        get() = clientPids?.size ?: 0

    override fun onCreate() {
        // Do nothing
    }

    override fun onStart(intent: Intent, startId: Int) {
        // Do nothing
    }

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int) {
        // Do nothing
    }

    override fun onBind(connection: ServiceConnectionData?) {
        connection?.let { handleBindOrRebind(it) }
    }

    override fun onRebind(connection: ServiceConnectionData?) {
        connection?.let { handleBindOrRebind(it) }
    }

    private fun handleBindOrRebind(connection: ServiceConnectionData) {
        val action = connection.action
        if (!TextUtils.isEmpty(action)) {
            boundProcesses.put(action, getPid(connection))
            DebugLogger.info(
                tag,
                "onBindOrRebind with action = %s. Is metrica process: %b. Current bound clients: %s",
                action,
                isMetricaProcess(getPid(connection)),
                boundProcesses
            )
        }
        notifyObservers(connection, connectObservers)
    }

    private fun notifyObservers(connection: ServiceConnectionData, observers: Map<LifecycleObserver, Condition>) {
        for ((key, value) in observers) {
            if (value.match(connection)) {
                key.onEvent(connection)
            }
        }
    }

    override fun onUnbind(connection: ServiceConnectionData?) {
        connection?.let { handleUnbind(it) }
    }

    private fun handleUnbind(connection: ServiceConnectionData) {
        val action = connection.action
        if (!TextUtils.isEmpty(action)) {
            boundProcesses.remove(action, getPid(connection))
            DebugLogger.info(
                tag,
                "onUnbind with action = %s. Is metrica process: %b. Current bound clients after remove: %s",
                action,
                isMetricaProcess(getPid(connection)),
                boundProcesses
            )
        }
        notifyObservers(connection, disconnectObservers)
    }

    override fun onDestroy() {
        // Do nothing
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Do nothing
    }

    fun addFirstClientConnectObserver(lifecycleObserver: LifecycleObserver) {
        connectObservers[lifecycleObserver] = Condition { isClientAction(it.action) && hasSingleBoundClient() }
    }

    fun addNewClientConnectObserver(lifecycleObserver: LifecycleObserver) {
        connectObservers[lifecycleObserver] = Condition { isClientAction(it.action) }
    }

    fun addAllClientDisconnectedObserver(lifecycleObserver: LifecycleObserver) {
        disconnectObservers[lifecycleObserver] =
            Condition { isClientAction(it.action) && noMoreNonMetricaBoundClients() }
    }

    private fun isClientAction(action: String?): Boolean {
        return AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION == action
    }

    private fun hasSingleBoundClient(): Boolean {
        return clientCounts == 1
    }

    private fun noMoreNonMetricaBoundClients(): Boolean {
        return clientCounts == 0
    }

    private fun isMetricaProcess(pid: Int): Boolean {
        return pid == Process.myPid()
    }

    private fun getPid(connection: ServiceConnectionData): Int {
        var pid = -1
        val intentData = connection.uri
        if (intentData != null && intentData.path == "/" + AppMetricaConnectionConstants.PATH_CLIENT) {
            try {
                pid = intentData.getQueryParameter(AppMetricaConnectionConstants.PARAMETER_PID)!!
                    .toInt()
            } catch (e: Throwable) {
                DebugLogger.error(tag, e, e.message)
            }
        }
        return pid
    }
}
