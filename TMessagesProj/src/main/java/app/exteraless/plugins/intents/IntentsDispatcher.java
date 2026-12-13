package app.exteraless.plugins.intents;

import android.content.Intent;
import android.net.Uri;

import com.chaquo.python.PyObject;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import app.exteraless.plugins.PluginRuntime;
import app.exteraless.plugins.PluginsController;
import app.exteraless.plugins.PluginsWatchdog;

/**
 * Java-сторона IntentsManager: глобальные before/after-хендлеры ссылок и интентов.
 * Сигнатуры финальны — их зовёт {@link app.exteraless.plugins.PluginServices}
 * и Python-SDK (intents.IntentsManager).
 *
 * Точки вызова из ядра: {@link #dispatchBefore(java.util.Map)} /
 * {@link #dispatchAfter(java.util.Map)} — из обёртки {@code LaunchActivity.handleIntent}
 * (from_intent=true) и обёртки {@code Browser.openUrl} (from_intent=false).
 */
public final class IntentsDispatcher {

    private static final class Handler {
        final String id;
        final String pluginId;
        final boolean before;
        final int priority;
        final PyObject callback;
        final List<String> schemes = new ArrayList<>();
        final List<String> hosts = new ArrayList<>();
        String pathTemplate;
        Pattern pathRegex;
        final List<String> queryArgs = new ArrayList<>();
        final List<String> categories = new ArrayList<>();
        final List<Integer> whitelistFlags = new ArrayList<>();
        final List<Integer> blacklistFlags = new ArrayList<>();
        String action;
        String type;

        Handler(String id, String pluginId, boolean before, int priority, PyObject callback) {
            this.id = id;
            this.pluginId = pluginId;
            this.before = before;
            this.priority = priority;
            this.callback = callback;
        }
    }

    public static final String EXTRA_ALREADY_DISPATCHED = "app.exteraless.plugins.intents.ALREADY_DISPATCHED";
    private static final String CONTEXT_ALREADY_DISPATCHED = "__exteraless_already_dispatched";
    private static final ThreadLocal<int[]> uriDispatchDepth = new ThreadLocal<>();

    private static final List<Handler> handlers = new CopyOnWriteArrayList<>();

    private IntentsDispatcher() {
    }

    // ---------- регистрация (зовётся из PluginServices/Python) ----------

