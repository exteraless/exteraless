package app.exteraless.proxy;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;

public final class ProxyPingController {

    private static final long INTERVAL_MS = 10_000L;
    private static final Runnable PING = ProxyPingController::ping;
    private static final NotificationCenter.NotificationCenterDelegate OBSERVER = (id, account, args) -> restart();
    private static boolean scheduled;

    private ProxyPingController() {
    }

    public static void init() {
        NotificationCenter.getGlobalInstance().addObserver(OBSERVER, NotificationCenter.proxySettingsChanged);
        restart();
    }

    public static void restart() {
        if (scheduled || !isActive()) {
            return;
        }
        scheduled = true;
        AndroidUtilities.runOnUIThread(PING, INTERVAL_MS);
    }

    private static boolean isActive() {
        return !ApplicationLoader.mainInterfacePaused && SharedConfig.isProxyEnabled() && SharedConfig.currentProxy != null;
    }

    private static void ping() {
        scheduled = false;
        SharedConfig.ProxyInfo proxy = SharedConfig.currentProxy;
        if (!isActive() || proxy == null) {
            return;
        }
        int ping = ConnectionsManager.native_getCurrentPingTime(UserConfig.selectedAccount);
        if (ping > 0) {
            proxy.ping = ping;
            proxy.available = true;
            proxy.availableCheckTime = SystemClock.elapsedRealtime();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyPingUpdated, ping);
        }
        restart();
    }
}
