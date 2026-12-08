package io.appmetrica.analytics.impl;

import android.os.Bundle;
import androidx.annotation.NonNull;

public interface AppMetricaServiceDataReceiver {

    void reportData(int type, Bundle data);

    void resumeUserSession(@NonNull Bundle data);

    void pauseUserSession(@NonNull Bundle data);
}
