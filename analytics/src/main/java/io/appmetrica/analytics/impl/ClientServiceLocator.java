package io.appmetrica.analytics.impl;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import io.appmetrica.analytics.impl.client.connection.DefaultServiceDescriptionProvider;
import io.appmetrica.analytics.impl.client.connection.ServiceDescriptionProvider;
import io.appmetrica.analytics.impl.crash.jvm.client.TechnicalCrashProcessorFactory;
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
import io.appmetrica.analytics.impl.utils.FirstLaunchDetector;
import io.appmetrica.analytics.impl.utils.AppMetricaServiceProcessDetector;
import io.appmetrica.analytics.impl.utils.process.CurrentProcessDetector;
import io.appmetrica.analytics.impl.utils.executors.ClientExecutorProvider;
import io.appmetrica.analytics.impl.utils.process.ProcessNameProvider;

public class ClientServiceLocator {

    private volatile static ClientServiceLocator sHolder;

    public static void init() {
        if (sHolder == null) {
            synchronized (ClientServiceLocator.class) {
                if (sHolder == null) {
                    sHolder = new ClientServiceLocator();
                }
            }
        }
    }

    public static ClientServiceLocator getInstance() {
        init();
        return sHolder;
    }

    // Nested initialization follows the order StartupParams -> UUID -> client storage.
    private final Object startupParamsLock = new Object();
    private final Object uuidProviderLock = new Object();
    private final Object clientStorageLock = new Object();

    private final Object lightweightComponentsLock = new Object();
    private final Object screenInfoLock = new Object();

    @NonNull
    private final CurrentProcessDetector currentProcessDetector;
    @NonNull
    private final PreActivationConfigurator preActivationConfigurator;
    @NonNull
    private final ErrorEnvironment errorEnvironment = new ErrorEnvironment();
    @NonNull
    private final ClientExecutorProvider clientExecutorProvider;
    @NonNull
    private final AppMetricaServiceDelayHandler appMetricaServiceDelayHandler;
    @NonNull
    private final ActivityLifecycleManager activityLifecycleManager;
    @NonNull
    private final SessionsTrackingManager sessionsTrackingManager;
    @NonNull
    private final ContextAppearedListener contextAppearedListener;
    @NonNull
    private final ActivityAppearedListener activityAppearedListener;
    @Nullable
    private volatile ReporterLifecycleListener reporterLifecycleListener;
    @NonNull
    private final TechnicalCrashProcessorFactory crashProcessorFactory;
    @Nullable
    private volatile MultiProcessSafeUuidProvider multiProcessSafeUuidProvider;
    @NonNull
    private final AppMetricaCoreComponentsProvider appMetricaCoreComponentsProvider;
    @Nullable
    private volatile ClientModulesController modulesController;
    @NonNull
    private final ModuleEntryPointsRegister moduleEntryPointsRegister = new ModuleEntryPointsRegister();
    @Nullable
    private volatile PreferencesClientDbStorage preferencesClientDbStorage;
    @Nullable
    private volatile PreferencesClientDbStorage preferencesClientDbStorageForMigration;
    @Nullable
    private ScreenInfoRetriever screenInfoRetriever;
    @NonNull
    private final AppMetricaFacadeProvider appMetricaFacadeProvider = new AppMetricaFacadeProvider();
    @NonNull
    private final AppMetricaServiceProcessDetector appMetricaServiceProcessDetector =
        new AppMetricaServiceProcessDetector();
    @NonNull
    private final FirstLaunchDetector firstLaunchDetector = new FirstLaunchDetector();
    @NonNull
    private final ClientConfigSerializer clientConfigSerializer = new ClientConfigSerializer();
    @NonNull
    private final AnonymousClientActivator anonymousClientActivator;
    @Nullable
    private volatile ExtraMetaInfoRetriever extraMetaInfoRetriever;
    @NonNull
    private volatile ServiceDescriptionProvider serviceDescriptionProvider = new DefaultServiceDescriptionProvider();
    @Nullable
    private volatile ClientStorageFactory storageFactory;
    @Nullable
    private volatile StartupParams startupParams;

    private ClientServiceLocator() {
        this(new CurrentProcessDetector(), new ActivityLifecycleManager(), new ClientExecutorProvider());
    }

    private ClientServiceLocator(
        @NonNull CurrentProcessDetector currentProcessDetector,
        @NonNull ActivityLifecycleManager activityLifecycleManager,
        @NonNull ClientExecutorProvider clientExecutorProvider
    ) {
        this(
            currentProcessDetector,
            activityLifecycleManager,
            clientExecutorProvider,
            new ActivityAppearedListener(activityLifecycleManager)
        );
    }

