package org.telegram.ui.iv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import ru.noties.jlatexmath.JLatexMathAndroid;
import ru.noties.jlatexmath.JLatexMathDrawable;

public final class Latex {

    public final Bitmap bitmap;
    public final int width;
    public final int height;
    public final int depth;

    private Latex(Bitmap bm, int w, int h, int d) {
        bitmap = bm;
        width = w;
        height = h;
        depth = d;
    }

    private static final int MAX_W = 4096;
    private static final int MAX_H = 2048;
    private static final long MAX_PIXELS = 4_000_000L;
    private static final int CACHE_BYTES = 6 * 1024 * 1024;

    private static final Object RENDER_LOCK = new Object();

    private static final class Key {
        final String source;
        final int textSizeBits;
        final boolean needDepth;

        Key(String source, float textSizePx, boolean needDepth) {
            this.source = source;
            this.textSizeBits = Float.floatToIntBits(textSizePx);
            this.needDepth = needDepth;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            final Key k = (Key) o;
            return textSizeBits == k.textSizeBits && needDepth == k.needDepth && source.equals(k.source);
        }

        @Override
        public int hashCode() {
            int h = source.hashCode();
            h = 31 * h + textSizeBits;
            h = 31 * h + (needDepth ? 1 : 0);
            return h;
        }
    }

    private static final LruCache<Key, Latex> cache = new LruCache<Key, Latex>(CACHE_BYTES) {
        @Override
        protected int sizeOf(Key key, Latex value) {
            return Math.max(1, value.bitmap.getAllocationByteCount() + key.source.length() * 2);
        }
    };

    private static final LruCache<Key, Boolean> failures = new LruCache<>(128);

    private static volatile boolean sInitialized = false;

    private static void ensureInitialized() {
        if (!sInitialized) {
            synchronized (Latex.class) {
                if (!sInitialized) {
                    JLatexMathAndroid.init(ApplicationLoader.applicationContext);
                    sInitialized = true;
                }
            }
        }
    }

    @Nullable
    public static Latex render(@NonNull String source, float textSizePx) {
        return render(source, textSizePx, false);
    }
    @Nullable
    public static Latex render(@NonNull String source, float textSizePx, boolean needDepth) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        final Key key = new Key(source, textSizePx, needDepth);
        Latex cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        if (failures.get(key) != null) {
            return null;
        }
        synchronized (RENDER_LOCK) {
            cached = cache.get(key);
            if (cached != null) {
                return cached;
            }
            if (failures.get(key) != null) {
                return null;
            }
            final Latex result = renderLocked(source, textSizePx, needDepth);
            if (result != null) {
                cache.put(key, result);
            } else {
                failures.put(key, Boolean.TRUE);
            }
            return result;
        }
    }

    @Nullable
    private static Latex renderLocked(@NonNull String source, float textSizePx, boolean needDepth) {
        try {
            ensureInitialized();
            final JLatexMathDrawable drawable =
                JLatexMathDrawable.builder(source)
                    .textSize(textSizePx)
                    .build();
            final int w = drawable.getIntrinsicWidth();
            final int h = drawable.getIntrinsicHeight();
            if (w <= 0 || h <= 0) {
                return null;
            }
            float scale = 1f;
            if (w > MAX_W) {
                scale = Math.min(scale, MAX_W / (float) w);
            }
            if (h > MAX_H) {
                scale = Math.min(scale, MAX_H / (float) h);
            }
            final long pixels = (long) w * h;
            if (pixels > MAX_PIXELS) {
                scale = Math.min(scale, (float) Math.sqrt(MAX_PIXELS / (double) pixels));
            }
            final int bw = Math.min(MAX_W, (int) Math.floor(w * scale));
            final int bh = Math.min(MAX_H, (int) Math.floor(h * scale));
            if (bw <= 0 || bh <= 0 || (long) bw * bh > MAX_PIXELS) {
                return null;
            }
            final Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8);
            drawable.setBounds(0, 0, w, h);
            final Canvas canvas = new Canvas(bm);
            if (scale < 1f) {
                canvas.scale(bw / (float) w, bh / (float) h);
            }
            drawable.draw(canvas);
            int depth = 0;
            if (needDepth) {
                try {
                    depth = Math.round(drawable.icon().getIconDepth() * (bh / (float) h));
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            return new Latex(bm, bw, bh, depth);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }
}
