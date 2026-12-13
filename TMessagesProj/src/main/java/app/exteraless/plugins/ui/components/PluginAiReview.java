package app.exteraless.plugins.ui.components;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.exteraless.ai.AiConfig;
import app.exteraless.ai.data.Message;
import app.exteraless.ai.data.Role;
import app.exteraless.ai.network.Client;
import app.exteraless.ai.ui.AiResponseSheet;
import app.exteraless.plugins.Plugin;
import app.exteraless.plugins.PluginCapabilityScan;

public final class PluginAiReview {

    private static final int MAX_SOURCE = 48 * 1024;
    private static final long CACHE_TTL = 5 * 60 * 1000L;
    private static final String REVIEW_ROLE = "You review third-party plugin code for a Telegram client. Keep the answer in this shape. First line: the verdict in one word — SAFE, SUSPICIOUS or DANGEROUS — and one sentence saying why. Then the findings, one per item: a single short line each — what the code does and where. Right after each finding put the long part inside <details><summary>short title</summary> the explanation, the quoted line and the reasoning </details>. Keep everything outside those tags short enough to read at a glance. If there are no findings, say so in a single line. Do not retell the code, do not give general advice, do not invent what is not in the source.";
    private static final String REVIEW_PROMPT = "Review this Telegram client plugin for anything that could harm the user: hidden data collection, sending messages or files to third parties, credential theft, code downloaded at runtime.\n\nWrite the answer in %2$s.\n\nPlugin: %1$s\n\nSource:\n```python\n%3$s\n```";
    private static final String REVIEW_TOOLS_PROMPT = "Review this Telegram client plugin for anything that could harm the user: hidden data collection, sending messages or files to third parties, credential theft, code downloaded at runtime.\n\nWrite the answer in %2$s.\n\nPlugin: %1$s\n\nThe source is not included here — read it with the tools. Files: %3$s.\nEmbedded data (base64 strings and binary files): %4$s\n\nRead every file to the end with read_source, a range at a time, and decode every embedded blob with decode_base64 to see what it really contains: code, DEX, native libraries, URLs, keys. Base the verdict only on what you actually read, and say which parts you could not inspect.";

    private static final Map<String, Cached> CACHE = new HashMap<>();

    private static final class Cached {

        final String answer;
        final long time;

        Cached(String answer, long time) {
            this.answer = answer;
            this.time = time;
        }
    }

    private PluginAiReview() {
    }

    public static boolean canReview(File file) {
        if (!AiConfig.getDisableTools() && file != null && file.isFile() && file.length() <= PluginReviewTools.MAX_FILE) {
            return true;
        }
        return PluginFileViewer.canOpen(file);
    }

    public static boolean isCached(File file) {
        return file != null && !TextUtils.isEmpty(cached(cacheKey(file)));
    }

