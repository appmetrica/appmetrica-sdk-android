package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import io.appmetrica.analytics.coreutils.internal.services.SafePackageManager
import io.appmetrica.analytics.impl.referrer.common.ReferrerInfo
import io.appmetrica.analytics.impl.referrer.service.ReferrerListener
import io.appmetrica.analytics.impl.referrer.service.ReferrerResult
import io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
import io.appmetrica.analytics.testutils.GlobalServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@SuppressLint("RobolectricUsage") // Bundle in production path and buildResponse
@RunWith(RobolectricTestRunner::class)
internal class XiaomiReferrerServiceTest : CommonTest() {

    private val mipicksPackage = XiaomiReferrerPackages.MIPICKS_PACKAGE
    private val discoverPackage = XiaomiReferrerPackages.DISCOVER_PACKAGE
    private val referrerServiceAction = XiaomiReferrerPackages.SERVICE_ACTION
    private val referrerServiceClass = XiaomiReferrerPackages.SERVICE_CLASS
    private val referrerDescriptor = "com.miui.referrer.IGetAppsReferrerService"
    private val appPackageName = "io.appmetrica.test.app"
    private val minMipicksVersionCode = XiaomiReferrerPackages.MIN_MIPICKS_VERSION_CODE

    private val androidPackageManager: PackageManager = mock()
    private val safePackageManager: SafePackageManager = mock()
    private val context: Context = mock {
        on { packageManager } doReturn androidPackageManager
        on { packageName } doReturn appPackageName
    }
    private val listener: ReferrerListener = mock()
    private val aidlService: IGetAppsReferrerService = mock()
    private val walkQueue = mutableListOf<Runnable>()
    private val referrerRequestQueue = mutableListOf<Runnable>()
    private val scheduledTimeouts = mutableListOf<Runnable>()
    private val timeoutHandler: Handler = mock {
        on { postDelayed(any(), any()) } doAnswer { invocation ->
            scheduledTimeouts.add(invocation.getArgument(0))
            true
        }
        on { removeCallbacks(any()) } doAnswer { invocation ->
            scheduledTimeouts.remove(invocation.getArgument(0))
            null
        }
    }
    private val binder: IBinder = mock {
        on { queryLocalInterface(referrerDescriptor) } doReturn aidlService
    }

    @get:Rule
    val intentRule = MockedConstructionRule(Intent::class.java)

    @get:Rule
    val componentNameRule = MockedConstructionRule(ComponentName::class.java)

    @get:Rule
    val globalServiceLocatorRule = GlobalServiceLocatorRule()

    private val service by setUp {
        whenever(safePackageManager.getPackageInfo(context, discoverPackage)).thenReturn(null)
        setupCompatibleMipicksVersion()
        createService()
    }

    // region version gate / candidates

