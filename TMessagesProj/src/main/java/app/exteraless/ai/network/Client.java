package app.exteraless.ai.network;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import app.exteraless.ai.AiConfig;
import app.exteraless.ai.data.ImagePart;
import app.exteraless.ai.data.Message;
import app.exteraless.ai.data.Role;
import app.exteraless.ai.data.Service;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import tw.nekomimi.nekogram.utils.HttpClient;

public class Client {

    private static final MediaType JSON = MediaType.parse("application/json");
    private static final int STREAM_SYMBOLS_LIMIT = 16384;
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_IMAGE_SIDE = 2048;
    private static final long MAX_SSE_LINE_BYTES = 1024 * 1024;
    private static final int MAX_TOOL_ROUNDS = 24;
    private static final String[] REASONING_FIELDS = {"reasoning_content", "reasoning", "reasoning_details", "thinking"};

    private static volatile OkHttpClient sharedHttpClient;

    private final OkHttpClient httpClient;
    private final Service serviceOverride;
    private final Role roleOverride;
    private final ToolHandler toolHandler;
    private final AtomicBoolean generating = new AtomicBoolean();
    private final ConcurrentHashMap<String, RequestState> requests = new ConcurrentHashMap<>();

    private static final class RequestState {
        volatile boolean cancelled;
        volatile Call call;
    }

    public static class Builder {

        private Service serviceOverride;
        private Role roleOverride;
        private ToolHandler toolHandler;

        public Builder tools(ToolHandler handler) {
            this.toolHandler = handler;
            return this;
        }

        public Builder serviceOverride(Service service) {
            this.serviceOverride = service;
            return this;
        }

        public Builder roleOverride(Role role) {
            this.roleOverride = role;
            return this;
        }

        public Client build() {
            return new Client(this);
        }
    }

    private Client(Builder builder) {
        this.serviceOverride = builder.serviceOverride;
        this.roleOverride = builder.roleOverride;
        this.toolHandler = builder.toolHandler;
        this.httpClient = httpClient();
    }

    private static OkHttpClient httpClient() {
        OkHttpClient client = sharedHttpClient;
        if (client == null) {
            synchronized (Client.class) {
                client = sharedHttpClient;
                if (client == null) {
                    client = HttpClient.INSTANCE.getInstance().newBuilder()
                            .callTimeout(0, TimeUnit.SECONDS)
                            .connectTimeout(30, TimeUnit.SECONDS)
                            .readTimeout(5, TimeUnit.MINUTES)
                            .writeTimeout(30, TimeUnit.SECONDS)
                            .build();
                    sharedHttpClient = client;
                }
            }
        }
        return client;
    }

    private static String effortName(int effort) {
        if (effort == Service.REASONING_LOW) {
            return "low";
        }
        return effort == Service.REASONING_HIGH ? "high" : "medium";
    }

