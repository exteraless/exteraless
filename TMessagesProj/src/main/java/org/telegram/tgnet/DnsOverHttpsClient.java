package org.telegram.tgnet;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.RemoteException;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Client of the helper process that performs the HTTPS requests of the default DNS bootstrap
 * (DnsOverHttpsService).
 *
 * Why a separate process: initializing the platform's default SSLContext (Conscrypt) crashes natively on some ROMs,
 * and a SIGSEGV inside the app's own process kills the app. The helper runs that initialization; when it dies, the
 * binder call fails here like any other failed request, and the callers fall back to the system DNS (GoogleDnsLoadTask
 * to MozillaDnsLoadTask, then the native tgnet system resolution).
 *
 * A helper death is remembered for a cooldown (DnsOverHttpsCooldown): on a device where the TLS stack is broken the
 * lookup stays off instead of crashing a helper process on every DNS bootstrap. A successful request clears it.
 */
public final class DnsOverHttpsClient {

    /** The result of one HTTPS request: the body and its Date header (seconds), or an error description. */
    public static final class Response {
        public final byte[] body;
        public final long date;
        public final String error;

        private Response(byte[] body, long date, String error) {
            this.body = body;
            this.date = date;
            this.error = error;
        }

        static Response error(String message) {
            return new Response(null, 0L, message);
        }

        public boolean isSuccess() {
            return body != null;
        }
    }

    private static final String PREFS = "mainconfig";
    private static final String KEY_LAST_CRASH = "dohHelperLastCrash";
    private static final long BIND_TIMEOUT_MS = 10_000L;

    private DnsOverHttpsClient() {
    }

    /** Whether the last helper death is still in cooldown; callers skip the DoH tasks and use the system DNS. */
    public static boolean isBlocked() {
        return DnsOverHttpsCooldown.isBlocked(lastCrash(), System.currentTimeMillis());
    }

    /**
     * GET {@code url} through the helper process. Never throws for network, TLS or helper failures: the response
     * carries the error instead.
     */
    public static Response fetch(String url, String userAgent, String accept, String host, int connectTimeoutMs, int readTimeoutMs) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return Response.error("no application context");
        }
        if (isBlocked()) {
            return Response.error("disabled after a recent crash of the DNS helper process");
        }

        final IDnsOverHttps[] remote = new IDnsOverHttps[1];
        final CountDownLatch connected = new CountDownLatch(1);
        final AtomicBoolean died = new AtomicBoolean(false);
        final AtomicBoolean unbound = new AtomicBoolean(false);
        final ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                remote[0] = IDnsOverHttps.Stub.asInterface(binder);
                connected.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                died.set(true);
                connected.countDown();
            }

            @Override
            public void onBindingDied(ComponentName name) {
                died.set(true);
                connected.countDown();
            }

            @Override
            public void onNullBinding(ComponentName name) {
                died.set(true);
                connected.countDown();
            }
        };

        boolean bound;
        try {
            bound = context.bindService(new Intent(context, DnsOverHttpsService.class), connection, Context.BIND_AUTO_CREATE);
        } catch (Throwable e) {
            return Response.error("bind failed: " + e);
        }
        if (!bound) {
            return Response.error("bind refused");
        }
        try {
            if (!connected.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                return Response.error("DNS helper process did not start in time");
            }
            IDnsOverHttps service = remote[0];
            if (died.get() || service == null) {
                recordCrash();
                return Response.error("DNS helper process died while starting");
            }
            try {
                Bundle result = service.fetch(url, userAgent, accept, host, connectTimeoutMs, readTimeoutMs);
                byte[] body = result != null ? result.getByteArray("body") : null;
                if (body != null) {
                    clearCrash();
                    return new Response(body, result.getLong("date", 0L), null);
                }
                String error = result != null ? result.getString("error") : null;
                return Response.error(error != null ? "DNS helper request failed: " + error : "DNS helper returned an empty response");
            } catch (DeadObjectException e) {
                recordCrash();
                return Response.error("DNS helper process died during the request");
            } catch (RemoteException e) {
                recordCrash();
                return Response.error("DNS helper process failed: " + e);
            } catch (RuntimeException e) {
                return Response.error("DNS helper request failed: " + e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Response.error("interrupted");
        } finally {
            unbind(context, connection, unbound);
        }
    }

    private static void unbind(Context context, ServiceConnection connection, AtomicBoolean unbound) {
        if (!unbound.compareAndSet(false, true)) {
            return;
        }
        try {
            context.unbindService(connection);
        } catch (Throwable ignore) {
            // The system already dropped the connection (e.g. the helper process crashed).
        }
    }

    private static SharedPreferences preferences() {
        Context context = ApplicationLoader.applicationContext;
        return context == null ? null : context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static long lastCrash() {
        try {
            SharedPreferences preferences = preferences();
            return preferences != null ? preferences.getLong(KEY_LAST_CRASH, 0L) : 0L;
        } catch (Throwable e) {
            return 0L;
        }
    }

    private static void recordCrash() {
        try {
            SharedPreferences preferences = preferences();
            if (preferences != null) {
                preferences.edit().putLong(KEY_LAST_CRASH, System.currentTimeMillis()).apply();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void clearCrash() {
        try {
            SharedPreferences preferences = preferences();
            if (preferences != null && preferences.contains(KEY_LAST_CRASH)) {
                preferences.edit().remove(KEY_LAST_CRASH).apply();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}