    @Test
    fun `requestReferrer fails when all candidates are unavailable`() {
        whenever(safePackageManager.getPackageInfo(context, mipicksPackage)).thenReturn(null)
        whenever(safePackageManager.getPackageInfo(context, discoverPackage)).thenReturn(null)

        service.requestReferrer(listener)

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Failure).message)
            .contains("No Xiaomi referrer available")
            .contains(mipicksPackage)
            .contains(discoverPackage)
        verify(context, never()).bindService(any(), any(), any<Int>())
    }

    @Test
    fun `requestReferrer skips mipicks when version is too old and tries next candidate`() {
        setupPackageVersion(mipicksPackage, minMipicksVersionCode - 1)
        setupCompatibleDiscoverVersion()
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>())) doReturn emptyList()
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true

        service.requestReferrer(listener)

        assertThat(componentNameRule.argumentInterceptor.flatArguments())
            .containsExactly(discoverPackage, referrerServiceClass)
        verify(context).bindService(any(), any(), any<Int>())
        verify(listener, never()).onResult(any())
    }

    @Test
    fun `requestReferrer succeeds with discover when mipicks is not installed`() {
        whenever(safePackageManager.getPackageInfo(context, mipicksPackage)).thenReturn(null)
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=xiaomi-discover", 10L, 20L)
        )
        val connection = bindAndGetConnection(packageName = discoverPackage)

        assertThat(componentNameRule.argumentInterceptor.flatArguments())
            .containsExactly(discoverPackage, referrerServiceClass)
        connection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        val success = resultCaptor.firstValue as ReferrerResult.Success
        assertThat(success.referrerInfo.installReferrer).isEqualTo("utm_source=xiaomi-discover")
        assertThat(success.referrerInfo.source).isEqualTo(ReferrerInfo.Source.XIAOMI)
        verify(context).unbindService(connection)
    }

    @Test
    fun `requestReferrer uses first successful candidate and does not bind next`() {
        setupCompatibleMipicksVersion()
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=xiaomi-mipicks", 1L, 2L)
        )
        val connection = bindAndGetConnection(packageName = mipicksPackage)

        connection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        verify(context, times(1)).bindService(any(), any(), any<Int>())
        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=xiaomi-mipicks")
    }

    @Test
    fun `requestReferrer treats empty install_referrer as terminal and does not try next candidate`() {
        setupCompatibleMipicksVersion()
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any()))
            .thenReturn(buildResponse("", 10L, 20L))
            .thenReturn(buildResponse("utm_source=from-discover", 30L, 40L))

        val connection = bindAndGetConnection(packageName = mipicksPackage)
        connection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        verify(context, times(1)).bindService(any(), any(), any<Int>())
        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Failure).message)
            .isEqualTo("Xiaomi install_referrer is empty")
        verify(context).unbindService(connection)
        verify(aidlService, times(1)).referrerBundle(any())
    }

    // endregion

    // region findReferrerComponent

    @Test
    fun `requestReferrer binds with explicit component when queryIntentServices returns empty list`() {
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>())) doReturn emptyList()
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true

        service.requestReferrer(listener)

        assertThat(componentNameRule.argumentInterceptor.flatArguments())
            .containsExactly(mipicksPackage, referrerServiceClass)
        verify(context).bindService(any(), any(), any<Int>())
        verify(listener, never()).onResult(any())
    }

    @Test
    fun `requestReferrer binds with correct intent and component when Xiaomi component found`() {
        val resolvedServiceClass = "com.miui.referrer.ResolvedFromPackageManager"
        setupResolvedReferrerComponent(mipicksPackage, serviceName = resolvedServiceClass)
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true

        service.requestReferrer(listener)

        val allConstructed = intentRule.constructionMock.constructed()
        assertThat(allConstructed).hasSize(2)
        assertThat(intentRule.argumentInterceptor.flatArguments())
            .containsExactly(referrerServiceAction, referrerServiceAction)
        // Query intent must be scoped to the candidate package.
        verify(allConstructed[0]).`package` = mipicksPackage
        // Component must come from ResolveInfo, not only SERVICE_CLASS constant.
        assertThat(componentNameRule.argumentInterceptor.flatArguments())
            .containsExactly(mipicksPackage, resolvedServiceClass)
        verify(allConstructed[1]).component = any()
        verify(listener, never()).onResult(any())
    }

    @Test
    fun `requestReferrer prefers installer package before other candidates`() {
        setupCompatibleDiscoverVersion()
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>())) doReturn emptyList()
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true

        createService(installerPackageName = discoverPackage).requestReferrer(listener)

        assertThat(componentNameRule.argumentInterceptor.flatArguments())
            .containsExactly(discoverPackage, referrerServiceClass)
        verify(context, times(1)).bindService(any(), any(), any<Int>())
        verify(safePackageManager, never()).getPackageInfo(context, mipicksPackage)
        verify(listener, never()).onResult(any())
    }

    @Test
    fun `requestReferrer tries next candidate when queryIntentServices throws exception`() {
        setupCompatibleDiscoverVersion()
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>()))
            .thenThrow(RuntimeException("pm error"))
            .thenReturn(emptyList())
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        service.requestReferrer(listener)

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.firstValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
    }

    // endregion

    // region bindService

    @Test
    fun `requestReferrer tries next candidate when bindService throws exception`() {
        setupReferrerComponent(mipicksPackage)
        setupCompatibleDiscoverVersion()
        whenever(context.bindService(any(), any(), any<Int>()))
            .thenThrow(RuntimeException("bind error"))
            .thenReturn(true)
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        service.requestReferrer(listener)

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        verify(context).unbindService(connectionCaptor.firstValue)

        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
    }

    @Test
    fun `requestReferrer tries next candidate when bindService returns false`() {
        setupReferrerComponent(mipicksPackage)
        setupCompatibleDiscoverVersion()
        whenever(context.bindService(any(), any(), any<Int>()))
            .thenReturn(false)
            .thenReturn(true)
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        service.requestReferrer(listener)

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        verify(context).unbindService(connectionCaptor.firstValue)

        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
    }

    @Test
    fun `requestReferrer tries next candidate when attempt times out before service connects`() {
        setupCompatibleMipicksVersion()
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)
        assertThat(scheduledTimeouts).hasSize(1)
        scheduledTimeouts.first().run()

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        verify(context).unbindService(firstConnection)

        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
    }

    // endregion

    // region onServiceConnected

    @Test
    fun `onServiceConnected tries next candidate when asInterface returns null`() {
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)
        firstConnection.onServiceConnected(mock(), null)

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        val secondConnection = connectionCaptor.secondValue
        secondConnection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
        verify(context).unbindService(firstConnection)
    }

    @Test
    fun `onServiceConnected defers referrerBundle and calls it with package name`() {
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=xiaomi", 10L, 20L)
        )
        val connection = bindAndGetConnection()

        connection.onServiceConnected(mock(), binder)

        verify(aidlService, never()).referrerBundle(any())
        assertThat(referrerRequestQueue).hasSize(1)

        runQueuedReferrerRequest()

        val requestCaptor = argumentCaptor<Bundle>()
        verify(aidlService).referrerBundle(requestCaptor.capture())
        assertThat(requestCaptor.firstValue.getString("package_name")).isEqualTo(appPackageName)

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat(resultCaptor.firstValue).isInstanceOf(ReferrerResult.Success::class.java)
    }

    @Test
    fun `onServiceConnected skips late IPC after attempt already completed`() {
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )

        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)
        firstConnection.onServiceConnected(mock(), binder)
        assertThat(referrerRequestQueue).hasSize(1)
        val lateIpc = referrerRequestQueue.removeAt(0)

        // Timeout completes the first attempt before IPC runs.
        assertThat(scheduledTimeouts).isNotEmpty()
        scheduledTimeouts.first().run()

        lateIpc.run()

        verify(aidlService, never()).referrerBundle(any())

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
    }

    @Test
    fun `onServiceConnected tries next candidate when referrerBundle throws exception`() {
        val exception = RuntimeException("remote error")
        whenever(aidlService.referrerBundle(any()))
            .doThrow(exception)
            .thenReturn(buildResponse("utm_source=from-discover", 10L, 20L))
        setupCompatibleDiscoverVersion()

        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)
        firstConnection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
        verify(context).unbindService(firstConnection)
    }

    // endregion

    // region referrerBundle parse

    @Test
    fun `referrerBundle null response is terminal even when next candidate is available`() {
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(null)
        val connection = bindAndGetConnection()

        connection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        verify(context, times(1)).bindService(any(), any(), any<Int>())
        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Failure).message)
            .isEqualTo("Xiaomi referrerBundle returned null")
        verify(context).unbindService(connection)
    }

    @Test
    fun `referrerBundle unbinds and returns Success with correct ReferrerInfo`() {
        val referrer = "utm_source=xiaomi"
        val clickTimestampSeconds = 1_700_000_000L
        val installTimestampSeconds = 1_700_000_001L
        whenever(aidlService.referrerBundle(any()))
            .thenReturn(buildResponse(referrer, clickTimestampSeconds, installTimestampSeconds))
        val connection = bindAndGetConnection()

        connection.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        val success = resultCaptor.firstValue as ReferrerResult.Success
        assertThat(success.referrerInfo).isEqualTo(
            ReferrerInfo(referrer, clickTimestampSeconds, installTimestampSeconds, ReferrerInfo.Source.XIAOMI)
        )
        verify(context).unbindService(connection)
    }

    // endregion

    // region ServiceConnection lifecycle

    @Test
    fun `onBindingDied tries next candidate`() {
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )
        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)

        firstConnection.onBindingDied(mock())

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
        verify(context).unbindService(firstConnection)
        verify(aidlService, times(1)).referrerBundle(any())
    }

    @Test
    fun `onNullBinding tries next candidate`() {
        setupCompatibleDiscoverVersion()
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=from-discover", 10L, 20L)
        )
        val firstConnection = bindAndGetConnection(packageName = mipicksPackage)

        firstConnection.onNullBinding(mock())

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context, times(2)).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.secondValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=from-discover")
        verify(context).unbindService(firstConnection)
    }

    @Test
    fun `scheduleAttemptTimeout cancels timer when attempt completes during postDelayed`() {
        setupCompatibleMipicksVersion()
        setupCompatibleDiscoverVersion()
        setupReferrerComponent(mipicksPackage)

        val connections = mutableListOf<ServiceConnection>()
        whenever(context.bindService(any(), any(), any<Int>())).doAnswer { invocation ->
            connections.add(invocation.getArgument(1))
            true
        }

        var postDelayedCalls = 0
        whenever(timeoutHandler.postDelayed(any(), any())).doAnswer { invocation ->
            postDelayedCalls++
            if (postDelayedCalls == 1) {
                // Completing before the runnable is stored reproduces the race
                // that the second done/finished check in scheduleAttemptTimeout covers.
                connections.last().onNullBinding(mock())
            }
            scheduledTimeouts.add(invocation.getArgument(0))
            true
        }

        createService().requestReferrer(listener)

        assertThat(scheduledTimeouts).hasSize(1)
        verify(timeoutHandler, atLeastOnce()).removeCallbacks(any())
        verify(context, times(2)).bindService(any(), any(), any<Int>())
        assertThat(connections).hasSize(2)
        verify(listener, never()).onResult(any())
    }

    @Test
    fun `onServiceDisconnected does not invoke listener and does not crash`() {
        val connection = bindAndGetConnection()

        connection.onServiceDisconnected(mock())

        verify(listener, never()).onResult(any())
    }

    // endregion

    // region walkExecutor queue

    @Test
    fun `next candidate bind runs only after walkExecutor task`() {
        setupCompatibleMipicksVersion()
        setupCompatibleDiscoverVersion()
        setupReferrerComponent(mipicksPackage)
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true
        walkQueue.clear()
        scheduledTimeouts.clear()

        createService(walkExecutorFactory = ::queuingWalkExecutor).requestReferrer(listener)
        assertThat(walkQueue).hasSize(1)
        verify(context, never()).bindService(any(), any(), any<Int>())

        runQueuedWalk()
        verify(context, times(1)).bindService(any(), any(), any<Int>())
        assertThat(scheduledTimeouts).hasSize(1)

        scheduledTimeouts.first().run()
        // Timeout only enqueues the next walk — second bind waits for drain.
        verify(context, times(1)).bindService(any(), any(), any<Int>())
        assertThat(walkQueue).hasSize(1)

        runQueuedWalk()
        verify(context, times(2)).bindService(any(), any(), any<Int>())
    }

    @Test
    fun `listener is invoked only after walkExecutor delivers result`() {
        setupCompatibleMipicksVersion()
        setupReferrerComponent(mipicksPackage)
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true
        whenever(aidlService.referrerBundle(any())).thenReturn(
            buildResponse("utm_source=xiaomi-walk", 1L, 2L)
        )
        walkQueue.clear()
        referrerRequestQueue.clear()

        createService(walkExecutorFactory = ::queuingWalkExecutor).requestReferrer(listener)
        runQueuedWalk()

        val connectionCaptor = argumentCaptor<ServiceConnection>()
        verify(context).bindService(any(), connectionCaptor.capture(), any<Int>())
        connectionCaptor.firstValue.onServiceConnected(mock(), binder)
        runQueuedReferrerRequest()

        verify(listener, never()).onResult(any())
        assertThat(walkQueue).hasSize(1)

        runQueuedWalk()
        val resultCaptor = argumentCaptor<ReferrerResult>()
        verify(listener).onResult(resultCaptor.capture())
        assertThat((resultCaptor.firstValue as ReferrerResult.Success).referrerInfo.installReferrer)
            .isEqualTo("utm_source=xiaomi-walk")
    }

    // endregion

    // region helpers

    private fun createService(
        walkExecutorFactory: () -> ExecutorService = ::immediateExecutor,
        installerPackageName: String? = null,
    ): XiaomiReferrerService {
        // Do not reset package stubs here — tests may set mipicks to null before bind.
        return XiaomiReferrerService(
            context = context,
            packageManager = safePackageManager,
            installerPackageName = installerPackageName,
            attemptTimeoutMs = 10_000L,
            timeoutHandler = timeoutHandler,
            walkExecutorFactory = walkExecutorFactory,
            ipcExecutorFactory = ::queuingExecutor,
        )
    }

    private fun immediateExecutor(): ExecutorService {
        return object : AbstractExecutorService() {
            @Volatile
            private var shutdown = false

            override fun execute(command: Runnable) {
                if (!shutdown) {
                    command.run()
                }
            }

            override fun shutdown() {
                shutdown = true
            }

            override fun shutdownNow(): MutableList<Runnable> {
                shutdown = true
                return mutableListOf()
            }

            override fun isShutdown(): Boolean = shutdown

            override fun isTerminated(): Boolean = shutdown

            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = shutdown
        }
    }

    private fun queuingWalkExecutor(): ExecutorService {
        return object : AbstractExecutorService() {
            @Volatile
            private var shutdown = false

            override fun execute(command: Runnable) {
                if (!shutdown) {
                    walkQueue.add(command)
                }
            }

            override fun shutdown() {
                shutdown = true
            }

            override fun shutdownNow(): MutableList<Runnable> {
                shutdown = true
                val pending = walkQueue.toMutableList()
                walkQueue.clear()
                return pending
            }

            override fun isShutdown(): Boolean = shutdown

            override fun isTerminated(): Boolean = shutdown

            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = shutdown
        }
    }

    private fun queuingExecutor(@Suppress("UNUSED_PARAMETER") packageName: String): ExecutorService {
        return object : AbstractExecutorService() {
            @Volatile
            private var shutdown = false

            override fun execute(command: Runnable) {
                if (!shutdown) {
                    referrerRequestQueue.add(command)
                }
            }

            override fun shutdown() {
                shutdown = true
            }

            override fun shutdownNow(): MutableList<Runnable> {
                shutdown = true
                val pending = referrerRequestQueue.toMutableList()
                referrerRequestQueue.clear()
                return pending
            }

            override fun isShutdown(): Boolean = shutdown

            override fun isTerminated(): Boolean = shutdown

            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = shutdown
        }
    }

    private fun runQueuedWalk() {
        assertThat(walkQueue).isNotEmpty()
        walkQueue.removeAt(0).run()
    }

    private fun makeResolveInfo(packageName: String, serviceName: String): ResolveInfo {
        val serviceInfo = ServiceInfo().apply {
            this.packageName = packageName
            this.name = serviceName
        }
        return ResolveInfo().apply { this.serviceInfo = serviceInfo }
    }

    private fun setupCompatibleMipicksVersion() {
        setupPackageVersion(mipicksPackage, minMipicksVersionCode)
    }

    private fun setupCompatibleDiscoverVersion() {
        setupPackageVersion(discoverPackage, 1L)
    }

    private fun setupPackageVersion(packageName: String, versionCode: Long) {
        val packageInfo = PackageInfo().apply {
            @Suppress("DEPRECATION")
            this.versionCode = versionCode.toInt()
        }
        whenever(safePackageManager.getPackageInfo(context, packageName)).thenReturn(packageInfo)
    }

    private fun setupReferrerComponent(
        @Suppress("UNUSED_PARAMETER") packageName: String,
    ) {
        // Prefer empty query → explicit ComponentName(package, service) so multi-candidate
        // retries do not reuse a ResolveInfo from a previous package.
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>())) doReturn emptyList()
    }

    private fun setupResolvedReferrerComponent(
        packageName: String,
        serviceName: String = referrerServiceClass,
    ) {
        val resolveInfo = makeResolveInfo(packageName, serviceName)
        whenever(androidPackageManager.queryIntentServices(any(), any<Int>())) doReturn listOf(resolveInfo)
    }

    private fun bindAndGetConnection(
        listener: ReferrerListener = this.listener,
        packageName: String = mipicksPackage,
    ): ServiceConnection {
        setupReferrerComponent(packageName)
        whenever(context.bindService(any(), any(), any<Int>())) doReturn true

        createService().requestReferrer(listener)

        val captor = argumentCaptor<ServiceConnection>()
        verify(context, atLeastOnce()).bindService(any(), captor.capture(), any<Int>())
        return captor.lastValue
    }

    private fun runQueuedReferrerRequest() {
        assertThat(referrerRequestQueue).isNotEmpty()
        referrerRequestQueue.removeAt(0).run()
    }

    private fun buildResponse(
        installReferrer: String?,
        clickTimestampSeconds: Long,
        installTimestampSeconds: Long,
    ): Bundle {
        return Bundle().apply {
            putString("install_referrer", installReferrer)
            putLong("referrer_click_timestamp_seconds", clickTimestampSeconds)
            putLong("install_begin_timestamp_seconds", installTimestampSeconds)
        }
    }

    // endregion
}
