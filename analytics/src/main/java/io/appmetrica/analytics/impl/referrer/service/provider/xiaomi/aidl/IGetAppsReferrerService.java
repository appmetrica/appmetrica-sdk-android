// @formatter:off
//CHECKSTYLE:OFF
/*
 * This file is generated from third-party AIDL sources.
 * DO NOT EDIT MANUALLY.
 *
 * Source AIDL dir: aidl/xiaomi-referrer
 * Original package (used as Binder DESCRIPTOR): com.miui.referrer
 *
 * To regenerate, run:
 *   ./gradlew :analytics:generateThirdPartyAidl
 */
package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl;
/**
 * @see io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.XiaomiReferrerService
 * @see io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
 * @see https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2292
 */
public interface IGetAppsReferrerService extends android.os.IInterface
{
  /** Default implementation for IGetAppsReferrerService. */
  public static class Default implements io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
  {
    @Override public android.os.Bundle referrerBundle(android.os.Bundle request) throws android.os.RemoteException
    {
      return null;
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
  {
    /** Construct the stub and attach it to the interface. */
    @SuppressWarnings("this-escape")
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService interface,
     * generating a proxy if needed.
     */
    public static io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService))) {
        return ((io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService)iin);
      }
      return new io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService.Stub.Proxy(obj);
    }
    @Override public android.os.IBinder asBinder()
    {
      return this;
    }
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException
    {
      if (code >= android.os.IBinder.FIRST_CALL_TRANSACTION && code <= android.os.IBinder.LAST_CALL_TRANSACTION) {
        data.enforceInterface(DESCRIPTOR);
      }
      switch (code)
      {
        case TRANSACTION_referrerBundle:
        {
          android.os.Bundle _arg0;
          _arg0 = _Parcel.readTypedObject(data, android.os.Bundle.CREATOR);
          android.os.Bundle _result = this.referrerBundle(_arg0);
          reply.writeNoException();
          _Parcel.writeTypedObject(reply, _result, android.os.Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
          break;
        }
        default:
        {
          return super.onTransact(code, data, reply, flags);
        }
      }
      return true;
    }
    private static final class Proxy implements io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.aidl.IGetAppsReferrerService
    {
      private android.os.IBinder mRemote;
      Proxy(android.os.IBinder remote)
      {
        mRemote = remote;
      }
      @Override public android.os.IBinder asBinder()
      {
        return mRemote;
      }
      public final java.lang.String getInterfaceDescriptor()
      {
        return DESCRIPTOR;
      }
      @Override public android.os.Bundle referrerBundle(android.os.Bundle request) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        android.os.Bundle _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _Parcel.writeTypedObject(_data, request, 0);
          boolean _status = mRemote.transact(Stub.TRANSACTION_referrerBundle, _data, _reply, 0);
          _reply.readException();
          _result = _Parcel.readTypedObject(_reply, android.os.Bundle.CREATOR);
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
    }
    static final int TRANSACTION_referrerBundle = (android.os.IBinder.FIRST_CALL_TRANSACTION + 0);
  }
  /** @hide */
  public static final java.lang.String DESCRIPTOR = "com.miui.referrer.IGetAppsReferrerService";
  public android.os.Bundle referrerBundle(android.os.Bundle request) throws android.os.RemoteException;
  /** @hide */
  static class _Parcel {
    static private <T> T readTypedObject(
        android.os.Parcel parcel,
        android.os.Parcelable.Creator<T> c) {
      if (parcel.readInt() != 0) {
          return c.createFromParcel(parcel);
      } else {
          return null;
      }
    }
    static private <T extends android.os.Parcelable> void writeTypedObject(
        android.os.Parcel parcel, T value, int parcelableFlags) {
      if (value != null) {
        parcel.writeInt(1);
        value.writeToParcel(parcel, parcelableFlags);
      } else {
        parcel.writeInt(0);
      }
    }
  }
}
//CHECKSTYLE:ON
