package app.exteraless.ai.network;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import app.exteraless.ai.data.ModelInfo;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import tw.nekomimi.nekogram.utils.HttpClient;

public final class ModelsCatalog {

    private static final String CATALOG_URL = "https://models.dev/api.json";

    private static final String CACHE_FILE = "models_catalog.json";
    private static final long CACHE_TTL = 24L * 60 * 60 * 1000;

    private static volatile Map<String, ModelInfo> catalog;
    private static final ArrayList<Utilities.Callback<Boolean>> pendingCallbacks = new ArrayList<>();
    private static boolean loading;
    private static volatile OkHttpClient httpClient;

    private ModelsCatalog() {
    }

    public static ModelInfo get(String modelId) {
        Map<String, ModelInfo> loaded = catalog;
        if (loaded == null || TextUtils.isEmpty(modelId)) {
            return null;
        }
        String key = normalize(modelId);
        ModelInfo info = loaded.get(key);
        if (info != null) {
            return info;
        }
        int slash = key.lastIndexOf('/');
        return slash < 0 ? null : loaded.get(key.substring(slash + 1));
    }

    public static boolean supportsReasoning(String modelId) {
        ModelInfo info = get(modelId);
        return info != null && info.isReasoning();
    }

    public static void load(Utilities.Callback<Boolean> callback) {
        if (catalog != null) {
            if (callback != null) {
                callback.run(true);
            }
            return;
        }
        boolean start;
        synchronized (pendingCallbacks) {
            if (callback != null) {
                pendingCallbacks.add(callback);
            }
            start = !loading;
            loading = true;
        }
        if (start) {
            Utilities.globalQueue.postRunnable(ModelsCatalog::loadInternal);
        }
    }

    private static void loadInternal() {
        if (catalog != null) {
            complete(true);
            return;
        }
        Map<String, ModelInfo> cached = readCache(false);
        if (cached != null) {
            catalog = cached;
            complete(true);
            return;
        }
        client().newCall(new Request.Builder().url(CATALOG_URL).get().build())
                .enqueue(new Callback() {
                    @Override
                    public void onFailure(Call call, IOException e) {
                        complete(useStaleCache());
                    }

                    @Override
                    public void onResponse(Call call, Response response) {
                        boolean ok = false;
                        try (Response closeable = response) {
                            ResponseBody body = closeable.body();
                            if (closeable.isSuccessful() && body != null) {
                                Map<String, ModelInfo> parsed = parse(new JSONObject(body.string()));
                                catalog = parsed;
                                writeCache(parsed);
                                ok = true;
                            }
                        } catch (Exception e) {
                            FileLog.e("ModelsCatalog", e);
                        }
                        complete(ok || useStaleCache());
                    }
                });
    }

    private static boolean useStaleCache() {
        Map<String, ModelInfo> stale = readCache(true);
        if (stale == null) {
            return false;
        }
        catalog = stale;
        return true;
    }

    private static void complete(boolean result) {
        ArrayList<Utilities.Callback<Boolean>> callbacks;
        synchronized (pendingCallbacks) {
            callbacks = new ArrayList<>(pendingCallbacks);
            pendingCallbacks.clear();
            loading = false;
        }
        if (callbacks.isEmpty()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (Utilities.Callback<Boolean> callback : callbacks) {
                callback.run(result);
            }
        });
    }

    private static File cacheFile() {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), CACHE_FILE);
    }

    private static Map<String, ModelInfo> readCache(boolean allowStale) {
        try {
            File file = cacheFile();
            if (!file.isFile()) {
                return null;
            }
            if (!allowStale && System.currentTimeMillis() - file.lastModified() > CACHE_TTL) {
                return null;
            }
            byte[] data = new byte[(int) file.length()];
            try (FileInputStream input = new FileInputStream(file)) {
                int offset = 0;
                while (offset < data.length) {
                    int read = input.read(data, offset, data.length - offset);
                    if (read < 0) {
                        break;
                    }
                    offset += read;
                }
            }
            JSONArray items = new JSONArray(new String(data, StandardCharsets.UTF_8));
            HashMap<String, ModelInfo> parsed = new HashMap<>(items.length() * 2);
            for (int a = 0; a < items.length(); a++) {
                JSONArray item = items.optJSONArray(a);
                if (item == null || item.length() < 4) {
                    continue;
                }
                String id = item.optString(0, null);
                if (TextUtils.isEmpty(id)) {
                    continue;
                }
                parsed.put(normalize(id), new ModelInfo(id, item.optString(1, id), item.optBoolean(2, false), item.optLong(3, 0)));
            }
            return parsed.isEmpty() ? null : parsed;
        } catch (Exception e) {
            FileLog.e("ModelsCatalog", e);
            return null;
        }
    }

    private static void writeCache(Map<String, ModelInfo> parsed) {
        File file = cacheFile();
        File tmp = new File(file.getParentFile(), CACHE_FILE + ".tmp");
        try {
            JSONArray items = new JSONArray();
            for (ModelInfo info : parsed.values()) {
                items.put(new JSONArray()
                        .put(info.getId())
                        .put(info.getName())
                        .put(info.isReasoning())
                        .put(info.getContext()));
            }
            try (FileOutputStream output = new FileOutputStream(tmp)) {
                output.write(items.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(file)) {
                tmp.delete();
            }
        } catch (Exception e) {
            FileLog.e("ModelsCatalog", e);
            tmp.delete();
        }
    }

    private static Map<String, ModelInfo> parse(JSONObject root) {
        HashMap<String, ModelInfo> parsed = new HashMap<>();
        for (Iterator<String> providers = root.keys(); providers.hasNext(); ) {
            JSONObject provider = root.optJSONObject(providers.next());
            JSONObject models = provider == null ? null : provider.optJSONObject("models");
            if (models == null) {
                continue;
            }
            for (Iterator<String> ids = models.keys(); ids.hasNext(); ) {
                String id = ids.next();
                JSONObject model = models.optJSONObject(id);
                if (model == null) {
                    continue;
                }
                String name = model.isNull("name") ? id : model.optString("name", id);
                boolean reasoning = model.optBoolean("reasoning", false);
                JSONObject limit = model.optJSONObject("limit");
                long context = limit == null ? 0 : limit.optLong("context", 0);
                parsed.put(normalize(id), new ModelInfo(id, name, reasoning, context));
            }
        }
        return parsed;
    }

    private static String normalize(String id) {
        return id.trim().toLowerCase();
    }

    private static OkHttpClient client() {
        OkHttpClient client = httpClient;
        if (client == null) {
            synchronized (ModelsCatalog.class) {
                client = httpClient;
                if (client == null) {
                    client = HttpClient.INSTANCE.getInstance().newBuilder()
                            .callTimeout(0, TimeUnit.SECONDS)
                            .connectTimeout(20, TimeUnit.SECONDS)
                            .readTimeout(30, TimeUnit.SECONDS)
                            .build();
                    httpClient = client;
                }
            }
        }
        return client;
    }
}
