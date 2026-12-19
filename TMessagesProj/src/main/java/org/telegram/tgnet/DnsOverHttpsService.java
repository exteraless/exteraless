package org.telegram.tgnet;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;

/**
 * Performs the HTTPS request of the default DNS bootstrap (GoogleDnsLoadTask, MozillaDnsLoadTask,
 * ResolveHostByNameTask) in its own `:dns` process.
 *
 * Opening an HTTPS connection initializes the platform's default SSLContext (Conscrypt). On some ROMs that class
 * initialization crashes the native runtime (SIGSEGV in libart/Conscrypt), which no Java try/catch can survive, so
 * doing it in the client process takes the whole app down. Here it kills only this helper process; the client sees
 * the binder die (DnsOverHttpsClient) and falls back to the system DNS, as it already does for failed requests.
 *
 * The process runs no part of the client: ApplicationLoader returns right after super.onCreate() here.
 */
public class DnsOverHttpsService extends Service {

    private static final String PROCESS_SUFFIX = ":dns";
    private static volatile String processName;

    /** Whether this is the helper process (`:dns`); any thread. */
    public static boolean isLookupProcess() {
        String name = processName;
        if (name == null) {
            try (InputStream input = new FileInputStream("/proc/self/cmdline")) {
                byte[] buffer = new byte[256];
                int length = input.read(buffer);
                int end = 0;
                while (end < Math.max(0, length) && buffer[end] != 0) {
                    end++;
                }
                name = new String(buffer, 0, end, StandardCharsets.UTF_8);
            } catch (Exception error) {
                name = "";
            }
            processName = name;
        }
        return name.endsWith(PROCESS_SUFFIX);
    }

    private final IDnsOverHttps.Stub binder = new IDnsOverHttps.Stub() {
        @Override
        public Bundle fetch(String url, String userAgent, String accept, String host, int connectTimeoutMs, int readTimeoutMs) {
            return perform(url, userAgent, accept, host, connectTimeoutMs, readTimeoutMs);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    private static Bundle perform(String url, String userAgent, String accept, String host, int connectTimeoutMs, int readTimeoutMs) {
        Bundle result = new Bundle();
        InputStream stream = null;
        ByteArrayOutputStream out = null;
        try {
            URLConnection connection = new URL(url).openConnection();
            if (userAgent != null) {
                connection.addRequestProperty("User-Agent", userAgent);
            }
            if (accept != null) {
                connection.addRequestProperty("accept", accept);
            }
            if (host != null) {
                connection.addRequestProperty("Host", host);
            }
            connection.setConnectTimeout(connectTimeoutMs);
            connection.setReadTimeout(readTimeoutMs);
            connection.connect();
            stream = connection.getInputStream();
            result.putLong("date", connection.getDate() / 1000);
            out = new ByteArrayOutputStream();
            byte[] data = new byte[1024 * 32];
            while (true) {
                int read = stream.read(data);
                if (read > 0) {
                    out.write(data, 0, read);
                } else {
                    break;
                }
            }
            result.putByteArray("body", out.toByteArray());
        } catch (Throwable e) {
            result.putByteArray("body", null);
            result.putString("error", e.getClass().getName() + (e.getMessage() != null ? ": " + e.getMessage() : ""));
        } finally {
            try {
                if (stream != null) {
                    stream.close();
                }
            } catch (Throwable ignore) {
            }
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Throwable ignore) {
            }
        }
        return result;
    }
}
