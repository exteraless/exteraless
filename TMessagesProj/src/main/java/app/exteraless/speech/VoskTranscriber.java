package app.exteraless.speech;

import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.FileLog;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

public final class VoskTranscriber {

    private static final int TARGET_RATE = AudioPcmDecoder.TARGET_RATE;

    private static final long IDLE_RELEASE_MS = 60_000;

    private static final ScheduledThreadPoolExecutor executor = createExecutor();

    private static Model cachedModel;
    private static String cachedCode;
    private static boolean logLevelSet;
    private static int activeCount;
    private static boolean pendingRelease;
    private static ScheduledFuture<?> idleRelease;

    private VoskTranscriber() {
    }

    public static boolean isReady() {
        return VoskManager.isInstalled(VoskManager.getLanguage());
    }

    private static ScheduledThreadPoolExecutor createExecutor() {
        ScheduledThreadPoolExecutor scheduled = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "vosk-transcriber");
            thread.setDaemon(true);
            return thread;
        });
        scheduled.setRemoveOnCancelPolicy(true);
        return scheduled;
    }

    public static void releaseModel() {
        final Model old;
        synchronized (VoskTranscriber.class) {
            cancelIdleRelease();
            if (activeCount > 0) {
                pendingRelease = true;
                return;
            }
            old = detachModel();
        }
        closeLater(old);
    }

    static void afterRelease(Runnable task) {
        executor.execute(() -> {
            final Model old;
            synchronized (VoskTranscriber.class) {
                cancelIdleRelease();
                old = activeCount == 0 ? detachModel() : null;
                if (activeCount > 0) {
                    pendingRelease = true;
                }
            }
            closeQuietly(old);
            task.run();
        });
    }

    private static Model detachModel() {
        pendingRelease = false;
        Model old = cachedModel;
        cachedModel = null;
        cachedCode = null;
        return old;
    }

    private static void closeLater(Model model) {
        if (model == null) {
            return;
        }
        try {
            executor.execute(() -> closeQuietly(model));
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void closeQuietly(Model model) {
        if (model == null) {
            return;
        }
        try {
            model.close();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void cancelIdleRelease() {
        if (idleRelease != null) {
            idleRelease.cancel(false);
            idleRelease = null;
        }
    }

    private static void releaseIfIdle() {
        final Model old;
        synchronized (VoskTranscriber.class) {
            idleRelease = null;
            if (activeCount != 0) {
                return;
            }
            old = detachModel();
        }
        closeQuietly(old);
    }

    private static Model acquireModel(String code) throws IOException {
        final Model old;
        synchronized (VoskTranscriber.class) {
            cancelIdleRelease();
            if (cachedModel != null && code.equals(cachedCode)) {
                activeCount++;
                return cachedModel;
            }
            if (activeCount > 0) {
                throw new IOException("model busy");
            }
            old = detachModel();
            activeCount++;
        }
        closeQuietly(old);
        final Model loaded;
        try {
            File dir = VoskManager.getModelDir(code);
            if (dir == null || !dir.exists()) {
                throw new IOException("model not installed");
            }
            if (!logLevelSet) {
                logLevelSet = true;
                try {
                    LibVosk.setLogLevel(LogLevel.WARNINGS);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            loaded = new Model(dir.getAbsolutePath());
        } catch (IOException | RuntimeException | Error e) {
            synchronized (VoskTranscriber.class) {
                if (activeCount > 0) {
                    activeCount--;
                }
                pendingRelease = false;
            }
            throw e;
        }
        synchronized (VoskTranscriber.class) {
            cachedModel = loaded;
            cachedCode = code;
        }
        return loaded;
    }

    private static void releaseUse() {
        Model old = null;
        synchronized (VoskTranscriber.class) {
            if (activeCount > 0) {
                activeCount--;
            }
            if (activeCount > 0) {
                return;
            }
            if (pendingRelease) {
                old = detachModel();
            } else {
                cancelIdleRelease();
                if (cachedModel != null) {
                    try {
                        idleRelease = executor.schedule(VoskTranscriber::releaseIfIdle, IDLE_RELEASE_MS, TimeUnit.MILLISECONDS);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
            }
        }
        closeQuietly(old);
    }

    public static void transcribe(String path, BiConsumer<String, Exception> callback) {
        executor.submit(() -> {
            try {
                String text = run(path);
                callback.accept(text, null);
            } catch (Exception e) {
                callback.accept(null, e);
            } catch (Throwable e) {
                callback.accept(null, new Exception(e));
            }
        });
    }

    private static String run(String path) throws Exception {
        if (TextUtils.isEmpty(path) || !new File(path).exists()) {
            throw new IOException("no audio file");
        }
        String code = VoskManager.getLanguage();
        Model model = acquireModel(code);
        StringBuilder text = new StringBuilder();
        try {
            try (Recognizer recognizer = new Recognizer(model, TARGET_RATE)) {
                AudioPcmDecoder.decode(path, samples -> {
                    if (recognizer.acceptWaveForm(samples, samples.length)) {
                        appendResult(text, recognizer.getResult());
                    }
                });
                appendResult(text, recognizer.getFinalResult());
            }
        } finally {
            releaseUse();
        }
        return text.toString().trim();
    }

    private static void appendResult(StringBuilder builder, String json) {
        if (TextUtils.isEmpty(json)) {
            return;
        }
        try {
            String part = new JSONObject(json).optString("text", "").trim();
            if (!part.isEmpty()) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(part);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