    public static String registerHandler(String pluginId, boolean before, String filtersJson,
                                         int priority, PyObject callback) {
        if (pluginId == null || callback == null) {
            return null;
        }
        int effectivePriority = priority;
        JSONObject obj = null;
        if (filtersJson != null && !filtersJson.isEmpty()) {
            try {
                obj = new JSONObject(filtersJson);
                if (obj.has("priority")) {
                    effectivePriority = obj.optInt("priority", priority);
                }
            } catch (Throwable t) {
                FileLog.e("IntentsDispatcher: bad filters json from " + pluginId, t);
                return null;
            }
        }
        Handler handler = new Handler(UUID.randomUUID().toString(), pluginId, before,
                effectivePriority, callback);
        if (obj != null) {
            try {
                putString(obj, "scheme", handler.schemes, true);
                putStrings(obj.optJSONArray("schemes"), handler.schemes, true);
                putString(obj, "host", handler.hosts, true);
                putStrings(obj.optJSONArray("hosts"), handler.hosts, true);
                String template = nonEmpty(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, "path_template"));
                if (template == null) {
                    template = nonEmpty(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, "path"));
                }
                handler.pathTemplate = template;
                String regex = nonEmpty(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, "path_regex"));
                if (regex != null) {
                    try {
                        handler.pathRegex = Pattern.compile(regex);
                    } catch (PatternSyntaxException e) {
                        FileLog.e("IntentsDispatcher: bad path_regex from " + pluginId, e);
                    }
                }
                putStrings(obj.optJSONArray("required_path_args_names"), handler.queryArgs, false);
                putStrings(obj.optJSONArray("query_args"), handler.queryArgs, false);
                putStrings(obj.optJSONArray("categories"), handler.categories, false);
                putFlags(obj.optJSONArray("whitelist_flags"), handler.whitelistFlags);
                putFlags(obj.optJSONArray("flags"), handler.whitelistFlags);
                putFlags(obj.optJSONArray("blacklist_flags"), handler.blacklistFlags);
                handler.action = nonEmpty(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, "action"));
                handler.type = nonEmpty(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, "type"));
            } catch (Throwable t) {
                FileLog.e("IntentsDispatcher: bad filters json from " + pluginId, t);
                return null;
            }
        }
        synchronized (handlers) {
            int index = 0;
            while (index < handlers.size() && handlers.get(index).priority <= effectivePriority) {
                index++;
            }
            handlers.add(index, handler);
        }
        return handler.id;
    }

    public static void unregisterHandler(String pluginId, String handlerId) {
        if (pluginId == null || handlerId == null) {
            return;
        }
        handlers.removeIf(h -> h.id.equals(handlerId) && h.pluginId.equals(pluginId));
    }

    public static void unregisterAllForPlugin(String pluginId) {
        if (pluginId == null) {
            return;
        }
        handlers.removeIf(h -> h.pluginId.equals(pluginId));
    }

    // ---------- гейты для патчей ядра ----------

    public static boolean hasHandlers() {
        return !handlers.isEmpty();
    }

    public static boolean hasBeforeHandlers() {
        for (Handler h : handlers) {
            if (h.before) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasAfterHandlers() {
        for (Handler h : handlers) {
            if (!h.before) {
                return true;
            }
        }
        return false;
    }

    // ---------- диспетч (зовётся из патчей ядра) ----------

    /** @return true, если before-хендлер оборвал обработку (оригинал не выполняется). */
    public static boolean dispatchBefore(Map<String, Object> context) {
        if (handlers.isEmpty() || !PluginsController.getInstance().isEngineEnabled()) {
            return false;
        }
        if (isAlreadyDispatched(context)) {
            return false;
        }
        for (Handler handler : handlers) {
            if (!handler.before) {
                continue;
            }
            Map<String, Object> handlerContext = matchContext(handler, context);
            if (handlerContext == null || org.telegram.ui.Wallet.WalletPluginFreeze.isFrozen()) {
                continue;
            }
            PluginsWatchdog watchdog = PluginsController.getInstance().getWatchdog();
            watchdog.notePluginEnter(handler.pluginId);
            String previous = PluginRuntime.enter(handler.pluginId);
            try {
                PyObject result = handler.callback.callAttr("__call__", handlerContext);
                if (isStrictTrue(result)) {
                    return true;
                }
            } catch (Throwable t) {
                FileLog.e("IntentsDispatcher: before-handler failed (" + handler.pluginId + ")", t);
                watchdog.handlePluginError(handler.pluginId, t);
            } finally {
                PluginRuntime.exit(previous);
                watchdog.notePluginExit(handler.pluginId);
            }
        }
        return false;
    }

    public static void dispatchAfter(Map<String, Object> context) {
        if (handlers.isEmpty() || !PluginsController.getInstance().isEngineEnabled()) {
            return;
        }
        if (isAlreadyDispatched(context)) {
            return;
        }
        for (Handler handler : handlers) {
            if (handler.before) {
                continue;
            }
            Map<String, Object> handlerContext = matchContext(handler, context);
            if (handlerContext == null || org.telegram.ui.Wallet.WalletPluginFreeze.isFrozen()) {
                continue;
            }
            PluginsWatchdog watchdog = PluginsController.getInstance().getWatchdog();
            watchdog.notePluginEnter(handler.pluginId);
            String previous = PluginRuntime.enter(handler.pluginId);
            try {
                handler.callback.callAttr("__call__", handlerContext);
            } catch (Throwable t) {
                FileLog.e("IntentsDispatcher: after-handler failed (" + handler.pluginId + ")", t);
                watchdog.handlePluginError(handler.pluginId, t);
            } finally {
                PluginRuntime.exit(previous);
                watchdog.notePluginExit(handler.pluginId);
            }
        }
    }

    // ---------- построение контекста (зовётся из патчей ядра) ----------

    /** Контекст из Intent (LaunchActivity.handleIntent). */
    public static Map<String, Object> buildIntentContext(Intent intent, int account, boolean fromIntent) {
        Map<String, Object> context = new HashMap<>();
        context.put("from_intent", fromIntent);
        context.put("account", account);
        if (intent == null) {
            return context;
        }
        try {
            if (intent.getBooleanExtra(EXTRA_ALREADY_DISPATCHED, false)) {
                context.put(CONTEXT_ALREADY_DISPATCHED, Boolean.TRUE);
            }
        } catch (Throwable t) {
            FileLog.e("IntentsDispatcher: extras read failed", t);
        }
        context.put("intent", intent);
        context.put("action", intent.getAction());
        context.put("flags", intent.getFlags());
        try {
            String type = intent.getType();
            if (type != null) {
                context.put("type", type);
            }
        } catch (Throwable t) {
            FileLog.e("IntentsDispatcher: getType failed", t);
        }
        List<String> categories = new ArrayList<>();
        try {
            Set<String> intentCategories = intent.getCategories();
            if (intentCategories != null) {
                categories.addAll(intentCategories);
            }
        } catch (Throwable t) {
            FileLog.e("IntentsDispatcher: getCategories failed", t);
        }
        context.put("categories", categories);
        Uri data = intent.getData();
        context.put("data_string", data != null ? data.toString() : null);
        fillUriParts(context, data);
        return context;
    }

    /** Контекст из Uri (Browser.openUrl — клик по ссылке внутри приложения). */
    public static Map<String, Object> buildUriContext(Uri uri, int account, boolean fromIntent) {
        Map<String, Object> context = new HashMap<>();
        context.put("from_intent", fromIntent);
        context.put("account", account);
        if (uri != null) {
            context.put("intent", new Intent(Intent.ACTION_VIEW, uri));
        }
        context.put("action", Intent.ACTION_VIEW);
        context.put("flags", 0);
        context.put("categories", new ArrayList<String>());
        context.put("data_string", uri != null ? uri.toString() : null);
        fillUriParts(context, uri);
        return context;
    }

    /** scheme/host/path/query из Uri; opaque-URI (tg:resolve?...) нормализуется в иерархический. */
    private static void fillUriParts(Map<String, Object> context, Uri uri) {
        if (uri == null) {
            return;
        }
        uri = normalizeOpaque(uri);
        try {
            context.put("scheme", uri.getScheme());
            context.put("host", uri.getHost());
            context.put("path", uri.getPath());
        } catch (Throwable t) {
            FileLog.e("IntentsDispatcher: uri parts failed", t);
        }
        Map<String, String> query = new HashMap<>();
        try {
            Set<String> names = uri.getQueryParameterNames();
            for (String name : names) {
                query.put(name, uri.getQueryParameter(name));
            }
        } catch (Throwable ignored) {
            // Неиерархический/битый URI — query просто пустой.
        }
        context.put("query", query);
        context.put("query_args", query);
    }

    /** tg:resolve?domain=x -> tg://resolve?domain=x (как делает сам LaunchActivity). */
    private static Uri normalizeOpaque(Uri uri) {
        try {
            if (uri.isOpaque() && uri.getScheme() != null) {
                String fixed = uri.toString().replaceFirst(
                        "^" + Pattern.quote(uri.getScheme()) + ":(?!//)", uri.getScheme() + "://");
                return Uri.parse(fixed);
            }
        } catch (Throwable t) {
            FileLog.e("IntentsDispatcher: uri normalize failed", t);
        }
        return uri;
    }

    // ---------- матчинг ----------

    public static void beginUriDispatch() {
        int[] depth = uriDispatchDepth.get();
        if (depth == null) {
            depth = new int[1];
            uriDispatchDepth.set(depth);
        }
        depth[0]++;
    }

    public static void endUriDispatch() {
        int[] depth = uriDispatchDepth.get();
        if (depth == null) {
            return;
        }
        if (--depth[0] <= 0) {
            uriDispatchDepth.remove();
        }
    }

    public static void markIfUriDispatching(Intent intent) {
        if (intent == null) {
            return;
        }
        int[] depth = uriDispatchDepth.get();
        if (depth != null && depth[0] > 0) {
            intent.putExtra(EXTRA_ALREADY_DISPATCHED, true);
        }
    }

    private static boolean isAlreadyDispatched(Map<String, Object> context) {
        return context != null && Boolean.TRUE.equals(context.get(CONTEXT_ALREADY_DISPATCHED));
    }

    private static boolean isStrictTrue(PyObject result) {
        if (result == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(result.toJava(Boolean.class));
        } catch (Throwable t) {
            return false;
        }
    }

    private static Map<String, Object> matchContext(Handler handler, Map<String, Object> context) {
        if (context == null) {
            return null;
        }
        String scheme = asString(context.get("scheme"));
        String host = asString(context.get("host"));
        String path = asString(context.get("path"));

        if (!handler.schemes.isEmpty()
                && (scheme == null || !handler.schemes.contains(scheme.toLowerCase(Locale.ROOT)))) {
            return null;
        }
        if (!handler.hosts.isEmpty()
                && (host == null || !handler.hosts.contains(host.toLowerCase(Locale.ROOT)))) {
            return null;
        }
        if (handler.action != null && !handler.action.equals(asString(context.get("action")))) {
            return null;
        }
        if (handler.type != null && !matchesType(handler.type, asString(context.get("type")))) {
            return null;
        }

        Map<String, String> extracted = new HashMap<>();
        if (handler.pathRegex != null) {
            if (path == null) {
                return null;
            }
            Matcher matcher = handler.pathRegex.matcher(path);
            if (!matcher.matches()) {
                return null;
            }
            if (handler.pathTemplate != null) {
                matchTemplate(handler.pathTemplate, path, "/", extracted);
            }
        } else if (handler.pathTemplate != null) {
            String pathTemplate = handler.pathTemplate;
            String hostTemplate = null;
            int slash = pathTemplate.indexOf('/');
            if (slash > 0) {
                hostTemplate = pathTemplate.substring(0, slash);
                pathTemplate = pathTemplate.substring(slash);
            }
            if (hostTemplate != null && !matchTemplate(hostTemplate, host, "\\.", extracted)) {
                return null;
            }
            if (!matchTemplate(pathTemplate, path, "/", extracted)) {
                return null;
            }
        }

        if (!handler.queryArgs.isEmpty()) {
            Object queryObj = context.get("query");
            if (!(queryObj instanceof Map)) {
                return null;
            }
            Map<?, ?> query = (Map<?, ?>) queryObj;
            for (String name : handler.queryArgs) {
                if (query.get(name) == null) {
                    return null;
                }
            }
        }
        if (!handler.categories.isEmpty()) {
            Object categoriesObj = context.get("categories");
            if (!(categoriesObj instanceof Collection)) {
                return null;
            }
            Collection<?> contextCategories = (Collection<?>) categoriesObj;
            for (String category : handler.categories) {
                if (!contextCategories.contains(category)) {
                    return null;
                }
            }
        }
        if (!handler.whitelistFlags.isEmpty() || !handler.blacklistFlags.isEmpty()) {
            Object flagsObj = context.get("flags");
            int contextFlags = flagsObj instanceof Number ? ((Number) flagsObj).intValue() : 0;
            for (int flag : handler.whitelistFlags) {
                if (flag != 0 && (contextFlags & flag) != flag) {
                    return null;
                }
            }
            for (int flag : handler.blacklistFlags) {
                if (flag != 0 && (contextFlags & flag) != 0) {
                    return null;
                }
            }
        }

        Map<String, Object> handlerContext = new HashMap<>(context);
        Map<String, Object> pathVars = new HashMap<>(extracted);
        handlerContext.putAll(extracted);
        handlerContext.put("path_vars", pathVars);
        handlerContext.put("path_args", new HashMap<>(pathVars));
        Object query = context.get("query");
        if (query instanceof Map) {
            handlerContext.put("query_args", query);
        }
        return handlerContext;
    }

    private static boolean matchesType(String filter, String actual) {
        if (actual == null) {
            return false;
        }
        if (filter.equals(actual)) {
            return true;
        }
        if ("*/*".equals(filter) || "*".equals(filter)) {
            return true;
        }
        if (filter.endsWith("/*")) {
            String prefix = filter.substring(0, filter.length() - 1);
            return actual.regionMatches(true, 0, prefix, 0, prefix.length());
        }
        return false;
    }

    /** Сегментный матч: "{var}" захватывает непустой сегмент, литералы — equalsIgnoreCase. */
    private static boolean matchTemplate(String template, String value, String separatorRegex,
                                         Map<String, String> extracted) {
        if (value == null) {
            return false;
        }
        String[] templateSegments = splitSegments(template, separatorRegex);
        String[] valueSegments = splitSegments(value, separatorRegex);
        if (templateSegments.length != valueSegments.length) {
            return false;
        }
        for (int i = 0; i < templateSegments.length; i++) {
            String t = templateSegments[i];
            if (t.length() > 2 && t.startsWith("{") && t.endsWith("}")) {
                if (valueSegments[i].isEmpty()) {
                    return false;
                }
                extracted.put(t.substring(1, t.length() - 1), Uri.decode(valueSegments[i]));
            } else if (!t.equalsIgnoreCase(valueSegments[i])) {
                return false;
            }
        }
        return true;
    }

    /** Разбить без ведущего/хвостового разделителя; пустая строка -> 0 сегментов. */
    private static String[] splitSegments(String s, String separatorRegex) {
        String stripped = s;
        if ("/".equals(separatorRegex)) {
            while (stripped.startsWith("/")) {
                stripped = stripped.substring(1);
            }
            while (stripped.endsWith("/")) {
                stripped = stripped.substring(0, stripped.length() - 1);
            }
        }
        if (stripped.isEmpty()) {
            return new String[0];
        }
        return stripped.split(separatorRegex);
    }

    private static String asString(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static void putStrings(JSONArray array, List<String> out, boolean lowerCase) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            addString(app.exteraless.plugins.JsonUtils.optStringOrNull(array, i), out, lowerCase);
        }
    }

    private static void putString(JSONObject obj, String key, List<String> out, boolean lowerCase) {
        if (obj.optJSONArray(key) != null) {
            putStrings(obj.optJSONArray(key), out, lowerCase);
            return;
        }
        addString(app.exteraless.plugins.JsonUtils.optStringOrNull(obj, key), out, lowerCase);
    }

    private static void addString(String s, List<String> out, boolean lowerCase) {
        String value = nonEmpty(s);
        if (value == null) {
            return;
        }
        if (lowerCase) {
            value = value.toLowerCase(Locale.ROOT);
        }
        if (!out.contains(value)) {
            out.add(value);
        }
    }

    private static void putFlags(JSONArray array, List<Integer> out) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            Object value = array.opt(i);
            if (!(value instanceof Number)) {
                continue;
            }
            int flag = ((Number) value).intValue();
            if (!out.contains(flag)) {
                out.add(flag);
            }
        }
    }

    private static String nonEmpty(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
