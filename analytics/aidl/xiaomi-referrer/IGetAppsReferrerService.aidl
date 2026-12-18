package com.miui.referrer;

import android.os.Bundle;

/**
 * @see io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.XiaomiReferrerService
 * @see io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
 * @see https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2292
 */
interface IGetAppsReferrerService {
    Bundle referrerBundle(in Bundle request);
}
