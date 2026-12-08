package io.appmetrica.analytics.impl;

import android.os.Bundle;
import androidx.annotation.NonNull;

/**
 * This class repeats after AIDL IAppMetricaService protocol.
 * When the latter is updated, the same methods should be added here.
 */
public class SelfProcessReporter {

    @NonNull
    private final AppMetricaServiceDataReceiver dataReceiver;

    public SelfProcessReporter(@NonNull AppMetricaServiceDataReceiver dataReceiver) {
        this.dataReceiver = dataReceiver;
    }

    public void reportData(int type, Bundle data) {
        dataReceiver.reportData(type, data);
    }

    public void resumeUserSession(@NonNull Bundle bundle) {
        dataReceiver.resumeUserSession(bundle);
    }

    public void pauseUserSession(@NonNull Bundle bundle) {
        dataReceiver.pauseUserSession(bundle);
    }
}
