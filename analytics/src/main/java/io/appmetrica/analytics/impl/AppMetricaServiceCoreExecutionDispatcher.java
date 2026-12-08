package io.appmetrica.analytics.impl;

import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import io.appmetrica.analytics.coreapi.internal.executors.ICommonExecutor;
import io.appmetrica.analytics.coreutils.internal.executors.SafeRunnable;
import io.appmetrica.analytics.impl.service.AppMetricaConnectionConstants;
import io.appmetrica.analytics.impl.service.ServiceConnectionData;
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger;

public class AppMetricaServiceCoreExecutionDispatcher implements AppMetricaServiceDataReceiver {
    private static final String TAG = "[AppMetricaCoreExecutionDispatcher]";

    private ICommonExecutor mCoreExecutor;
    private AppMetricaServiceCore mAppMetricaServiceCore;
    private boolean shouldExecuteOnCreate = false;

    public AppMetricaServiceCoreExecutionDispatcher(@NonNull AppMetricaServiceCore appMetricaServiceCore) {
        this(
            GlobalServiceLocator.getInstance().getServiceExecutorProvider().getMetricaCoreExecutor(),
            appMetricaServiceCore
        );
    }

    public synchronized void onCreate() {
        DebugLogger.INSTANCE.info(TAG, "Post onCreate");
        shouldExecuteOnCreate = true;
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                synchronized (AppMetricaServiceCoreExecutionDispatcher.this) {
                    if (!shouldExecuteOnCreate) {
                        return;
                    }
                }
                mAppMetricaServiceCore.onCreate();
            }
        });
    }

    public void onStart(final Intent intent, final int startId) {
        DebugLogger.INSTANCE.info(TAG, "Post onStart");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                mAppMetricaServiceCore.onStart(intent, startId);
            }
        });
    }

    public void onStartCommand(final Intent intent, final int flags, final int startId) {
        DebugLogger.INSTANCE.info(TAG, "Post onStartCommand");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                mAppMetricaServiceCore.onStartCommand(intent, flags, startId);
            }
        });
    }

    public void onBind(@Nullable String action, @Nullable Uri uri, @Nullable Bundle extras) {
        DebugLogger.INSTANCE.info(TAG, "Post onBind");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                mAppMetricaServiceCore.onBind(new ServiceConnectionData(action, uri, readScreenSize(extras)));
            }
        });
    }

    public void onRebind(@Nullable String action, @Nullable Uri uri, @Nullable Bundle extras) {
        DebugLogger.INSTANCE.info(TAG, "Post onRebind");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                mAppMetricaServiceCore.onRebind(new ServiceConnectionData(action, uri, readScreenSize(extras)));
            }
        });
    }

    public void onUnbind(@Nullable String action, @Nullable Uri uri) {
        DebugLogger.INSTANCE.info(TAG, "Post onUnbind");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() {
                mAppMetricaServiceCore.onUnbind(new ServiceConnectionData(action, uri));
            }
        });
    }

    @Nullable
    private String readScreenSize(@Nullable Bundle extras) {
        if (extras == null) {
            return null;
        }
        try {
            return extras.getString(AppMetricaConnectionConstants.EXTRA_SCREEN_SIZE);
        } catch (Throwable e) {
            DebugLogger.INSTANCE.error(TAG, e);
            return null;
        }
    }

    public void onDestroy() {
        DebugLogger.INSTANCE.info(TAG, "Post onDestroy on the same thread");
        mCoreExecutor.removeAll();
        synchronized (this) {
            shouldExecuteOnCreate = false;
        }
        mAppMetricaServiceCore.onDestroy();
    }

    @Override
    public void reportData(final int type, final Bundle data) {
        DebugLogger.INSTANCE.info(TAG, "Post reportEvent. Type: %d", type);
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() throws Exception {
                mAppMetricaServiceCore.reportData(type, data);
            }
        });
    }

    @Override
    public void resumeUserSession(@NonNull final Bundle data) {
        DebugLogger.INSTANCE.info(TAG, "Post resumeUserSession");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() throws Exception {
                mAppMetricaServiceCore.resumeUserSession(data);
            }
        });
    }

    @Override
    public void pauseUserSession(@NonNull final Bundle data) {
        DebugLogger.INSTANCE.info(TAG, "Post pauseUserSession");
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() throws Exception {
                mAppMetricaServiceCore.pauseUserSession(data);
            }
        });
    }

    public void onConfigurationChanged(@NonNull final Configuration newConfig) {
        mCoreExecutor.post(new SafeRunnable() {
            @Override
            public void runSafety() throws Exception {
                mAppMetricaServiceCore.onConfigurationChanged(newConfig);
            }
        });
    }

    @VisibleForTesting
    AppMetricaServiceCoreExecutionDispatcher(
        @NonNull ICommonExecutor coreExecutor,
        @NonNull AppMetricaServiceCore appMetricaServiceCore
    ) {
        mCoreExecutor = coreExecutor;
        mAppMetricaServiceCore = appMetricaServiceCore;
    }
}
