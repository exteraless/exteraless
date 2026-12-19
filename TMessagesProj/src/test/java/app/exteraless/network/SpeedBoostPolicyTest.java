package app.exteraless.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpeedBoostPolicyTest {

    private static final int MB = 1024 * 1024;

    @Test
    public void offKeepsStockLimits() {
        assertTrue(SpeedBoostPolicy.useNativeDownloadByteBudget(SpeedBoostPolicy.OFF));
        assertEquals(2, SpeedBoostPolicy.downloadConnections(SpeedBoostPolicy.OFF, false));
        assertEquals(8, SpeedBoostPolicy.downloadConnections(SpeedBoostPolicy.OFF, true));
        assertEquals(2 * MB, SpeedBoostPolicy.downloadByteBudget(SpeedBoostPolicy.OFF, false));
        assertEquals(16 * MB, SpeedBoostPolicy.downloadByteBudget(SpeedBoostPolicy.OFF, true));
    }

    @Test
    public void fastRaisesNonPremiumBudgetAndConnections() {
        assertFalse(SpeedBoostPolicy.useNativeDownloadByteBudget(SpeedBoostPolicy.FAST));
        assertEquals(6, SpeedBoostPolicy.downloadConnections(SpeedBoostPolicy.FAST, false));
        assertEquals(8 * MB, SpeedBoostPolicy.downloadByteBudget(SpeedBoostPolicy.FAST, false));
        assertEquals(16, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.FAST, false, 512 * 1024));
    }

    @Test
    public void fastDoesNotLowerPremiumLimits() {
        assertEquals(8, SpeedBoostPolicy.downloadConnections(SpeedBoostPolicy.FAST, true));
        assertEquals(16 * MB, SpeedBoostPolicy.downloadByteBudget(SpeedBoostPolicy.FAST, true));
        assertEquals(32, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.FAST, true, 512 * 1024));
    }

    @Test
    public void extremeUsesFullPremiumLimits() {
        assertFalse(SpeedBoostPolicy.useNativeDownloadByteBudget(SpeedBoostPolicy.EXTREME));
        assertEquals(8, SpeedBoostPolicy.downloadConnections(SpeedBoostPolicy.EXTREME, false));
        assertEquals(16 * MB, SpeedBoostPolicy.downloadByteBudget(SpeedBoostPolicy.EXTREME, false));
        assertEquals(16, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.EXTREME, false, MB));
    }

    @Test
    public void boostedRequestCountIsCappedAndNeverZero() {
        assertEquals(32, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.EXTREME, false, 32 * 1024));
        assertEquals(32, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.FAST, false, 1024));
        assertEquals(1, SpeedBoostPolicy.maxDownloadRequests(SpeedBoostPolicy.OFF, false, 0));
    }

    @Test
    public void unknownLevelsNormalizeToSafeBounds() {
        assertEquals(SpeedBoostPolicy.OFF, SpeedBoostPolicy.normalizeDownloadLevel(-5));
        assertEquals(SpeedBoostPolicy.FAST, SpeedBoostPolicy.normalizeDownloadLevel(1));
        assertEquals(SpeedBoostPolicy.EXTREME, SpeedBoostPolicy.normalizeDownloadLevel(99));
    }

    @Test
    public void uploadBoostUsesPremiumConnections() {
        assertEquals(4, SpeedBoostPolicy.uploadConnections(false, false));
        assertEquals(8, SpeedBoostPolicy.uploadConnections(false, true));
        assertEquals(8, SpeedBoostPolicy.uploadConnections(true, false));
        assertEquals(8, SpeedBoostPolicy.uploadConnections(true, true));
        assertTrue(SpeedBoostPolicy.isUploadPremiumLevel(false, true));
        assertFalse(SpeedBoostPolicy.isUploadPremiumLevel(false, false));
    }
}
