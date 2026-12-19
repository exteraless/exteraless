package app.exteraless.network;

/**
 * Limits used by the download/upload speed boost settings on top of Telegram's
 * byte-budget scheduler (13.0+).
 *
 * <p>The native scheduler caps non-Premium accounts at a 2 MB download budget
 * and 2 connections, and Premium accounts at 16 MB / 8 connections. Boosted
 * download tiers therefore stay on the Java scheduler (the native byte-budget
 * flag is only set for {@link #OFF}) and use a larger in-flight budget:</p>
 *
 * <ul>
 *   <li>{@link #OFF}: stock limits (Premium: 16 MB / 8 connections, otherwise
 *       2 MB / 2 connections).</li>
 *   <li>{@link #FAST}: 8 MB / 6 connections for non-Premium, Premium keeps its
 *       16 MB / 8 connections.</li>
 *   <li>{@link #EXTREME}: 16 MB / 8 connections.</li>
 * </ul>
 */
public final class SpeedBoostPolicy {

    public static final int OFF = 0;
    public static final int FAST = 1;
    public static final int EXTREME = 2;

    private static final int MB = 1024 * 1024;
    private static final int DOWNLOAD_CONNECTIONS = 8;
    private static final int UPLOAD_CONNECTIONS = 8;
    private static final int BASE_UPLOAD_CONNECTIONS = 4;
    // Keep the boosted queue bounded; huge chunk counts would only sit in the
    // non-Premium native count queue (32 requests) without being sent.
    private static final int MAX_BOOSTED_DOWNLOAD_REQUESTS = 32;

    private SpeedBoostPolicy() {
    }

    public static int normalizeDownloadLevel(int level) {
        if (level <= OFF) {
            return OFF;
        }
        if (level >= EXTREME) {
            return EXTREME;
        }
        return FAST;
    }

    /** Whether requests should opt into the native byte-budget scheduler. */
    public static boolean useNativeDownloadByteBudget(int level) {
        return normalizeDownloadLevel(level) == OFF;
    }

    public static int downloadConnections(int level, boolean premium) {
        int normalized = normalizeDownloadLevel(level);
        if (normalized == EXTREME) {
            return DOWNLOAD_CONNECTIONS;
        }
        if (normalized == FAST) {
            return premium ? DOWNLOAD_CONNECTIONS : 6;
        }
        return premium ? DOWNLOAD_CONNECTIONS : 2;
    }

    public static int downloadByteBudget(int level, boolean premium) {
        int normalized = normalizeDownloadLevel(level);
        if (normalized == EXTREME) {
            return 16 * MB;
        }
        if (normalized == FAST) {
            return (premium ? 16 : 8) * MB;
        }
        return (premium ? 16 : 2) * MB;
    }

    public static int maxDownloadRequests(int level, boolean premium, int chunkSize) {
        if (chunkSize <= 0) {
            return 1;
        }
        int normalized = normalizeDownloadLevel(level);
        int requests = downloadByteBudget(level, premium) / chunkSize;
        if (normalized != OFF) {
            requests = Math.min(requests, MAX_BOOSTED_DOWNLOAD_REQUESTS);
        }
        return Math.max(1, requests);
    }

    /** Upload boost reaches the same Premium limits for connections and parts. */
    public static boolean isUploadPremiumLevel(boolean premium, boolean boost) {
        return premium || boost;
    }

    public static int uploadConnections(boolean premium, boolean boost) {
        return isUploadPremiumLevel(premium, boost) ? UPLOAD_CONNECTIONS : BASE_UPLOAD_CONNECTIONS;
    }
}