    public Call listModels(Utilities.Callback2<List<String>, String> callback) {
        final Service service = service();
        if (service == null || TextUtils.isEmpty(service.getUrl())) {
            AndroidUtilities.runOnUIThread(() -> callback.run(null, "service is not configured"));
            return null;
        }
        String base = Service.normalizeUrl(service.getUrl());
        String url = base + (base.endsWith("/") ? "models" : "/models");
        final Request built;
        try {
            Request.Builder request = new Request.Builder().url(url).get();
            if (!TextUtils.isEmpty(service.getKey())) {
                request.addHeader("Authorization", "Bearer " + service.getKey());
            }
            built = request.build();
        } catch (Exception e) {
            AndroidUtilities.runOnUIThread(() -> callback.run(null, "invalid url: " + url));
            return null;
        }
        Call modelsCall = httpClient.newCall(built);
        modelsCall.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                AndroidUtilities.runOnUIThread(() -> callback.run(null, e.getMessage()));
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    ResponseBody body = closeable.body();
                    if (!closeable.isSuccessful() || body == null) {
                        final String detail = body == null
                                ? String.valueOf(closeable.code()) : readErrorMessage(body);
                        AndroidUtilities.runOnUIThread(() -> callback.run(null, detail));
                        return;
                    }
                    JSONArray data = new JSONObject(body.string()).optJSONArray("data");
                    final ArrayList<String> models = new ArrayList<>();
                    if (data != null) {
                        for (int a = 0; a < data.length(); a++) {
                            JSONObject item = data.optJSONObject(a);
                            String id = text(item, "id");
                            if (!TextUtils.isEmpty(id)) {
                                models.add(id);
                            }
                        }
                    }
                    AndroidUtilities.runOnUIThread(() -> callback.run(models, null));
                } catch (Exception e) {
                    AndroidUtilities.runOnUIThread(() -> callback.run(null, e.getMessage()));
                }
            }
        });
        return modelsCall;
    }

    public boolean isGenerating() {
        return generating.get();
    }

    public void cancel(String requestId) {
        RequestState state = requestId == null ? null : requests.remove(requestId);
        if (state != null) {
            state.cancelled = true;
            Call call = state.call;
            if (call != null) {
                call.cancel();
            }
        }
        if (requests.isEmpty()) {
            generating.set(false);
        }
    }

    public void cancelAll() {
        for (String requestId : new ArrayList<>(requests.keySet())) {
            cancel(requestId);
        }
        generating.set(false);
    }

    private RequestState register(String requestId) {
        RequestState state = new RequestState();
        RequestState existing = requests.putIfAbsent(requestId, state);
        return existing != null ? existing : state;
    }

    private Service service() {
        return serviceOverride != null ? serviceOverride : AiConfig.getSelectedService();
    }

    private Role role() {
        if (roleOverride != null) {
            return roleOverride;
        }
        String selected = AiConfig.getSelectedRole();
        for (Role role : AiConfig.getRoles()) {
            if (TextUtils.equals(role.getName(), selected)) {
                return role;
            }
        }
        for (app.exteraless.ai.data.Suggestions suggestion
                : app.exteraless.ai.data.Suggestions.values()) {
            if (TextUtils.equals(suggestion.getRole().getName(), selected)) {
                return suggestion.getRole();
            }
        }
        return null;
    }

    public String getResponse(String prompt, GenerationCallback callback) {
        return getResponse(prompt, false, false, null, callback);
    }

    public String getResponse(String prompt, boolean useHistory, boolean streaming, String imagePath, GenerationCallback callback) {
        final String requestId = UUID.randomUUID().toString();
        final RequestState state = register(requestId);
        Utilities.globalQueue.postRunnable(() -> {
            if (state.cancelled) {
                finish(requestId);
                return;
            }
            final ImagePayload image = loadImage(imagePath);
            final ArrayList<Message> messages = useHistory ? trimHistory(AiConfig.getConversationHistory()) : new ArrayList<>();
            messages.add(image == null ? new Message("user", prompt) : new Message("user", prompt, image.data, image.mimeType));
            generate(requestId, state, messages, streaming, useHistory ? new HistoryCallback(prompt, callback) : callback);
        });
        return requestId;
    }

    public void stopRequest(String requestId) {
        cancel(requestId);
    }

    public void generate(String requestId, List<Message> messages, GenerationCallback callback) {
        generate(requestId, messages, AiConfig.getResponseStreaming(), callback);
    }

    public void generate(String requestId, List<Message> messages, boolean streaming, GenerationCallback callback) {
        generate(requestId, register(requestId), messages, streaming, callback);
    }

    private void generate(String requestId, RequestState state, List<Message> messages, boolean streaming, GenerationCallback callback) {
        if (toolHandler != null) {
            generateWithTools(requestId, state, messages, streaming, callback);
            return;
        }
        generatePlain(requestId, state, messages, streaming, callback);
    }

    private void generatePlain(String requestId, RequestState state, List<Message> messages, boolean streaming, GenerationCallback callback) {
        final Service service = service();
        if (service == null || TextUtils.isEmpty(service.getUrl())
                || TextUtils.isEmpty(service.getModel())) {
            notifyError(requestId, callback, 0, "service is not configured");
            return;
        }
        if (TextUtils.isEmpty(service.getKey())) {
            notifyError(requestId, callback, 0, "api key is not set");
            return;
        }
        if (state.cancelled) {
            finish(requestId);
            return;
        }
        generating.set(true);
        final ArrayList<Message> payload = new ArrayList<>(messages);
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Utilities.globalQueue.postRunnable(() -> startPlain(requestId, state, service, payload, streaming, callback));
        } else {
            startPlain(requestId, state, service, payload, streaming, callback);
        }
    }

    private void startPlain(String requestId, RequestState state, Service service, List<Message> messages, boolean streaming, GenerationCallback callback) {
        if (state.cancelled) {
            finish(requestId);
            return;
        }
        final Request request;
        try {
            request = buildRequest(service, messages, streaming);
        } catch (Exception e) {
            notifyError(requestId, callback, 0, e.getMessage());
            return;
        }
        Call call = httpClient.newCall(request);
        state.call = call;
        if (state.cancelled) {
            call.cancel();
            finish(requestId);
            return;
        }
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (call.isCanceled()) {
                    finish(requestId);
                    return;
                }
                notifyError(requestId, callback, 0, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    ResponseBody body = closeable.body();
                    if (!closeable.isSuccessful()) {
                        String detail = body == null ? null : readErrorMessage(body);
                        notifyError(requestId, callback, closeable.code(), detail);
                        return;
                    }
                    if (body == null) {
                        notifyError(requestId, callback, closeable.code(), "empty response");
                        return;
                    }
                    if (streaming) {
                        readStream(requestId, body, callback);
                    } else {
                        readSingle(requestId, body, callback);
                    }
                } catch (Exception e) {
                    if (!call.isCanceled()) {
                        notifyError(requestId, callback, 0, e.getMessage());
                    } else {
                        finish(requestId);
                    }
                }
            }
        });
    }

    private Request buildRequest(Service service, List<Message> messages, boolean streaming)
            throws Exception {
        return request(service, requestBody(service, basePayload(messages), streaming));
    }

    private JSONArray basePayload(List<Message> messages) throws Exception {
        JSONArray payload = new JSONArray();
        Role role = role();
        if (role != null && !TextUtils.isEmpty(role.getPrompt())) {
            payload.put(new JSONObject().put("role", "system").put("content", role.getPrompt()));
        }
        for (Message message : messages) {
            payload.put(encode(message));
        }
        return payload;
    }

    private JSONObject requestBody(Service service, JSONArray payload, boolean streaming) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", service.getModel());
        body.put("messages", payload);
        body.put("stream", streaming);
        body.put("temperature", AiConfig.getTemperature() / 10.0f);
        int effort = service.getReasoningEffort();
        if (effort > 0) {
            body.put("reasoning_effort", effortName(effort));
        } else if (ModelsCatalog.supportsReasoning(service.getModel())) {
            body.put("reasoning_effort", "none");
        }
        return body;
    }

    private Request request(Service service, JSONObject body) {
        String base = Service.normalizeUrl(service.getUrl());
        String url = base + (base.endsWith("/") ? "chat/completions" : "/chat/completions");
        return new Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer " + service.getKey())
                .addHeader("HTTP-Referer", "https://github.com/exteraless/exteraless")
                .addHeader("X-Title", "exteraless")
                .post(RequestBody.create(body.toString(), JSON))
                .build();
    }

    private void generateWithTools(String requestId, RequestState state, List<Message> messages, boolean streaming, GenerationCallback callback) {
        final Service service = service();
        if (service == null || TextUtils.isEmpty(service.getUrl())
                || TextUtils.isEmpty(service.getModel())) {
            notifyError(requestId, callback, 0, "service is not configured");
            return;
        }
        if (TextUtils.isEmpty(service.getKey())) {
            notifyError(requestId, callback, 0, "api key is not set");
            return;
        }
        if (state.cancelled) {
            finish(requestId);
            return;
        }
        generating.set(true);
        final ArrayList<Message> copy = new ArrayList<>(messages);
        new Thread(() -> runTools(requestId, state, service, copy, streaming, callback), "ai-tools").start();
    }

    private void runTools(String requestId, RequestState state, Service service, List<Message> messages, boolean streaming,
                          GenerationCallback callback) {
        boolean thinkingReported = false;
        try {
            JSONArray payload = basePayload(messages);
            for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
                if (state.cancelled) {
                    finish(requestId);
                    return;
                }
                JSONObject body = requestBody(service, payload, false);
                body.put("tools", toolHandler.definitions());
                body.put("tool_choice", round == MAX_TOOL_ROUNDS - 1 ? "none" : "auto");
                Call call = httpClient.newCall(request(service, body));
                state.call = call;
                if (state.cancelled) {
                    call.cancel();
                    finish(requestId);
                    return;
                }
                JSONObject message;
                try (Response response = call.execute()) {
                    ResponseBody responseBody = response.body();
                    if (!response.isSuccessful()) {
                        String detail = responseBody == null ? null : readErrorMessage(responseBody);
                        int code = response.code();
                        if (round == 0 && code >= 400 && code < 500 && code != 401 && code != 403 && code != 429) {
                            List<Message> fallback = toolHandler.fallback();
                            if (fallback != null && !fallback.isEmpty()) {
                                FileLog.e("AiClient: tools rejected (" + code + ", " + detail + "), falling back");
                                state.call = null;
                                generatePlain(requestId, state, fallback, streaming, callback);
                                return;
                            }
                        }
                        notifyError(requestId, callback, code, detail);
                        return;
                    }
                    if (responseBody == null) {
                        notifyError(requestId, callback, response.code(), "empty response");
                        return;
                    }
                    JSONArray choices = new JSONObject(responseBody.string()).optJSONArray("choices");
                    message = choices == null || choices.length() == 0 ? null
                            : choices.getJSONObject(0).optJSONObject("message");
                }
                if (message == null) {
                    notifyError(requestId, callback, 0, "empty response");
                    return;
                }
                String reasoning = reasoningOf(message);
                if (!TextUtils.isEmpty(reasoning)) {
                    if (!thinkingReported) {
                        thinkingReported = true;
                        notifyThinking(callback);
                    }
                    notifyReasoning(callback, reasoning.endsWith("\n") ? reasoning : reasoning + "\n");
                }
                JSONArray calls = message.optJSONArray("tool_calls");
                if (calls == null || calls.length() == 0) {
                    String content = text(message, "content");
                    if (content == null) {
                        notifyError(requestId, callback, 0, "empty response");
                        return;
                    }
                    ReasoningFilter filter = new ReasoningFilter();
                    String visible = filter.filter(content) + filter.flush();
                    String thought = filter.consumeReasoning();
                    if (thought != null) {
                        notifyReasoning(callback, thought);
                    }
                    notifyResponse(requestId, callback, visible);
                    return;
                }
                JSONObject assistant = new JSONObject().put("role", "assistant")
                        .put("content", message.isNull("content") ? JSONObject.NULL : message.opt("content"))
                        .put("tool_calls", calls);
                payload.put(assistant);
                for (int i = 0; i < calls.length(); i++) {
                    JSONObject toolCall = calls.optJSONObject(i);
                    if (toolCall == null) {
                        continue;
                    }
                    JSONObject function = toolCall.optJSONObject("function");
                    String name = function == null ? "" : function.optString("name");
                    JSONObject arguments;
                    try {
                        String raw = function == null ? null : function.optString("arguments", "{}");
                        arguments = TextUtils.isEmpty(raw) ? new JSONObject() : new JSONObject(raw);
                    } catch (Exception e) {
                        arguments = new JSONObject();
                    }
                    if (!thinkingReported) {
                        thinkingReported = true;
                        notifyThinking(callback);
                    }
                    notifyReasoning(callback, "\u2192 " + toolHandler.describe(name, arguments) + "\n");
                    String result;
                    try {
                        result = toolHandler.call(name, arguments);
                    } catch (Throwable t) {
                        result = "error: " + t.getMessage();
                    }
                    payload.put(new JSONObject().put("role", "tool")
                            .put("tool_call_id", toolCall.optString("id"))
                            .put("content", result == null ? "" : result));
                }
            }
            notifyError(requestId, callback, 0, "too many tool calls");
        } catch (Exception e) {
            if (state.cancelled) {
                finish(requestId);
            } else {
                notifyError(requestId, callback, 0, e.getMessage());
            }
        }
    }

    private static JSONObject encode(Message message) throws Exception {
        JSONObject encoded = new JSONObject();
        encoded.put("role", message.role());
        List<ImagePart> images = message.getImages();
        boolean hasImage = false;
        for (int a = 0; a < images.size(); a++) {
            ImagePart image = images.get(a);
            if (image != null && image.getData() != null && image.getData().length > 0) {
                hasImage = true;
                break;
            }
        }
        if (!hasImage) {
            encoded.put("content", message.content());
            return encoded;
        }
        JSONArray parts = new JSONArray();
        if (!TextUtils.isEmpty(message.content())) {
            parts.put(new JSONObject().put("type", "text").put("text", message.content()));
        }
        for (int a = 0; a < images.size(); a++) {
            ImagePart image = images.get(a);
            if (image == null || image.getData() == null || image.getData().length == 0) {
                continue;
            }
            String data = "data:" + image.getMimeType() + ";base64,"
                    + Base64.encodeToString(image.getData(), Base64.NO_WRAP);
            parts.put(new JSONObject().put("type", "image_url")
                    .put("image_url", new JSONObject().put("url", data)));
        }
        encoded.put("content", parts);
        return encoded;
    }

    private void readStream(String requestId, ResponseBody body, GenerationCallback callback)
            throws IOException {
        ReasoningFilter filter = new ReasoningFilter();
        StringBuilder full = new StringBuilder();
        boolean reasoningReported = false;
        BufferedSource source = body.source();
        while (!source.exhausted()) {
            String line = readLine(source);
            if (line == null || !line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.isEmpty()) {
                continue;
            }
            if ("[DONE]".equals(data)) {
                break;
            }
            String[] delta = extractDelta(data);
            if (delta == null) {
                continue;
            }
            if (delta[1] != null) {
                if (!reasoningReported) {
                    reasoningReported = true;
                    notifyThinking(callback);
                }
                notifyReasoning(callback, delta[1]);
                continue;
            }
            String visible = filter.filter(delta[0]);
            if (filter.consumeReasoningSignal() && !reasoningReported) {
                reasoningReported = true;
                notifyThinking(callback);
            }
            String thought = filter.consumeReasoning();
            if (thought != null) {
                notifyReasoning(callback, thought);
            }
            if (visible.isEmpty()) {
                continue;
            }
            full.append(visible);
            notifyChunk(callback, visible);
            if (full.length() >= STREAM_SYMBOLS_LIMIT) {
                break;
            }
        }
        String tail = filter.flush();
        if (!tail.isEmpty()) {
            full.append(tail);
            notifyChunk(callback, tail);
        }
        notifyResponse(requestId, callback, full.toString());
    }

    private static String readLine(BufferedSource source) throws IOException {
        long newline = source.indexOf((byte) '\n', 0, MAX_SSE_LINE_BYTES);
        String line;
        if (newline != -1) {
            line = source.readUtf8(newline);
            source.skip(1);
        } else if (source.request(MAX_SSE_LINE_BYTES)) {
            throw new IOException("stream line is too long");
        } else {
            line = source.readUtf8();
        }
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        return line;
    }

    private void readSingle(String requestId, ResponseBody body, GenerationCallback callback)
            throws Exception {
        JSONObject parsed = new JSONObject(body.string());
        JSONArray choices = parsed.optJSONArray("choices");
        String content = null;
        if (choices != null && choices.length() > 0) {
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            if (message != null) {
                content = text(message, "content");
            }
        }
        if (content == null) {
            notifyError(requestId, callback, 0, "empty response");
            return;
        }
        ReasoningFilter filter = new ReasoningFilter();
        String visible = filter.filter(content) + filter.flush();
        notifyResponse(requestId, callback, visible);
    }

    private static String text(JSONObject json, String key) {
        if (json == null || json.isNull(key)) {
            return null;
        }
        String value = json.optString(key, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    private static String[] extractDelta(String data) {
        try {
            JSONArray choices = new JSONObject(data).optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return null;
            }
            JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
            if (delta == null) {
                return null;
            }
            String content = text(delta, "content");
            if (!TextUtils.isEmpty(content)) {
                return new String[]{content, null};
            }
            String reasoning = reasoningOf(delta);
            if (reasoning != null) {
                return new String[]{null, reasoning};
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String reasoningOf(JSONObject delta) {
        for (String field : REASONING_FIELDS) {
            Object value = delta.opt(field);
            if (value instanceof String && !((String) value).isEmpty()) {
                return (String) value;
            }
            if (value instanceof JSONObject) {
                String nested = text((JSONObject) value, "content");
                if (!TextUtils.isEmpty(nested)) {
                    return nested;
                }
            }
            if (value instanceof JSONArray) {
                JSONArray items = (JSONArray) value;
                for (int a = 0; a < items.length(); a++) {
                    JSONObject item = items.optJSONObject(a);
                    if (item == null) {
                        continue;
                    }
                    String entry = text(item, "text");
                    if (entry == null) {
                        entry = text(item, "summary");
                    }
                    if (entry != null) {
                        return entry;
                    }
                }
            }
        }
        return null;
    }

    private static String readErrorMessage(ResponseBody body) {
        try {
            String raw = body.string();
            JSONObject error = new JSONObject(raw).optJSONObject("error");
            if (error != null) {
                String message = text(error, "message");
                if (!TextUtils.isEmpty(message)) {
                    return message;
                }
            }
            return raw;
        } catch (Exception e) {
            return null;
        }
    }

    /** Loads a local image for an AI request, downscaling it when the file is too large. */
    public static ImagePart loadImagePart(String path) {
        ImagePayload payload = loadImage(path);
        return payload == null ? null : new ImagePart(payload.data, payload.mimeType);
    }

    private static ImagePayload loadImage(String path) {
        if (TextUtils.isEmpty(path)) {
            return null;
        }
        final String lower = path.toLowerCase(Locale.ROOT);
        final String mimeType;
        if (lower.endsWith(".png")) {
            mimeType = "image/png";
        } else if (lower.endsWith(".webp")) {
            mimeType = "image/webp";
        } else if (lower.endsWith(".heic") || lower.endsWith(".heif")) {
            mimeType = "image/heic";
        } else if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            mimeType = "image/jpeg";
        } else {
            return null;
        }
        final File file = new File(path);
        if (!file.isFile() || file.length() == 0) {
            return null;
        }
        if (file.length() > MAX_IMAGE_BYTES) {
            return compressImage(path);
        }
        try (FileInputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream((int) file.length());
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new ImagePayload(out.toByteArray(), mimeType);
        } catch (IOException e) {
            FileLog.e(e);
            return null;
        }
    }

    private static ImagePayload compressImage(String path) {
        final BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / options.inSampleSize > MAX_IMAGE_SIDE || bounds.outHeight / options.inSampleSize > MAX_IMAGE_SIDE) {
            options.inSampleSize *= 2;
        }
        final Bitmap bitmap = BitmapFactory.decodeFile(path, options);
        if (bitmap == null) {
            return null;
        }
        try {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int quality = 85; quality >= 55; quality -= 10) {
                out.reset();
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
                if (out.size() <= MAX_IMAGE_BYTES) {
                    return new ImagePayload(out.toByteArray(), "image/jpeg");
                }
            }
            return null;
        } finally {
            bitmap.recycle();
        }
    }

    private static ArrayList<Message> trimHistory(List<Message> history) {
        return AiConfig.trimHistory(history);
    }

    private static final class ImagePayload {

        final byte[] data;
        final String mimeType;

        ImagePayload(byte[] data, String mimeType) {
            this.data = data;
            this.mimeType = mimeType;
        }
    }

    private static final class HistoryCallback implements GenerationCallback {

        private final String prompt;
        private final GenerationCallback target;

        HistoryCallback(String prompt, GenerationCallback target) {
            this.prompt = prompt;
            this.target = target;
        }

        @Override
        public void onChunk(String chunk) {
            target.onChunk(chunk);
        }

        @Override
        public void onResponse(String response) {
            final ArrayList<Message> history = AiConfig.getConversationHistory();
            history.add(new Message("user", prompt));
            history.add(new Message("assistant", response));
            AiConfig.saveConversationHistory(trimHistory(history));
            target.onResponse(response);
        }

        @Override
        public void onError(int code, String message) {
            target.onError(code, message);
        }

        @Override
        public void onThinking() {
            target.onThinking();
        }

        @Override
        public void onReasoning(String chunk) {
            target.onReasoning(chunk);
        }
    }

    private void finish(String requestId) {
        requests.remove(requestId);
        if (requests.isEmpty()) {
            generating.set(false);
        }
    }

    private void notifyChunk(GenerationCallback callback, String chunk) {
        AndroidUtilities.runOnUIThread(() -> callback.onChunk(chunk));
    }

    private void notifyThinking(GenerationCallback callback) {
        AndroidUtilities.runOnUIThread(callback::onThinking);
    }

    private void notifyReasoning(GenerationCallback callback, String chunk) {
        AndroidUtilities.runOnUIThread(() -> callback.onReasoning(chunk));
    }

    private void notifyResponse(String requestId, GenerationCallback callback, String response) {
        finish(requestId);
        AndroidUtilities.runOnUIThread(() -> callback.onResponse(response));
    }

    private void notifyError(String requestId, GenerationCallback callback, int code,
                             String message) {
        finish(requestId);
        FileLog.e("AiClient: request failed, code " + code + ", " + message);
        AndroidUtilities.runOnUIThread(() -> callback.onError(code, message));
    }
}
