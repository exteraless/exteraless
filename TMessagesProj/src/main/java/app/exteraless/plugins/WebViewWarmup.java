package app.exteraless.plugins;

import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.webkit.WebView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Поднимает провайдер WebView до установки хуков Java-гейта плагинов.
 *
 * На Android 16 (API 36) Aliuhook/LSPlant 1.1.4 ломает линковку классов ART:
 * первый же {@code WebViewFactory.getProviderClass()} после инициализации
 * Aliuhook (даже без единого установленного хука) падает в
 * {@code art::ClassLinker::SetupClass} с SIGSEGV. Провайдер при этом не
 * поднимается, а registerActions в Chromium уже успевает отметиться, поэтому
 * следующая попытка создать WebView падает с
 * {@code IllegalStateException: Already registered a list of actions in this process},
 * и до конца жизни процесса WebView в нём недоступен.
 *
 * Если класс провайдера WebView загружен до инициализации Aliuhook, последующие
 * WebView создаются нормально. Поэтому перед первой инициализацией Aliuhook на
 * API 36 один раз создаём и уничтожаем пустой WebView. Для остальных версий
 * Android это no-op.
 */
public final class WebViewWarmup {
    private static boolean done;

    private WebViewWarmup() {
    }

    public static void ensureBeforeHooks() {
        if (Build.VERSION.SDK_INT < 36) {
            return;
        }
        synchronized (WebViewWarmup.class) {
            if (done) {
                return;
            }
            done = true;
        }
        Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            synchronized (WebViewWarmup.class) {
                done = false;
            }
            return;
        }
        Runnable warmup = () -> {
            try {
                WebView view = new WebView(context);
                view.destroy();
                FileLog.d("WebViewWarmup: WebView provider initialized before plugin hooks");
            } catch (Throwable t) {
                FileLog.e("WebViewWarmup: WebView provider initialization failed", t);
            }
        };
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                warmup.run();
            } else {
                CountDownLatch latch = new CountDownLatch(1);
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        warmup.run();
                    } finally {
                        latch.countDown();
                    }
                });
                latch.await(5, TimeUnit.SECONDS);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
