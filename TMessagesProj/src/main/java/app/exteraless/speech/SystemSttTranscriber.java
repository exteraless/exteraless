package app.exteraless.speech;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

import xyz.nextalone.nagram.NaConfig;

public final class SystemSttTranscriber {

    private static final String TAG = "SystemSttTranscriber";
    private static final ExecutorService executor = createExecutor();
    private static final long TIMEOUT_MS = 60000;

    private SystemSttTranscriber() {}

    private static ExecutorService createExecutor() {
        java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(2, 2, 30,
                java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    public static boolean isAvailable() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false;
        }
        Context context = ApplicationLoader.applicationContext;
        return context != null && SpeechRecognizer.isRecognitionAvailable(context);
    }

    public static List<ResolveInfo> getInstalledServices(Context context) {
        if (context == null) {
            return new ArrayList<>();
        }
        try {
            PackageManager pm = context.getPackageManager();
            return pm.queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        } catch (Throwable e) {
            FileLog.e(TAG, e);
            return new ArrayList<>();
        }
    }

    public static void transcribe(String path, BiConsumer<String, Exception> callback) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            callback.accept(null, new Exception(LocaleController.getString(R.string.SystemSttRequiresAndroid13)));
            return;
        }

        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            callback.accept(null, new Exception("Application context is null"));
            return;
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            callback.accept(null, new Exception(LocaleController.getString(R.string.SystemSttServiceNone)));
            return;
        }

        executor.submit(() -> {
            File tempPcmFile = null;
            ParcelFileDescriptor pfd = null;
            try {
                if (TextUtils.isEmpty(path) || !new File(path).exists()) {
                    throw new IOException("Audio file not found: " + path);
                }

                tempPcmFile = File.createTempFile("stt_", ".pcm", context.getCacheDir());
                AudioPcmDecoder.decodeToFile(path, tempPcmFile);
                if (tempPcmFile.length() == 0) {
                    throw new IOException("Empty decoded audio");
                }

                pfd = ParcelFileDescriptor.open(tempPcmFile, ParcelFileDescriptor.MODE_READ_ONLY);
                final File finalFile = tempPcmFile;
                final ParcelFileDescriptor finalPfd = pfd;

                AndroidUtilities.runOnUIThread(() -> startRecognitionOnUI(context, finalFile, finalPfd, callback));
            } catch (Throwable e) {
                FileLog.e(TAG, e);
                safeClose(pfd, tempPcmFile);
                callback.accept(null, e instanceof Exception ? (Exception) e : new Exception(e));
            }
        });
    }

    private static void startRecognitionOnUI(Context context, File pcmFile, ParcelFileDescriptor pfd, BiConsumer<String, Exception> callback) {
        AtomicBoolean finished = new AtomicBoolean(false);

        String customService = NaConfig.INSTANCE.getTranscribeProviderSystemService().String();
        SpeechRecognizer recognizer = null;
        try {
            if (!TextUtils.isEmpty(customService)) {
                ComponentName cn = ComponentName.unflattenFromString(customService);
                if (cn != null) {
                    PackageManager pm = context.getPackageManager();
                    if (pm != null && pm.resolveService(new Intent(RecognitionService.SERVICE_INTERFACE).setComponent(cn), 0) != null) {
                        recognizer = SpeechRecognizer.createSpeechRecognizer(context, cn);
                    }
                }
            }
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context);
            }
        } catch (Throwable e) {
            FileLog.e(TAG, e);
            finished.set(true);
            safeClose(pfd, pcmFile);
            callback.accept(null, new Exception("Failed to initialize SpeechRecognizer: " + e.getMessage()));
            return;
        }

        final SpeechRecognizer finalRecognizer = recognizer;
        final Runnable[] timeoutHolder = new Runnable[1];

        BiConsumer<String, Exception> finish = (text, err) -> {
            if (!finished.compareAndSet(false, true)) return;
            if (timeoutHolder[0] != null) {
                AndroidUtilities.cancelRunOnUIThread(timeoutHolder[0]);
            }
            try {
                finalRecognizer.destroy();
            } catch (Throwable ignore) {}
            safeClose(pfd, pcmFile);
            callback.accept(text, err);
        };

        Runnable timeoutRunnable = () -> finish.accept(null, new Exception("Speech recognition timed out"));
        timeoutHolder[0] = timeoutRunnable;

        AndroidUtilities.runOnUIThread(timeoutRunnable, TIMEOUT_MS);

        finalRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {}

            @Override
            public void onBeginningOfSpeech() {}

            @Override
            public void onRmsChanged(float rmsdB) {}

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                String errorMsg = getErrorMessage(error);
                FileLog.d(TAG + ": onError " + error + " (" + errorMsg + ")");
                finish.accept(null, new Exception(errorMsg));
            }

            @Override
            public void onResults(Bundle results) {
                ArrayList<String> matches = results != null ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (matches != null && !matches.isEmpty() && !TextUtils.isEmpty(matches.get(0))) {
                    finish.accept(matches.get(0).trim(), null);
                } else {
                    finish.accept(null, new Exception(LocaleController.getString(R.string.VoskNothingRecognized)));
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {}

            @Override
            public void onEvent(int eventType, Bundle params) {}
        });

        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, AudioPcmDecoder.TARGET_RATE);
            }

            java.util.Locale currentLocale = LocaleController.getInstance().getCurrentLocale();
            if (currentLocale != null && !TextUtils.isEmpty(currentLocale.toLanguageTag())) {
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLocale.toLanguageTag());
            }

            finalRecognizer.startListening(intent);
        } catch (Throwable e) {
            FileLog.e(TAG, e);
            finish.accept(null, e instanceof Exception ? (Exception) e : new Exception(e));
        }
    }

    private static void safeClose(ParcelFileDescriptor pfd, File file) {
        if (pfd != null) {
            try {
                pfd.close();
            } catch (Throwable ignore) {}
        }
        if (file != null) {
            try {
                file.delete();
            } catch (Throwable ignore) {}
        }
    }

    private static String getErrorMessage(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "Audio recording error";
            case SpeechRecognizer.ERROR_CLIENT:
                return "Client error";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "Insufficient permissions";
            case SpeechRecognizer.ERROR_NETWORK:
                return "Network error";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "Network timeout";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return LocaleController.getString(R.string.VoskNothingRecognized);
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "Recognition service busy";
            case SpeechRecognizer.ERROR_SERVER:
                return "Server error";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "No speech input";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
                return "Language not supported";
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                return "Language unavailable";
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
                return "Server disconnected";
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS:
                return "Too many requests";
            default:
                return "Speech recognition error (" + error + ")";
        }
    }
}
