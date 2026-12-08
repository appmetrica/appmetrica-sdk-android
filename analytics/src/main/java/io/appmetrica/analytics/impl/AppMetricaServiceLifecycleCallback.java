package io.appmetrica.analytics.impl;

import android.content.Intent;
import android.content.res.Configuration;
import androidx.annotation.Nullable;
import io.appmetrica.analytics.impl.service.ServiceConnectionData;

public interface AppMetricaServiceLifecycleCallback {

    void onCreate();

    void onStart(final Intent intent, final int startId);

    void onStartCommand(final Intent intent, final int flags, final int startId);

    void onBind(@Nullable ServiceConnectionData connection);

    void onRebind(@Nullable ServiceConnectionData connection);

    void onUnbind(@Nullable ServiceConnectionData connection);

    void onDestroy();

    void onConfigurationChanged(Configuration newConfig);

}
