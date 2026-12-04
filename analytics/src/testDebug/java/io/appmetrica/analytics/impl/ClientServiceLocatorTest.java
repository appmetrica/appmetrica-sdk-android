package io.appmetrica.analytics.impl;

import android.content.Context;
import io.appmetrica.analytics.impl.client.connection.DefaultServiceDescriptionProvider;
import io.appmetrica.analytics.impl.client.connection.ServiceDescriptionProvider;
import io.appmetrica.analytics.impl.crash.jvm.client.TechnicalCrashProcessorFactory;
import io.appmetrica.analytics.impl.db.IKeyValueTableDbHelper;
import io.appmetrica.analytics.impl.db.preferences.PreferencesClientDbStorage;
import io.appmetrica.analytics.impl.db.storage.ClientStorageFactory;
import io.appmetrica.analytics.impl.modules.ModuleEntryPointsRegister;
import io.appmetrica.analytics.impl.modules.client.ClientModulesController;
import io.appmetrica.analytics.impl.proxy.AppMetricaFacadeProvider;
import io.appmetrica.analytics.impl.reporter.ReporterLifecycleListener;
import io.appmetrica.analytics.impl.servicecomponents.OuterStoragePathProvider;
import io.appmetrica.analytics.impl.startup.StartupParams;
import io.appmetrica.analytics.impl.startup.uuid.MultiProcessSafeUuidProvider;
import io.appmetrica.analytics.impl.startup.uuid.UuidFromClientPreferencesImporter;
import io.appmetrica.analytics.impl.utils.AppMetricaServiceProcessDetector;
import io.appmetrica.analytics.impl.utils.FirstLaunchDetector;
import io.appmetrica.analytics.impl.utils.executors.ClientExecutorProvider;
import io.appmetrica.analytics.impl.utils.process.CurrentProcessDetector;
import io.appmetrica.gradle.testutils.CommonTest;
import io.appmetrica.gradle.testutils.assertions.Assertions;
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule;
import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ClientServiceLocatorTest extends CommonTest {

    private static final long TIMEOUT_SECONDS = 5L;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private Answer<Void> migrationAnswer = invocation -> null;
    private Callable<Void> onUuidProviderConstruction = () -> null;

    @Mock
    private Context context = mock(Context.class);
    @Mock
    private ClientExecutorProvider mClientExecutorProvider;
    @Mock
    private PreActivationConfigurator mPreActivationConfigurator;
    @Mock
    private CurrentProcessDetector mCurrentProcessDetector;
    @Mock
    private AppMetricaServiceDelayHandler appMetricaServiceDelayHandler;
    @Mock
    private SessionsTrackingManager sessionsTrackingManager;
    @Mock
    private ActivityLifecycleManager activityLifecycleManager;
    @Mock
    private ContextAppearedListener contextAppearedListener;
    @Mock
    private ActivityAppearedListener activityAppearedListener;
    @Mock
    private ReporterLifecycleListener reporterLifecycleListener;
    @Mock
    private TechnicalCrashProcessorFactory crashProcessorFactory;
    @Mock
    private AppMetricaCoreComponentsProvider coreComponentsProvider;

    @Rule
    public MockedConstructionRule<ErrorEnvironment> errorEnvironmentMockedConstructionRule =
        new MockedConstructionRule<>(ErrorEnvironment.class);

    @Rule
    public MockedConstructionRule<ScreenInfoRetriever> screenInfoRetrieverRule =
        new MockedConstructionRule<>(ScreenInfoRetriever.class);

    @Rule
    public MockedConstructionRule<MultiProcessSafeUuidProvider> multiProcessSafeUuidProviderMockedConstructionRule =
        new MockedConstructionRule<>(
            MultiProcessSafeUuidProvider.class,
            (mock, construction) -> onUuidProviderConstruction.call()
        );

    @Rule
    public MockedConstructionRule<UuidFromClientPreferencesImporter>
        uuidFromClientPreferencesImporterMockedConstructionRule =
        new MockedConstructionRule<>(UuidFromClientPreferencesImporter.class);

    @Rule
    public MockedConstructionRule<PreferencesClientDbStorage> preferencesClientDbStorageMockedConstructionRule =
        new MockedConstructionRule<>(PreferencesClientDbStorage.class);

    @Rule
    public MockedConstructionRule<AppMetricaFacadeProvider> appMetricaFacadeProviderMockedConstructionRule =
        new MockedConstructionRule<>(AppMetricaFacadeProvider.class);

    @Rule
    public MockedConstructionRule<FirstLaunchDetector> firstLaunchDetectorMockedConstructionRule =
        new MockedConstructionRule<>(FirstLaunchDetector.class);

    @Rule
    public MockedConstructionRule<AppMetricaServiceProcessDetector> appMetricaServiceProcessDetectorMockedConstructionRule =
        new MockedConstructionRule<>(AppMetricaServiceProcessDetector.class);

    @Rule
    public MockedConstructionRule<ClientConfigSerializer> clientConfigSerializerMockedConstructionRule =
        new MockedConstructionRule<>(ClientConfigSerializer.class);

    @Rule
    public MockedConstructionRule<AnonymousClientActivator> anonymousClientActivatorMockedConstructionRule =
        new MockedConstructionRule<>(AnonymousClientActivator.class);

    @Rule
    public MockedConstructionRule<ExtraMetaInfoRetriever> extraMetaInfoRetrieverMockedConstructionRule =
        new MockedConstructionRule<>(ExtraMetaInfoRetriever.class);

    @Rule
    public MockedConstructionRule<DefaultServiceDescriptionProvider> defaultServiceDescriptionProviderRule =
        new MockedConstructionRule<>(DefaultServiceDescriptionProvider.class);

    private final File outerPath = new File("outerPath");

    @Rule
    public MockedConstructionRule<OuterStoragePathProvider> outerStoragePathProviderMockedConstructionRule =
        new MockedConstructionRule<>(
            OuterStoragePathProvider.class,
            new MockedConstruction.MockInitializer<OuterStoragePathProvider>() {
                @Override
                public void prepare(OuterStoragePathProvider mock, MockedConstruction.Context cntx) throws Throwable {
                    when(mock.getPath(context)).thenReturn(outerPath);
                }
            }
        );

    @Rule
    public MockedConstructionRule<ClientStorageFactory> clientStorageFactoryMockedConstructionRule =
        new MockedConstructionRule<>(
            ClientStorageFactory.class,
            new MockedConstruction.MockInitializer<ClientStorageFactory>() {
                @Override
                public void prepare(ClientStorageFactory mock, MockedConstruction.Context cntx) throws Throwable {
                    when(mock.getClientDbHelper(context)).thenReturn(keyValueTableDbHelper);
                    when(mock.getClientDbHelperForMigration(context)).thenReturn(keyValueTableDbHelperForMigration);
                }
            }
        );

    @Rule
    public MockedConstructionRule<ClientMigrationManager> clientMigrationManagerMockedConstructionRule =
        new MockedConstructionRule<>(
            ClientMigrationManager.class,
            (mock, construction) -> doAnswer(migrationAnswer).when(mock).checkMigration(context)
        );

    @Mock
    private IKeyValueTableDbHelper keyValueTableDbHelper;
    @Mock
    private IKeyValueTableDbHelper keyValueTableDbHelperForMigration;

    private ClientServiceLocator mClientServiceLocator;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mClientServiceLocator = new ClientServiceLocator(
            mCurrentProcessDetector,
            mPreActivationConfigurator,
            mClientExecutorProvider,
            activityAppearedListener,
            appMetricaServiceDelayHandler,
            activityLifecycleManager,
            sessionsTrackingManager,
            contextAppearedListener,
            crashProcessorFactory,
            coreComponentsProvider
        );
    }

    @After
    public void stopExecutor() {
        executor.shutdownNow();
    }

    @Test
    public void getProcessNameProvider() {
        assertThat(mClientServiceLocator.getProcessNameProvider()).isSameAs(mCurrentProcessDetector);
    }

    @Test
    public void getMetricaServiceDelayHandler() {
        assertThat(mClientServiceLocator.getAppMetricaServiceDelayHandler()).isSameAs(appMetricaServiceDelayHandler);
    }

    @Test
    public void getSessionsTrackingManager() {
        assertThat(mClientServiceLocator.getSessionsTrackingManager()).isSameAs(sessionsTrackingManager);
    }

    @Test
    public void getActivityLifecycleManager() {
        assertThat(mClientServiceLocator.getActivityLifecycleManager()).isSameAs(activityLifecycleManager);
    }

    @Test
    public void getContextAppearedListener() {
        assertThat(mClientServiceLocator.getContextAppearedListener()).isSameAs(contextAppearedListener);
    }

    @Test
    public void getActivityListener() {
        assertThat(mClientServiceLocator.getActivityAppearedListener()).isSameAs(activityAppearedListener);
    }

    @Test
    public void getScreenInfoRetriever() {
        ScreenInfoRetriever first = mClientServiceLocator.getScreenInfoRetriever();
        ScreenInfoRetriever second = mClientServiceLocator.getScreenInfoRetriever();

        assertThat(screenInfoRetrieverRule.getConstructionMock().constructed())
            .hasSize(1)
            .first()
            .isEqualTo(first)
            .isEqualTo(second);

        assertThat(screenInfoRetrieverRule.getArgumentInterceptor().flatArguments())
            .isEmpty();
        verify(activityAppearedListener).registerListener(first);
    }

    @Test
    public void concurrentScreenInfoLookupWaitsForListenerRegistration() throws Exception {
        CountDownLatch registrationStarted = new CountDownLatch(1);
        CountDownLatch releaseRegistration = new CountDownLatch(1);
        doAnswer(invocation -> {
            registrationStarted.countDown();
            assertThat(releaseRegistration.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(activityAppearedListener).registerListener(any());

        Future<ScreenInfoRetriever> first = executor.submit(mClientServiceLocator::getScreenInfoRetriever);
        Future<ScreenInfoRetriever> second;
        try {
            assertThat(registrationStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            second = startLookupAndAwaitContention(
                mClientServiceLocator::getScreenInfoRetriever,
                "getScreenInfoRetriever"
            );
        } finally {
            releaseRegistration.countDown();
        }

        assertThat(second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .isNotNull()
            .isSameAs(first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        verify(activityAppearedListener).registerListener(any());
    }

    @Test
    public void getCrashProcessorCreatorProvider() {
        assertThat(mClientServiceLocator.getCrashProcessorFactory()).isSameAs(crashProcessorFactory);
    }

    @Test
    public void getMainReporterLifecycleListener() {
        assertThat(mClientServiceLocator.getReporterLifecycleListener()).isNull();
        mClientServiceLocator.registerReporterLifecycleListener(reporterLifecycleListener);
        assertThat(mClientServiceLocator.getReporterLifecycleListener()).isSameAs(reporterLifecycleListener);
    }

    @Test
    public void allFieldsFilled() throws Exception {
        Assertions.INSTANCE.ObjectPropertyAssertions(mClientServiceLocator)
            .withDeclaredAccessibleFields(true)
            .withIgnoredFields(
                "moduleEntryPointsRegister",
                "appMetricaFacadeProvider",
                "firstLaunchDetector",
                "appMetricaServiceProcessDetector",
                "clientConfigSerializer",
                "storageFactory",
                "startupParams",
                "clientStorageLock",
                "uuidProviderLock",
                "startupParamsLock",
                "lightweightComponentsLock",
                "screenInfoLock"
            )
            .checkField("currentProcessDetector", "getCurrentProcessDetector", mCurrentProcessDetector)
            .checkField("preActivationConfigurator", "getPreActivationConfigurator", mPreActivationConfigurator)
            .checkField("clientExecutorProvider", "getClientExecutorProvider", mClientExecutorProvider)
            .checkField("appMetricaServiceDelayHandler", "getAppMetricaServiceDelayHandler", appMetricaServiceDelayHandler)
            .checkField("activityLifecycleManager", "getActivityLifecycleManager", activityLifecycleManager)
            .checkField("sessionsTrackingManager", "getSessionsTrackingManager", sessionsTrackingManager)
            .checkField("contextAppearedListener", "getContextAppearedListener", contextAppearedListener)
            .checkField("activityAppearedListener", "getActivityAppearedListener", activityAppearedListener)
            .checkField("crashProcessorFactory", "getCrashProcessorFactory", crashProcessorFactory)
            .checkField("appMetricaCoreComponentsProvider", "getAppMetricaCoreComponentsProvider", coreComponentsProvider)
            .checkField(
                "errorEnvironment",
                "getErrorEnvironment",
                errorEnvironmentMockedConstructionRule.getConstructionMock().constructed().get(0)
            )
            .checkField(
                "anonymousClientActivator",
                "getAnonymousClientActivator",
                anonymousClientActivatorMockedConstructionRule.getConstructionMock().constructed().get(0)
            )
            .checkAll();
    }

    @Test
    public void moduleEntryPointsRegisterCreatedOnce() {
        final ModuleEntryPointsRegister first = mClientServiceLocator.getModuleEntryPointsRegister();
        final ModuleEntryPointsRegister second = mClientServiceLocator.getModuleEntryPointsRegister();

        assertThat(first).isSameAs(second);
    }

    @Test
    public void moduleControllerCreatedOnce() {
        final ClientModulesController first = mClientServiceLocator.getModulesController();
        final ClientModulesController second = mClientServiceLocator.getModulesController();

        assertThat(first).isSameAs(second);
    }

    @Test
    public void getMultiProcessSafeUuidProvider() {
        MultiProcessSafeUuidProvider first = mClientServiceLocator.getMultiProcessSafeUuidProvider(context);
        MultiProcessSafeUuidProvider second = mClientServiceLocator.getMultiProcessSafeUuidProvider(context);

        assertThat(multiProcessSafeUuidProviderMockedConstructionRule.getConstructionMock().constructed())
            .hasSize(1)
            .first()
            .isEqualTo(first)
            .isEqualTo(second);

        assertThat(multiProcessSafeUuidProviderMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .containsExactly(
                context,
                uuidFromClientPreferencesImporterMockedConstructionRule.getConstructionMock().constructed().get(0)
            );

        assertThat(uuidFromClientPreferencesImporterMockedConstructionRule.getConstructionMock().constructed())
            .hasSize(1);

        assertThat(uuidFromClientPreferencesImporterMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .containsExactly(
                preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed().get(1)
            );
    }

    @Test
    public void getPreferencesClientDbStorage() {
        assertThat(mClientServiceLocator.getPreferencesClientDbStorage(context))
            .isSameAs(mClientServiceLocator.getPreferencesClientDbStorage(context))
            .isSameAs(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed().get(1));

        // Two PreferencesClientDbStorage are created: one for migration (raw helper), one wrapped
        assertThat(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed())
            .hasSize(2);
        assertThat(preferencesClientDbStorageMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .containsExactly(keyValueTableDbHelperForMigration, keyValueTableDbHelper);

        // Check that ClientMigrationManager was created
        assertThat(clientMigrationManagerMockedConstructionRule.getConstructionMock().constructed())
            .hasSize(1);
        verify(clientMigrationManagerMockedConstructionRule.getConstructionMock().constructed().get(0))
            .checkMigration(context);
    }

    @Test
    public void lightweightGettersCompleteDuringUuidWarmUpMigration() throws Exception {
        CountDownLatch storageLookupStarted = new CountDownLatch(1);
        AtomicReference<Future<PreferencesClientDbStorage>> concurrentStorage = new AtomicReference<>();
        migrationAnswer = invocation -> {
            PreferencesClientDbStorage rawStorage =
                preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed().get(0);
            when(rawStorage.getClientApiLevel(0)).thenReturn(42L);

            concurrentStorage.set(executor.submit(() -> {
                storageLookupStarted.countDown();
                return mClientServiceLocator.getPreferencesClientDbStorage(context);
            }));
            assertThat(storageLookupStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

            executor.submit(() -> {
                assertThat(mClientServiceLocator.getAnonymousClientActivator()).isNotNull();
                assertThat(mClientServiceLocator.getModulesController()).isNotNull();
                assertThat(mClientServiceLocator.getExtraMetaInfoRetriever(context)).isNotNull();
                assertThat(mClientServiceLocator.getClientMigrationApiLevel(context)).isEqualTo(42L);
                return mClientServiceLocator.getScreenInfoRetriever();
            }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return null;
        };

        mClientServiceLocator.getMultiProcessSafeUuidProvider(context);

        assertThat(concurrentStorage.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .isSameAs(mClientServiceLocator.getPreferencesClientDbStorage(context));
        assertThat(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed()).hasSize(2);
        assertThat(clientMigrationManagerMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        verify(activityAppearedListener).registerListener(mClientServiceLocator.getScreenInfoRetriever());
    }

    @Test
    public void storageGetterCompletesWhileUuidProviderIsBeingCreated() {
        onUuidProviderConstruction = () -> {
            PreferencesClientDbStorage storage =
                preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed().get(1);
            assertThat(executor.submit(() -> mClientServiceLocator.getPreferencesClientDbStorage(context))
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isSameAs(storage);
            return null;
        };

        mClientServiceLocator.getMultiProcessSafeUuidProvider(context);
    }

    @Test
    public void otherGettersCompleteWhileStartupParamsAreBeingCreated() {
        try (MockedConstruction<StartupParams> construction = mockConstruction(StartupParams.class, (mock, args) -> {
            executor.submit(() -> {
                assertThat(mClientServiceLocator.getPreferencesClientDbStorage(context))
                    .isSameAs(args.arguments().get(0));
                assertThat(mClientServiceLocator.getMultiProcessSafeUuidProvider(context))
                    .isSameAs(args.arguments().get(1));
                assertThat(mClientServiceLocator.getModulesController()).isNotNull();
                assertThat(mClientServiceLocator.getExtraMetaInfoRetriever(context)).isNotNull();
                assertThat(mClientServiceLocator.getScreenInfoRetriever()).isNotNull();
            }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        })) {
            assertThat(mClientServiceLocator.getStartupParams(context))
                .isSameAs(construction.constructed().get(0));
        }
    }

    @Test
    public void concurrentFirstUuidLookupsReturnSameProvider() throws Exception {
        Callable<MultiProcessSafeUuidProvider> lookup =
            () -> mClientServiceLocator.getMultiProcessSafeUuidProvider(context);
        AtomicReference<Future<MultiProcessSafeUuidProvider>> concurrentLookup = new AtomicReference<>();
        onUuidProviderConstruction = () -> {
            concurrentLookup.set(startLookupAndAwaitContention(
                () -> lookupWithMockedConstruction(MultiProcessSafeUuidProvider.class, lookup),
                "getMultiProcessSafeUuidProvider"
            ));
            return null;
        };

        MultiProcessSafeUuidProvider first = lookup.call();

        assertThat(concurrentLookup.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(first);
        assertThat(multiProcessSafeUuidProviderMockedConstructionRule.getConstructionMock().constructed())
            .containsExactly(first);
    }

    @Test
    public void concurrentFirstStartupParamsLookupsReturnSameInstance() throws Exception {
        Callable<StartupParams> lookup = () -> mClientServiceLocator.getStartupParams(context);
        AtomicReference<Future<StartupParams>> concurrentLookup = new AtomicReference<>();
        try (MockedConstruction<StartupParams> construction = mockConstruction(StartupParams.class, (mock, args) -> {
            concurrentLookup.set(startLookupAndAwaitContention(
                () -> lookupWithMockedConstruction(StartupParams.class, lookup),
                "getStartupParams"
            ));
        })) {
            StartupParams first = lookup.call();

            assertThat(concurrentLookup.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isSameAs(first);
            assertThat(construction.constructed()).containsExactly(first);
        }
    }

    @Test
    public void storageInitializationCanRetryAfterMigrationThrows() {
        IllegalStateException failure = new IllegalStateException("migration failed");
        AtomicBoolean firstAttempt = new AtomicBoolean(true);
        migrationAnswer = invocation -> {
            if (firstAttempt.getAndSet(false)) {
                throw failure;
            }
            return null;
        };

        assertThatThrownBy(() -> mClientServiceLocator.getPreferencesClientDbStorage(context))
            .isSameAs(failure);
        assertThat(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);

        assertThat(mClientServiceLocator.getPreferencesClientDbStorage(context))
            .isSameAs(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed().get(1));
        assertThat(preferencesClientDbStorageMockedConstructionRule.getConstructionMock().constructed()).hasSize(2);
        assertThat(clientMigrationManagerMockedConstructionRule.getConstructionMock().constructed()).hasSize(2);
        assertThat(clientStorageFactoryMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
    }

    @Test
    public void getAppMetricaFacadeProvider() {
        assertThat(mClientServiceLocator.getAppMetricaFacadeProvider())
            .isEqualTo(appMetricaFacadeProviderMockedConstructionRule.getConstructionMock().constructed().get(0));
        assertThat(appMetricaFacadeProviderMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(appMetricaFacadeProviderMockedConstructionRule.getArgumentInterceptor().flatArguments()).isEmpty();
    }

    @Test
    public void getFirstLaunchDetector() {
        assertThat(mClientServiceLocator.getFirstLaunchDetector())
            .isEqualTo(firstLaunchDetectorMockedConstructionRule.getConstructionMock().constructed().get(0));
        assertThat(firstLaunchDetectorMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(firstLaunchDetectorMockedConstructionRule.getArgumentInterceptor().flatArguments()).isEmpty();
    }

    @Test
    public void getClientConfigSerializer() {
        assertThat(mClientServiceLocator.getClientConfigSerializer())
            .isEqualTo(mClientServiceLocator.getClientConfigSerializer())
            .isEqualTo(clientConfigSerializerMockedConstructionRule.getConstructionMock().constructed().get(0));
        assertThat(clientConfigSerializerMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(clientConfigSerializerMockedConstructionRule.getArgumentInterceptor().flatArguments()).isEmpty();
    }

    @Test
    public void getAnonymousClientActivator() {
        assertThat(mClientServiceLocator.getAnonymousClientActivator())
            .isSameAs(mClientServiceLocator.getAnonymousClientActivator())
            .isEqualTo(anonymousClientActivatorMockedConstructionRule.getConstructionMock().constructed().get(0));
        assertThat(anonymousClientActivatorMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(anonymousClientActivatorMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .containsExactly(
                mClientServiceLocator.getAppMetricaFacadeProvider(),
                mClientServiceLocator.getSessionsTrackingManager(),
                mClientServiceLocator.getClientExecutorProvider()
            );
    }

    @Test
    public void getAppMetricaServiceProcessDetector() {
        assertThat(mClientServiceLocator.getAppMetricaServiceProcessDetector())
            .isEqualTo(
                appMetricaServiceProcessDetectorMockedConstructionRule.getConstructionMock().constructed().get(0)
            );
        assertThat(appMetricaServiceProcessDetectorMockedConstructionRule.getConstructionMock().constructed())
            .hasSize(1);
        assertThat(appMetricaServiceProcessDetectorMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .isEmpty();
    }

    @Test
    public void getExtraMetaInfoRetriever() {
        assertThat(mClientServiceLocator.getExtraMetaInfoRetriever(context))
            .isSameAs(mClientServiceLocator.getExtraMetaInfoRetriever(context))
            .isEqualTo(extraMetaInfoRetrieverMockedConstructionRule.getConstructionMock().constructed().get(0));
        assertThat(extraMetaInfoRetrieverMockedConstructionRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(extraMetaInfoRetrieverMockedConstructionRule.getArgumentInterceptor().flatArguments())
            .containsExactly(context);
    }

    @Test
    public void getServiceDescriptionProvider() {
        assertThat(mClientServiceLocator.getServiceDescriptionProvider())
            .isSameAs(mClientServiceLocator.getServiceDescriptionProvider())
            .isEqualTo(defaultServiceDescriptionProviderRule.getConstructionMock().constructed().get(0));
        assertThat(defaultServiceDescriptionProviderRule.getConstructionMock().constructed()).hasSize(1);
        assertThat(defaultServiceDescriptionProviderRule.getArgumentInterceptor().flatArguments()).isEmpty();
    }

    @Test
    public void overrideServiceDescriptionProvider() {
        final ServiceDescriptionProvider serviceDescriptionProvider = mock();
        mClientServiceLocator.overrideServiceDescriptionProvider(serviceDescriptionProvider);
        assertThat(mClientServiceLocator.getServiceDescriptionProvider()).isSameAs(serviceDescriptionProvider);
    }

    private <T> Future<T> startLookupAndAwaitContention(Callable<T> lookup, String getterName)
        throws InterruptedException {
        CountDownLatch lookupStarted = new CountDownLatch(1);
        AtomicReference<Thread> lookupThread = new AtomicReference<>();
        Future<T> result = executor.submit(() -> {
            lookupThread.set(Thread.currentThread());
            lookupStarted.countDown();
            return lookup.call();
        });
        assertThat(lookupStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

        Thread contender = lookupThread.get();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!result.isDone() && deadline - System.nanoTime() > 0) {
            if (contender.getState() == Thread.State.BLOCKED) {
                StackTraceElement[] frames = contender.getStackTrace();
                if (frames.length > 0
                    && frames[0].getClassName().equals(ClientServiceLocator.class.getName())
                    && frames[0].getMethodName().equals(getterName)
                    && contender.getState() == Thread.State.BLOCKED) {
                    return result;
                }
            }
            Thread.yield();
        }
        throw new AssertionError(getterName + " did not wait for the first lookup");
    }

    private static <T> T lookupWithMockedConstruction(Class<T> componentClass, Callable<T> lookup) throws Exception {
        try (MockedConstruction<T> construction = mockConstruction(componentClass)) {
            T component = lookup.call();
            assertThat(construction.constructed()).isEmpty();
            return component;
        }
    }
}