    public static void review(Context context, Theme.ResourcesProvider resourcesProvider,
                              File file, Plugin plugin, Map<String, List<String>> capabilities) {
        if (context == null || file == null) {
            return;
        }
        String source = file.length() <= PluginFileViewer.MAX_SIZE ? PluginFileViewer.readSource(file) : null;
        String plainPrompt = null;
        if (!TextUtils.isEmpty(source)) {
            if (source.length() > MAX_SOURCE) {
                source = source.substring(0, MAX_SOURCE);
            }
            plainPrompt = buildPrompt(plugin, capabilities, source);
        }
        Role role = new Role(getString(R.string.PluginsAiReview), REVIEW_ROLE);
        String key = cacheKey(file);
        final String plain = plainPrompt;
        if (AiConfig.getDisableTools()) {
            if (plain != null) {
                AiResponseSheet.show(context, resourcesProvider, plain, false, null, role, false,
                        cached(key), answer -> remember(key, answer));
            }
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<Message> fallback = null;
            if (plain != null) {
                fallback = new ArrayList<>();
                fallback.add(new Message("user", plain));
            }
            PluginReviewTools tools = PluginReviewTools.load(file, fallback);
            String toolsPrompt = tools == null ? null : buildToolsPrompt(plugin, capabilities, tools);
            AndroidUtilities.runOnUIThread(() -> {
                if (tools == null) {
                    if (plain != null) {
                        AiResponseSheet.show(context, resourcesProvider, plain, false, null, role, false,
                                cached(key), answer -> remember(key, answer));
                    }
                    return;
                }
                Client client = new Client.Builder().roleOverride(role).tools(tools).build();
                AiResponseSheet.show(context, resourcesProvider, toolsPrompt, false, null, role, false,
                        cached(key), answer -> remember(key, answer), client);
            });
        });
    }

    private static String cacheKey(File file) {
        return file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified()
                + "|" + language() + "|" + AiConfig.getDisableTools();
    }

    private static synchronized String cached(String key) {
        forget();
        Cached entry = CACHE.get(key);
        return entry == null ? null : entry.answer;
    }

    private static synchronized void remember(String key, String answer) {
        forget();
        if (!TextUtils.isEmpty(answer)) {
            CACHE.put(key, new Cached(answer, System.currentTimeMillis()));
        }
    }

    private static void forget() {
        long now = System.currentTimeMillis();
        Iterator<Cached> iterator = CACHE.values().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().time > CACHE_TTL) {
                iterator.remove();
            }
        }
    }

    private static String language() {
        try {
            String name = LocaleController.getInstance().getCurrentLocale()
                    .getDisplayLanguage(Locale.ENGLISH);
            return TextUtils.isEmpty(name) ? "English" : name;
        } catch (Exception e) {
            return "English";
        }
    }

    private static String buildToolsPrompt(Plugin plugin, Map<String, List<String>> capabilities,
                                           PluginReviewTools tools) {
        return String.format(Locale.US, REVIEW_TOOLS_PROMPT,
                facts(plugin, capabilities), language(), tools.summary(), tools.blobSummary());
    }

    private static String facts(Plugin plugin, Map<String, List<String>> capabilities) {
        StringBuilder facts = new StringBuilder();
        if (plugin != null) {
            facts.append(plugin.name == null ? plugin.id : plugin.name);
            if (!TextUtils.isEmpty(plugin.version)) {
                facts.append(" ").append(plugin.version);
            }
            if (!TextUtils.isEmpty(plugin.author)) {
                facts.append(" — ").append(plugin.author);
            }
        }
        List<String> found = PluginCapabilityScan.ordered(capabilities);
        if (found != null && !found.isEmpty()) {
            facts.append("\n").append(TextUtils.join(", ", found));
        }
        PluginCapabilityScan.DexInfo dex = PluginCapabilityScan.dexInfo(capabilities);
        if (dex != null) {
            facts.append("\nEmbedded DEX: ").append(dex.size).append(" bytes, ")
                    .append(dex.loaded ? "loaded and run by the plugin" : "never loaded by the plugin code")
                    .append(", classes: ").append(TextUtils.join(", ", dex.classes));
            if (dex.moreClasses > 0) {
                facts.append(" and ").append(dex.moreClasses).append(" more");
            }
            List<String> uses = new ArrayList<>();
            for (String permission : PluginCapabilityScan.ordered(capabilities)) {
                for (String evidence : PluginCapabilityScan.evidenceOf(capabilities, permission)) {
                    if (evidence.startsWith("DEX: ")) {
                        uses.add(evidence.substring(5));
                    }
                }
            }
            if (!uses.isEmpty()) {
                facts.append("\nDEX references: ").append(TextUtils.join(", ", uses));
            }
        }
        return facts.toString();
    }

    private static String buildPrompt(Plugin plugin, Map<String, List<String>> capabilities,
                                      String source) {
        return String.format(Locale.US, REVIEW_PROMPT,
                facts(plugin, capabilities), language(), source);
    }
}