    private ClientServiceLocator(
        @NonNull CurrentProcessDetector currentProcessDetector,
        @NonNull ActivityLifecycleManager activityLifecycleManager,
        @NonNull ClientExecutorProvider clientExecutorProvider,
        @NonNull ActivityAppearedListener activityAppearedListener
    ) {
        this(
            currentProcessDetector,
            new PreActivationConfigurator(),
            clientExecutorProvider,
            activityAppearedListener,
            new AppMetricaServiceDelayHandler(currentProcessDetector),
            activityLifecycleManager,
            new SessionsTrackingManager(
                activityLifecycleManager,
                activityAppearedListener
            ),
            new ContextAppearedListener(activityLifecycleManager),
            new TechnicalCrashProcessorFactory(),
            new AppMetricaCoreComponentsProvider()
        );
    }

    @VisibleForTesting
    ClientServiceLocator(
        @NonNull CurrentProcessDetector currentProcessDetector,
        @NonNull PreActivationConfigurator preActivationConfigurator,
        @NonNull ClientExecutorProvider clientExecutorProvider,
        @NonNull ActivityAppearedListener activityAppearedListener,
        @NonNull AppMetricaServiceDelayHandler appMetricaServiceDelayHandler,
        @NonNull ActivityLifecycleManager activityLifecycleManager,
        @NonNull SessionsTrackingManager sessionsTrackingManager,
        @NonNull ContextAppearedListener contextAppearedListener,
        @NonNull TechnicalCrashProcessorFactory crashProcessorFactory,
        @NonNull AppMetricaCoreComponentsProvider appMetricaCoreComponentsProvider
    ) {
        this.currentProcessDetector = currentProcessDetector;
        this.preActivationConfigurator = preActivationConfigurator;
        this.clientExecutorProvider = clientExecutorProvider;
        this.activityAppearedListener = activityAppearedListener;
        this.appMetricaServiceDelayHandler = appMetricaServiceDelayHandler;
        this.activityLifecycleManager = activityLifecycleManager;
        this.sessionsTrackingManager = sessionsTrackingManager;
        this.contextAppearedListener = contextAppearedListener;
        this.crashProcessorFactory = crashProcessorFactory;
        this.appMetricaCoreComponentsProvider = appMetricaCoreComponentsProvider;
        this.anonymousClientActivator = new AnonymousClientActivator(
            appMetricaFacadeProvider,
            sessionsTrackingManager,
            clientExecutorProvider
        );
    }

    @NonNull
    public ProcessNameProvider getProcessNameProvider() {
        return currentProcessDetector;
    }

    @NonNull
    public CurrentProcessDetector getCurrentProcessDetector() {
        return currentProcessDetector;
    }

    @NonNull
    public PreActivationConfigurator getPreActivationConfigurator() {
        return preActivationConfigurator;
    }

    @NonNull
    public ErrorEnvironment getErrorEnvironment() {
        return errorEnvironment;
    }

    @NonNull
    public ClientExecutorProvider getClientExecutorProvider() {
        return clientExecutorProvider;
    }

    @NonNull
    public AppMetricaServiceDelayHandler getAppMetricaServiceDelayHandler() {
        return appMetricaServiceDelayHandler;
    }

    @NonNull
    public ActivityLifecycleManager getActivityLifecycleManager() {
        return activityLifecycleManager;
    }

    @NonNull
    public SessionsTrackingManager getSessionsTrackingManager() {
        return sessionsTrackingManager;
    }

    @NonNull
    public ContextAppearedListener getContextAppearedListener() {
        return contextAppearedListener;
    }

    @NonNull
    public ActivityAppearedListener getActivityAppearedListener() {
        return activityAppearedListener;
    }

    @NonNull
    public ScreenInfoRetriever getScreenInfoRetriever() {
        synchronized (screenInfoLock) {
            if (screenInfoRetriever == null) {
                ScreenInfoRetriever retriever = new ScreenInfoRetriever();
                activityAppearedListener.registerListener(retriever);
                screenInfoRetriever = retriever;
            }
            return screenInfoRetriever;
        }
    }

    @Nullable
    public ReporterLifecycleListener getReporterLifecycleListener() {
        return reporterLifecycleListener;
    }

    public void registerReporterLifecycleListener(
        @NonNull final ReporterLifecycleListener listener
    ) {
        this.reporterLifecycleListener = listener;
    }

    @NonNull
    public TechnicalCrashProcessorFactory getCrashProcessorFactory() {
        return crashProcessorFactory;
    }

    @NonNull
    public MultiProcessSafeUuidProvider getMultiProcessSafeUuidProvider(@NonNull Context context) {
        MultiProcessSafeUuidProvider local = multiProcessSafeUuidProvider;
        if (local == null) {
            synchronized (uuidProviderLock) {
                local = multiProcessSafeUuidProvider;
                if (local == null) {
                    local = new MultiProcessSafeUuidProvider(
                        context,
                        new UuidFromClientPreferencesImporter(getPreferencesClientDbStorage(context))
                    );
                    multiProcessSafeUuidProvider = local;
                }
            }
        }
        return local;
    }

