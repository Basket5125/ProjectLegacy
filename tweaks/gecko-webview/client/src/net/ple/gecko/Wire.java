package net.ple.gecko;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * The messages between an app's WebViews and the engine, both ways: a name, a {@link Bundle} and sometimes a binder.
 * The engine app compiles this same file. {@code post} does not wait, {@code call} waits for the answer.
 */
public abstract class Wire extends Binder {
    private static final String NAME = "net.ple.gecko.Wire";
    private static final int CALL = IBinder.FIRST_CALL_TRANSACTION;
    private static final int POST = CALL + 1;

    /** Runs on a binder thread. */
    protected abstract Bundle handle(String op, Bundle b, IBinder binder) throws Exception;

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code != CALL && code != POST) {
            return super.onTransact(code, data, reply, flags);
        }
        data.enforceInterface(NAME);
        String op = data.readString();
        IBinder binder = data.readStrongBinder();
        Bundle b = data.readBundle(Wire.class.getClassLoader());
        Bundle answer = null;
        try {
            answer = handle(op, b, binder);
        } catch (Exception e) {
            android.util.Log.w("PLe-webview", op + " failed", e);
        }
        if (code == CALL && reply != null) {
            reply.writeNoException();
            reply.writeBundle(answer);
        }
        return true;
    }

    public static Bundle call(IBinder to, String op, Bundle b) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            write(data, op, b, null);
            to.transact(CALL, data, reply, 0);
            reply.readException();
            return reply.readBundle(Wire.class.getClassLoader());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public static void post(IBinder to, String op, Bundle b, IBinder binder) throws RemoteException {
        Parcel data = Parcel.obtain();
        try {
            write(data, op, b, binder);
            to.transact(POST, data, null, FLAG_ONEWAY);
        } finally {
            data.recycle();
        }
    }

    private static void write(Parcel data, String op, Bundle b, IBinder binder) {
        data.writeInterfaceToken(NAME);
        data.writeString(op);
        data.writeStrongBinder(binder);
        data.writeBundle(b);
    }
}
