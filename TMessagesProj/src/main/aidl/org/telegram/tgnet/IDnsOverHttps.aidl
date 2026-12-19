package org.telegram.tgnet;

import android.os.Bundle;

/**
 * One HTTPS request of the default DNS bootstrap, performed in the separate `:dns` process
 * (DnsOverHttpsService). Opening an HTTPS connection initializes the platform's default SSLContext; on some ROMs that
 * class initialization crashes the native runtime, which no Java try/catch can survive. In this process the crash
 * kills only the helper: the client sees the binder die and falls back to the system DNS.
 *
 * The result Bundle holds byte[] "body" and long "date" (seconds since the epoch) on success, or String "error".
 */
interface IDnsOverHttps {
    Bundle fetch(String url, String userAgent, String accept, String host, int connectTimeoutMs, int readTimeoutMs);
}