    @NonNull
    public AppMetricaCoreComponentsProvider getAppMetricaCoreComponentsProvider() {
        return appMetricaCoreComponentsProvider;
    }

    @NonNull
    public ModuleEntryPointsRegister getModuleEntryPointsRegister() {
        return moduleEntryPointsRegister;
    }

    @NonNull
    public ClientModulesController getModulesController() {
        ClientModulesController local = modulesController;
        if (local == null) {
            synchronized (lightweightComponentsLock) {
                local = modulesController;
                if (local == null) {
                    local = new ClientModulesController();
                    modulesController = local;
                }
            }
        }
        return local;
    }

    @NonNull
    public PreferencesClientDbStorage getPreferencesClientDbStorage(@NonNull Context context) {
        PreferencesClientDbStorage local = preferencesClientDbStorage;
        if (local == null) {
            synchronized (clientStorageLock) {
                local = preferencesClientDbStorage;
                if (local == null) {
                    ClientStorageFactory factory = getStorageFactory(context);

                    // Run migration using raw helper
                    new ClientMigrationManager(getPreferencesClientDbStorageForMigration(context))
                        .checkMigration(context);

                    // Create wrapped helper after migration
                    local = new PreferencesClientDbStorage(factory.getClientDbHelper(context));
                    preferencesClientDbStorage = local;
                }
            }
        }
        return local;
    }

    @NonNull
    public StartupParams getStartupParams(@NonNull Context context) {
        StartupParams local = startupParams;
        if (local == null) {
            synchronized (startupParamsLock) {
                local = startupParams;
                if (local == null) {
                    local = new StartupParams(
                        getPreferencesClientDbStorage(context),
                        getMultiProcessSafeUuidProvider(context)
                    );
                    startupParams = local;
                }
            }
        }
        return local;
    }

    public long getClientMigrationApiLevel(@NonNull Context context) {
        return getPreferencesClientDbStorageForMigration(context).getClientApiLevel(0);
    }

    @NonNull
    private ClientStorageFactory getStorageFactory(@NonNull Context context) {
        ClientStorageFactory local = storageFactory;
        if (local == null) {
            synchronized (clientStorageLock) {
                local = storageFactory;
                if (local == null) {
                    OuterStoragePathProvider outerStoragePathProvider = new OuterStoragePathProvider();
                    local = new ClientStorageFactory(outerStoragePathProvider.getPath(context));
                    storageFactory = local;
                }
            }
        }
        return local;
    }

    @NonNull
    private PreferencesClientDbStorage getPreferencesClientDbStorageForMigration(@NonNull Context context) {
        PreferencesClientDbStorage local = preferencesClientDbStorageForMigration;
        if (local == null) {
            synchronized (clientStorageLock) {
                local = preferencesClientDbStorageForMigration;
                if (local == null) {
                    ClientStorageFactory factory = getStorageFactory(context);

                    local = new PreferencesClientDbStorage(factory.getClientDbHelperForMigration(context));
                    preferencesClientDbStorageForMigration = local;
                }
            }
        }
        return local;
    }

    @NonNull
    public AppMetricaFacadeProvider getAppMetricaFacadeProvider() {
        return appMetricaFacadeProvider;
    }

    @NonNull
    public AppMetricaServiceProcessDetector getAppMetricaServiceProcessDetector() {
        return appMetricaServiceProcessDetector;
    }

    @NonNull
    public FirstLaunchDetector getFirstLaunchDetector() {
        return firstLaunchDetector;
    }

    @NonNull
    public ClientConfigSerializer getClientConfigSerializer() {
        return clientConfigSerializer;
    }

    @NonNull
    public AnonymousClientActivator getAnonymousClientActivator() {
        return anonymousClientActivator;
    }

    @NonNull
    public ExtraMetaInfoRetriever getExtraMetaInfoRetriever(@NonNull Context context) {
        ExtraMetaInfoRetriever local = extraMetaInfoRetriever;
        if (local == null) {
            synchronized (lightweightComponentsLock) {
                local = extraMetaInfoRetriever;
                if (local == null) {
                    local = new ExtraMetaInfoRetriever(context);
                    extraMetaInfoRetriever = local;
                }
            }
        }
        return local;
    }

    public void overrideServiceDescriptionProvider(@NonNull ServiceDescriptionProvider serviceDescriptionProvider) {
        this.serviceDescriptionProvider = serviceDescriptionProvider;
    }

    @NonNull
    public ServiceDescriptionProvider getServiceDescriptionProvider() {
        return serviceDescriptionProvider;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    public static void setInstance(@Nullable ClientServiceLocator clientServiceLocator) {
        sHolder = clientServiceLocator;
    }

    @VisibleForTesting
    public void setModulesController(@NonNull ClientModulesController modulesController) {
        this.modulesController = modulesController;
    }
}
