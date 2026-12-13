package app.exteraless.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import app.exteraless.ai.data.Message;
import app.exteraless.ai.data.Provider;
import app.exteraless.ai.data.Role;
import app.exteraless.ai.data.Service;
import app.exteraless.ai.data.Suggestions;

public final class AiConfig {

    public static final Service DEFAULT_SERVICE = new Service("default",
            Provider.PRESETS.get(0).getUrl(), Provider.PRESETS.get(0).getModel(), null);

    private static final String KEY_HISTORY = "history";
    private static final String KEY_ROLES = "roles";
    private static final String KEY_SERVICES = "services";
    private static final String KEY_SAVE_HISTORY = "saveHistory";
    private static final String KEY_RESPONSE_STREAMING = "responseStreaming";
    private static final String KEY_TEMPERATURE = "temperature";
    private static final String KEY_SHOW_RESPONSE_ONLY = "showResponseOnly";
    private static final String KEY_INSERT_AS_QUOTE = "insertAsQuote";
    private static final String KEY_DISABLE_TOOLS = "disableTools";
    private static final String KEY_SELECTED_SERVICE_ID = "selectedServiceId";
    private static final String KEY_SELECTED_SERVICE_HASH = "selectedService";
    private static final String KEY_SELECTED_ROLE = "selectedRole";
    private static final String KEY_REPLACE_TELEGRAM_EDITOR = "replaceTelegramEditor";
    private static final String KEY_REPLACE_TELEGRAM_SUMMARIES = "replaceTelegramSummaries";

    private static final Gson GSON = new Gson();

    private static final int MAX_HISTORY_MESSAGES = 32;
    private static final int MAX_HISTORY_SYMBOLS = 24000;

    private static final Object CACHE_LOCK = new Object();
    private static String servicesRaw;
    private static ArrayList<Service> servicesCache;
    private static String rolesRaw;
    private static ArrayList<Role> rolesCache;
    private static String historyRaw;
    private static ArrayList<Message> historyCache;
    private static String selectedRawKey;
    private static String selectedIdKey;
    private static int selectedHashKey;
    private static Service selectedCache;

    private AiConfig() {
    }

    public static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext
                .getSharedPreferences("aiConfig", Context.MODE_PRIVATE);
    }

    private static SharedPreferences.Editor getEditor() {
        return getPreferences().edit();
    }

    public static boolean getSaveHistory() {
        return getPreferences().getBoolean(KEY_SAVE_HISTORY, true);
    }

    public static void setSaveHistory(boolean value) {
        getEditor().putBoolean(KEY_SAVE_HISTORY, value).apply();
    }

    public static boolean getResponseStreaming() {
        return getPreferences().getBoolean(KEY_RESPONSE_STREAMING, true);
    }

    public static void setResponseStreaming(boolean value) {
        getEditor().putBoolean(KEY_RESPONSE_STREAMING, value).apply();
    }

    public static boolean getDisableTools() {
        return getPreferences().getBoolean(KEY_DISABLE_TOOLS, false);
    }

    public static void setDisableTools(boolean value) {
        getEditor().putBoolean(KEY_DISABLE_TOOLS, value).apply();
    }

    public static int getTemperature() {
        return getPreferences().getInt(KEY_TEMPERATURE, 10);
    }

    public static void setTemperature(int value) {
        getEditor().putInt(KEY_TEMPERATURE, value).apply();
    }

    public static boolean getShowResponseOnly() {
        return getPreferences().getBoolean(KEY_SHOW_RESPONSE_ONLY, false);
    }

    public static void setShowResponseOnly(boolean value) {
        getEditor().putBoolean(KEY_SHOW_RESPONSE_ONLY, value).apply();
    }

    public static boolean getInsertAsQuote() {
        return getPreferences().getBoolean(KEY_INSERT_AS_QUOTE, true);
    }

    public static void setInsertAsQuote(boolean value) {
        getEditor().putBoolean(KEY_INSERT_AS_QUOTE, value).apply();
    }

    public static boolean getReplaceTelegramEditor(int account) {
        return getPreferences().getBoolean(KEY_REPLACE_TELEGRAM_EDITOR, !UserConfig.getInstance(account).isPremium());
    }

    public static void setReplaceTelegramEditor(boolean value) {
        getEditor().putBoolean(KEY_REPLACE_TELEGRAM_EDITOR, value).apply();
    }

    public static boolean getReplaceTelegramSummaries(int account) {
        return getPreferences().getBoolean(KEY_REPLACE_TELEGRAM_SUMMARIES, !UserConfig.getInstance(account).isPremium());
    }

    public static void setReplaceTelegramSummaries(boolean value) {
        getEditor().putBoolean(KEY_REPLACE_TELEGRAM_SUMMARIES, value).apply();
    }

    public static String getSelectedServiceId() {
        return getPreferences().getString(KEY_SELECTED_SERVICE_ID, null);
    }

    public static void setSelectedServiceId(String value) {
        getEditor().putString(KEY_SELECTED_SERVICE_ID, value).apply();
    }

    private static int getSelectedServiceHash() {
        return getPreferences().getInt(KEY_SELECTED_SERVICE_HASH, DEFAULT_SERVICE.getLegacyHash());
    }

    private static void setSelectedServiceHash(int value) {
        getEditor().putInt(KEY_SELECTED_SERVICE_HASH, value).apply();
    }

    public static String getSelectedRole() {
        return getPreferences().getString(KEY_SELECTED_ROLE,
                Suggestions.ASSISTANT.getRole().getName());
    }

    public static void setSelectedRole(String value) {
        getEditor().putString(KEY_SELECTED_ROLE, value).apply();
    }

    public static void setSelectedAiRole(Role role) {
        setSelectedRole(role == null ? null : role.getName());
    }

    public static ArrayList<Service> getServices() {
        ArrayList<Service> templates = cachedServices();
        ArrayList<Service> result = new ArrayList<>(templates.size());
        for (Service service : templates) {
            result.add(copyService(service));
        }
        return result;
    }

    private static ArrayList<Service> cachedServices() {
        synchronized (CACHE_LOCK) {
            String raw = getPreferences().getString(KEY_SERVICES, null);
            if (servicesCache != null && Objects.equals(raw, servicesRaw)) {
                return servicesCache;
            }
            ArrayList<Service> services = parse(KEY_SERVICES, raw,
                    new TypeToken<ArrayList<Service>>() {}.getType());
            boolean changed = false;
            for (Service service : services) {
                if (service.ensureId()) {
                    changed = true;
                }
            }
            if (changed) {
                raw = GSON.toJson(services);
                getEditor().putString(KEY_SERVICES, raw).apply();
                raw = getPreferences().getString(KEY_SERVICES, raw);
            }
            servicesRaw = raw;
            servicesCache = services;
            selectedCache = null;
            return services;
        }
    }

    private static Service copyService(Service service) {
        Service copy = new Service(service.getId(), service.getUrl(), service.getModel(), service.getKey());
        copy.setName(service.getName());
        copy.setReasoningEffort(service.getReasoningEffort());
        return copy;
    }

    private static Role copyRole(Role role) {
        return new Role(role.getName(), role.getPrompt())
                .setEmojiId(role.getEmojiId())
                .setSuggestion(role.isSuggestion());
    }

    public static void saveServices(ArrayList<Service> services) {
        synchronized (CACHE_LOCK) {
            getEditor().putString(KEY_SERVICES, GSON.toJson(services)).apply();
            servicesCache = null;
            selectedCache = null;
        }
    }

    public static ArrayList<Role> getRoles() {
        ArrayList<Role> templates;
        synchronized (CACHE_LOCK) {
            String raw = getPreferences().getString(KEY_ROLES, null);
            if (rolesCache == null || !Objects.equals(raw, rolesRaw)) {
                rolesCache = parse(KEY_ROLES, raw, new TypeToken<ArrayList<Role>>() {}.getType());
                rolesRaw = raw;
            }
            templates = rolesCache;
        }
        ArrayList<Role> result = new ArrayList<>(templates.size());
        for (Role role : templates) {
            result.add(role == null ? null : copyRole(role));
        }
        return result;
    }

    public static void saveRoles(ArrayList<Role> roles) {
        synchronized (CACHE_LOCK) {
            getEditor().putString(KEY_ROLES, GSON.toJson(roles)).apply();
            rolesCache = null;
        }
    }

    public static ArrayList<Message> getConversationHistory() {
        synchronized (CACHE_LOCK) {
            String raw = getPreferences().getString(KEY_HISTORY, null);
            if (historyCache == null || !Objects.equals(raw, historyRaw)) {
                historyCache = parse(KEY_HISTORY, raw, new TypeToken<ArrayList<Message>>() {}.getType());
                historyRaw = raw;
            }
            return new ArrayList<>(historyCache);
        }
    }

    public static void saveConversationHistory(ArrayList<Message> history) {
        ArrayList<Message> trimmed = trimHistory(history == null ? new ArrayList<>() : history);
        synchronized (CACHE_LOCK) {
            getEditor().putString(KEY_HISTORY, GSON.toJson(trimmed)).apply();
            historyCache = null;
        }
    }

    public static void clearConversationHistory() {
        synchronized (CACHE_LOCK) {
            getEditor().remove(KEY_HISTORY).apply();
            historyCache = null;
        }
    }

    public static ArrayList<Message> trimHistory(List<Message> history) {
        final ArrayList<Message> out = new ArrayList<>();
        int length = 0;
        for (int i = history.size() - 1; i >= 0 && out.size() < MAX_HISTORY_MESSAGES; i--) {
            final Message message = history.get(i);
            if (message == null || TextUtils.isEmpty(message.role()) || TextUtils.isEmpty(message.content())) {
                continue;
            }
            length += message.content().length();
            if (length > MAX_HISTORY_SYMBOLS && !out.isEmpty()) {
                break;
            }
            out.add(0, new Message(message.role(), message.content()));
        }
        while (!out.isEmpty() && "assistant".equals(out.get(0).role())) {
            out.remove(0);
        }
        return out;
    }

    public static void removeLastFromHistory() {
        ArrayList<Message> history = getConversationHistory();
        if (history.isEmpty()) {
            return;
        }
        history.remove(history.size() - 1);
        saveConversationHistory(history);
    }

    public static Service getSelectedService() {
        Service selected;
        synchronized (CACHE_LOCK) {
            ArrayList<Service> services = cachedServices();
            if (services.isEmpty()) {
                return DEFAULT_SERVICE;
            }
            String selectedId = getSelectedServiceId();
            int legacyHash = getSelectedServiceHash();
            if (selectedCache != null && servicesRaw == selectedRawKey
                    && Objects.equals(selectedId, selectedIdKey) && legacyHash == selectedHashKey) {
                return copyService(selectedCache);
            }
            selected = null;
            if (!TextUtils.isEmpty(selectedId)) {
                for (Service service : services) {
                    if (Objects.equals(service.getId(), selectedId)) {
                        selected = service;
                        break;
                    }
                }
            }
            if (selected == null) {
                for (Service service : services) {
                    if (service.getLegacyHash() == legacyHash) {
                        selected = service;
                        selectedId = service.getId();
                        setSelectedServiceId(selectedId);
                        break;
                    }
                }
            }
            if (selected == null) {
                selected = services.get(0);
            }
            selectedCache = selected;
            selectedRawKey = servicesRaw;
            selectedIdKey = selectedId;
            selectedHashKey = legacyHash;
        }
        return copyService(selected);
    }

    public static void setSelectedServices(Service service) {
        if (service == null) {
            clearSelectedService();
            return;
        }
        getEditor()
                .putString(KEY_SELECTED_SERVICE_ID, service.getId())
                .putInt(KEY_SELECTED_SERVICE_HASH, service.getLegacyHash())
                .apply();
    }

    public static void clearSelectedService() {
        getEditor().remove(KEY_SELECTED_SERVICE_ID).remove(KEY_SELECTED_SERVICE_HASH).apply();
    }

    private static <T> ArrayList<T> parse(String key, String raw, java.lang.reflect.Type type) {
        if (TextUtils.isEmpty(raw)) {
            return new ArrayList<>();
        }
        try {
            ArrayList<T> parsed = GSON.fromJson(raw, type);
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            FileLog.e("AiConfig: cannot read " + key, e);
            return new ArrayList<>();
        }
    }
}
