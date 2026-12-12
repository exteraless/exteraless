/*
 * This is the source code of OctoGram for Android
 * It is licensed under GNU GPL v2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright OctoGram, 2023-2025.
 */

package tw.nekomimi.nekogram.translate;

import android.graphics.Typeface;
import android.text.Html;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;
import android.text.util.Linkify;

import androidx.core.text.HtmlCompat;
import androidx.core.util.Pair;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaDataController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.TextStyleSpan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.regex.Pattern;

/** @noinspection UnnecessaryUnicodeEscape, SequencedCollectionMethodCanBeUsed */
public class HTMLKeeper {
    final private static String[] list_html_params = new String[]{"b", "i", "u", "s", "tt", "a", "q", "tg-emoji", "blockquote", "tg-pre"};
    private static final String[] OPEN_TAGS = new String[list_html_params.length];
    private static final String[] CLOSE_TAGS = new String[list_html_params.length];
    private static final String[][] STRANGE_SPACE_OPEN = new String[list_html_params.length][];
    private static final String[][] STRANGE_SPACE_CLOSE = new String[list_html_params.length][];
    private static final String[] SPACED_OPEN = new String[list_html_params.length];
    private static final String[] SPACED_OPEN_FIXED = new String[list_html_params.length];
    private static final String[] SPACED_CLOSE = new String[list_html_params.length];
    private static final String[] SPACED_CLOSE_FIXED = new String[list_html_params.length];
    private static final String[] DOUBLE_OPEN_PREFIX = new String[list_html_params.length];
    private static final String[] DOUBLE_CLOSE_PREFIX = new String[list_html_params.length];
    private static final String[][] DOUBLE_OPEN = new String[list_html_params.length][list_html_params.length];
    private static final String[][] DOUBLE_OPEN_FIXED = new String[list_html_params.length][list_html_params.length];
    private static final String[][] DOUBLE_CLOSE = new String[list_html_params.length][list_html_params.length];
    private static final String[][] DOUBLE_CLOSE_FIXED = new String[list_html_params.length][list_html_params.length];

    static {
        for (int a = 0; a < list_html_params.length; a++) {
            String p = list_html_params[a];
            OPEN_TAGS[a] = "<" + p + ">";
            CLOSE_TAGS[a] = "</" + p + ">";
            STRANGE_SPACE_OPEN[a] = new String[]{"< " + p + ">", "<" + p + " >", "< " + p + " >"};
            STRANGE_SPACE_CLOSE[a] = new String[]{"</ " + p + ">", "< / " + p + ">", "< /" + p + ">", "< /" + p + " >", "</" + p + " >", "< / " + p + " >"};
            SPACED_OPEN[a] = " <" + p + "> ";
            SPACED_OPEN_FIXED[a] = " <" + p + ">";
            SPACED_CLOSE[a] = " </" + p + "> ";
            SPACED_CLOSE_FIXED[a] = "</" + p + "> ";
            DOUBLE_OPEN_PREFIX[a] = "<" + p + "-";
            DOUBLE_CLOSE_PREFIX[a] = "</" + p + "-";
            for (int b = 0; b < list_html_params.length; b++) {
                String q = list_html_params[b];
                DOUBLE_OPEN[a][b] = "<" + p + "-" + q + ">";
                DOUBLE_OPEN_FIXED[a][b] = "<" + p + "><" + q + ">";
                DOUBLE_CLOSE[a][b] = "</" + p + "-" + q + ">";
                DOUBLE_CLOSE_FIXED[a][b] = "</" + q + "></" + p + ">";
            }
        }
    }

    private static void appendEscapedHtml(StringBuilder out, CharSequence text, int start, int end) {
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> out.append(c);
            }
        }
    }

    private static String escapeHtml(String text) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        appendEscapedHtml(out, text, 0, text.length());
        return out.toString();
    }

    private static int decodeEntity(String name) {
        switch (name) {
            case "amp":
                return '&';
            case "lt":
                return '<';
            case "gt":
                return '>';
            case "quot":
                return '"';
            case "apos":
                return '\'';
            case "nbsp":
                return '\u00A0';
        }
        if (name.length() < 2 || name.charAt(0) != '#') {
            return -1;
        }
        boolean hex = name.charAt(1) == 'x' || name.charAt(1) == 'X';
        int from = hex ? 2 : 1;
        if (from >= name.length()) {
            return -1;
        }
        int value = 0;
        for (int i = from; i < name.length(); i++) {
            int digit = Character.digit(name.charAt(i), hex ? 16 : 10);
            if (digit < 0) {
                return -1;
            }
            value = value * (hex ? 16 : 10) + digit;
            if (value > Character.MAX_CODE_POINT) {
                return -1;
            }
        }
        return value;
    }

    private static String unescapeHtml(String text) {
        int amp = text.indexOf('&');
        if (amp < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        out.append(text, 0, amp);
        int i = amp;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '&') {
                int semicolon = text.indexOf(';', i + 1);
                if (semicolon > i + 1 && semicolon - i <= 10) {
                    int codePoint = decodeEntity(text.substring(i + 1, semicolon));
                    if (codePoint >= 0) {
                        out.appendCodePoint(codePoint);
                        i = semicolon + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static final Pattern PATTERN_A_HREF = Pattern.compile("<a href=\".*?\">");
    private static final Pattern PATTERN_SPAN_COLOR_TO_Q = Pattern.compile("<span style=\"color:.*?;\">(.*?)</span>");
    private static final Pattern PATTERN_Q_TO_SPAN_COLOR = Pattern.compile("<q>(.*?)</q>");
    private static final Pattern PATTERN_TRAILING_NEWLINE = Pattern.compile("[\n\r]$");
    private static final Pattern PATTERN_NEWLINE_TO_BR = Pattern.compile("\n");

    private static void toHtml(StringBuilder out, Spanned text, int end) {
        ArrayList<CharacterStyle> lastActiveSpans = new ArrayList<>();

        int next;
        for (int i = 0; i < end; i = next) {
            next = text.nextSpanTransition(i, end, CharacterStyle.class);
            CharacterStyle[] spans = text.getSpans(i, next, CharacterStyle.class);
            Arrays.sort(spans, (o1, o2) -> {
                int priority1 = 0;
                if (o1 instanceof PreSpan || o1 instanceof BlockquoteSpan) {
                    priority1 = 2;
                } else if (o1 instanceof URLSpan) {
                    priority1 = 1;
                }
                int priority2 = 0;
                if (o2 instanceof PreSpan || o2 instanceof BlockquoteSpan) {
                    priority2 = 2;
                } else if (o2 instanceof URLSpan) {
                    priority2 = 1;
                }
                return Integer.compare(priority2, priority1);
            });

            ArrayList<CharacterStyle> currentActiveSpans = new ArrayList<>(Arrays.asList(spans));

            for (int j = lastActiveSpans.size() - 1; j >= 0; j--) {
                CharacterStyle lastSpan = lastActiveSpans.get(j);
                if (!currentActiveSpans.contains(lastSpan)) {
                    closeTagFor(out, lastSpan);
                }
            }

            for (CharacterStyle currentSpan : currentActiveSpans) {
                if (!lastActiveSpans.contains(currentSpan)) {
                    openTagFor(out, currentSpan);
                }
            }

            appendEscapedHtml(out, text, i, next);

            lastActiveSpans = currentActiveSpans;
        }

        for (int j = lastActiveSpans.size() - 1; j >= 0; j--) {
            closeTagFor(out, lastActiveSpans.get(j));
        }
    }

    private static void openTagFor(StringBuilder out, CharacterStyle span) {
        if (span instanceof StyleSpan) {
            int style = ((StyleSpan) span).getStyle();
            if ((style & Typeface.BOLD) != 0) {
                out.append("<b>");
            }
            if ((style & Typeface.ITALIC) != 0) {
                out.append("<i>");
            }
        } else if (span instanceof TypefaceSpan) {
            out.append("<tt>");
        } else if (span instanceof UnderlineSpan) {
            out.append("<u>");
        } else if (span instanceof StrikethroughSpan) {
            out.append("<s>");
        } else if (span instanceof URLSpan) {
            String url = ((URLSpan) span).getURL();
            out.append("<a href=\"").append(url != null ? escapeHtml(url) : "null").append("\">");
        } else if (span instanceof ForegroundColorSpan) {
            out.append("<q>");
        } else if (span instanceof BlockquoteSpan) {
            out.append("<blockquote>");
        } else if (span instanceof PreSpan) {
            String language = ((PreSpan) span).language;
            out.append("<tg-pre language=\"").append(escapeHtml(language != null ? language : "")).append("\">");
        }
    }

    private static void closeTagFor(StringBuilder out, CharacterStyle span) {
        if (span instanceof StyleSpan) {
            int style = ((StyleSpan) span).getStyle();
            if ((style & Typeface.BOLD) != 0) {
                out.append("</b>");
            }
            if ((style & Typeface.ITALIC) != 0) {
                out.append("</i>");
            }
        } else if (span instanceof TypefaceSpan) {
            out.append("</tt>");
        } else if (span instanceof UnderlineSpan) {
            out.append("</u>");
        } else if (span instanceof StrikethroughSpan) {
            out.append("</s>");
        } else if (span instanceof URLSpan) {
            out.append("</a>");
        } else if (span instanceof ForegroundColorSpan) {
            out.append("</q>");
        } else if (span instanceof BlockquoteSpan) {
            out.append("</blockquote>");
        } else if (span instanceof PreSpan) {
            out.append("</tg-pre>");
        }
    }

    public static String entitiesToHtml(String text, ArrayList<TLRPC.MessageEntity> entities, boolean includeLink) {
        if (text == null || entities == null) {
            return text;
        }
        text = text.replace("\n", "\u2029");
        if (!includeLink) {
            text = text.replace("<", "\u2027");
        }
        SpannableStringBuilder messSpan = SpannableStringBuilder.valueOf(text);

        ArrayList<TLRPC.MessageEntity> entitiesForOldLogic = new ArrayList<>();
        ArrayList<TLRPC.MessageEntity> entitiesForNewLogic = new ArrayList<>();

        for (TLRPC.MessageEntity entity : entities) {
            if (entity instanceof TLRPC.TL_messageEntityBlockquote || entity instanceof TLRPC.TL_messageEntityPre pre && pre.offset + pre.length == text.length()) { // TODO: Handle Pre Entities that are not at the end
                entitiesForNewLogic.add(entity);
            } else {
                entitiesForOldLogic.add(entity);
            }
        }

        MediaDataController.addTextStyleRuns(entitiesForOldLogic, text, messSpan);
        CharacterStyle[] mSpans = messSpan.getSpans(0, messSpan.length(), CharacterStyle.class);
        for (CharacterStyle mSpan : mSpans) {
            if (mSpan instanceof TextStyleSpan) {
                int start = messSpan.getSpanStart(mSpan);
                int end = messSpan.getSpanEnd(mSpan);
                boolean isBold = (((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_BOLD) > 0;
                boolean isItalic = (((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_ITALIC) > 0;
                if (isBold && !isItalic || isBold && !includeLink) {
                    messSpan.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (!isBold && isItalic || isItalic && !includeLink) {
                    messSpan.setSpan(new StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (isBold && isItalic && includeLink) {
                    messSpan.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_MONO) > 0) {
                    messSpan.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_UNDERLINE) > 0) {
                    messSpan.setSpan(new UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_STRIKE) > 0) {
                    messSpan.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_SPOILER) > 0) {
                    messSpan.setSpan(new ForegroundColorSpan(Theme.getColor(Theme.key_chat_messagePanelText)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_URL) > 0) {
                    String url = ((TextStyleSpan) mSpan).getTextStyleRun().urlEntity.url;
                    if (url != null || !includeLink) {
                        messSpan.setSpan(new URLSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                if ((((TextStyleSpan) mSpan).getStyleFlags() & TextStyleSpan.FLAG_STYLE_MENTION) > 0) {
                    if (((TextStyleSpan) mSpan).getTextStyleRun().urlEntity instanceof TLRPC.TL_messageEntityMentionName) {
                        long id = ((TLRPC.TL_messageEntityMentionName) ((TextStyleSpan) mSpan).getTextStyleRun().urlEntity).user_id;
                        messSpan.setSpan(new URLSpan("tg://user?id=" + id), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }
        }

        for (TLRPC.MessageEntity entity : entitiesForNewLogic) {
            if (entity == null || entity.length <= 0 || entity.offset < 0 || entity.offset >= messSpan.length() || (entity.offset + entity.length) > messSpan.length()) {
                continue;
            }
            int start = entity.offset;
            int end = entity.offset + entity.length;
            if (entity instanceof TLRPC.TL_messageEntityBlockquote) {
                messSpan.setSpan(new BlockquoteSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (entity instanceof TLRPC.TL_messageEntityPre) {
                messSpan.setSpan(new PreSpan(entity.language), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        StringBuilder out = new StringBuilder();
        toHtml(out, messSpan, messSpan.length());
        String html_result = out.toString();

        if (!includeLink) {
            html_result = PATTERN_A_HREF.matcher(html_result).replaceAll("<a>");
            html_result = PATTERN_SPAN_COLOR_TO_Q.matcher(html_result).replaceAll("<q>$1</q>");
            html_result = unescapeHtml(html_result);
        } else {
            html_result = html_result.replace("&#8233;", "\u2029");
        }
        html_result = html_result.replace("\u2029", "\n");
        return html_result;
    }

    public static Pair<String, ArrayList<TLRPC.MessageEntity>> htmlToEntities(String text, ArrayList<TLRPC.MessageEntity> entities, boolean internalLinks) {
        return htmlToEntities(text, entities, internalLinks, true);
    }

    public static Pair<String, ArrayList<TLRPC.MessageEntity>> htmlToEntities(String text, ArrayList<TLRPC.MessageEntity> entities, boolean internalLinks, boolean withFixes) {
        ArrayList<TLRPC.MessageEntity> returnEntities = new ArrayList<>();
        ArrayList<TLRPC.MessageEntity> copyEntities = null;
        if (entities != null) {
            copyEntities = new ArrayList<>(entities);
        }
        if (withFixes) {
            text = fixDoubleSpace(text);
            text = fixDoubleHtmlElement(text);
            text = fixStrangeSpace(text);
            text = fixHtmlCorrupted(text);
            text = text.replace("<a>", "<a href=\"https://telegram.org/\">");
            text = PATTERN_Q_TO_SPAN_COLOR.matcher(text).replaceAll("<span style=\"color:#000000;\">$1</span>");
            text = text.replace("\u2027", "&lt;");
            text = text.replace("\u0327", "<");
        }
        text = PATTERN_TRAILING_NEWLINE.matcher(text).replaceAll("");
        text = text.replace("\n", "<br/>");
        text = PATTERN_NEWLINE_TO_BR.matcher(text).replaceAll("<br/>");
        SpannableString htmlParsed = new SpannableString(fromHtml("<inject>" + text + "</inject>", new HTMLTagAttributesHandler(new CustomElementHandler())));
        if (internalLinks) {
            AndroidUtilities.addLinksSafe(htmlParsed, Linkify.WEB_URLS | Linkify.PHONE_NUMBERS, false, true);
        }
        CharacterStyle[] mSpans = htmlParsed.getSpans(0, htmlParsed.length(), CharacterStyle.class);
        for (CharacterStyle mSpan : mSpans) {
            int start = htmlParsed.getSpanStart(mSpan);
            int end = htmlParsed.getSpanEnd(mSpan);
            TLRPC.MessageEntity entity = null;
            if (mSpan instanceof URLSpan urlSpan) {
                if (copyEntities != null) {
                    for (int i = 0; i < copyEntities.size(); i++) {
                        TLRPC.MessageEntity old_entity = copyEntities.get(i);
                        boolean found = false;
                        if (old_entity instanceof TLRPC.TL_messageEntityMentionName) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityMentionName();
                            ((TLRPC.TL_messageEntityMentionName) entity).user_id = ((TLRPC.TL_messageEntityMentionName) old_entity).user_id;
                        } else if (old_entity instanceof TLRPC.TL_inputMessageEntityMentionName) {
                            found = true;
                            entity = new TLRPC.TL_inputMessageEntityMentionName();
                            ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id = ((TLRPC.TL_inputMessageEntityMentionName) old_entity).user_id;
                        } else if (old_entity instanceof TLRPC.TL_messageEntityTextUrl) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityTextUrl();
                            entity.url = old_entity.url;
                        } else if (old_entity instanceof TLRPC.TL_messageEntityUrl) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityUrl();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityMention) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityMention();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityBotCommand) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityBotCommand();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityHashtag) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityHashtag();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityCashtag) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityCashtag();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityEmail) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityEmail();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityBankCard) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityBankCard();
                        } else if (old_entity instanceof TLRPC.TL_messageEntityPhone) {
                            found = true;
                            entity = new TLRPC.TL_messageEntityPhone();
                        }
                        if (found) {
                            copyEntities.remove(i);
                            break;
                        }
                    }
                } else {
                    entity = new TLRPC.TL_messageEntityTextUrl();
                    entity.url = urlSpan.getURL();
                }
            } else if (mSpan instanceof StyleSpan styleSpan) {
                entity = switch (styleSpan.getStyle()) {
                    case TextStyleSpan.FLAG_STYLE_BOLD -> new TLRPC.TL_messageEntityBold();
                    case TextStyleSpan.FLAG_STYLE_ITALIC -> new TLRPC.TL_messageEntityItalic();
                    default -> null;
                };
            } else if (mSpan instanceof TypefaceSpan) {
                entity = new TLRPC.TL_messageEntityCode();
            } else if (mSpan instanceof UnderlineSpan) {
                entity = new TLRPC.TL_messageEntityUnderline();
            } else if (mSpan instanceof StrikethroughSpan) {
                entity = new TLRPC.TL_messageEntityStrike();
            } else if (mSpan instanceof BlockquoteSpan) {
                entity = new TLRPC.TL_messageEntityBlockquote();
                entity.collapsed = true;
            } else if (mSpan instanceof PreSpan) {
                entity = new TLRPC.TL_messageEntityPre();
                entity.language = ((PreSpan) mSpan).language;
            } else if (mSpan instanceof ForegroundColorSpan) {
                entity = new TLRPC.TL_messageEntitySpoiler();
            } else if (mSpan instanceof AnimatedEmojiSpan animatedEmojiSpan) {
                TLRPC.TL_messageEntityCustomEmoji customEmoji = new TLRPC.TL_messageEntityCustomEmoji();
                customEmoji.document_id = animatedEmojiSpan.documentId;
                entity = customEmoji;
            }
            if (entity != null) {
                entity.offset = start;
                entity.length = end - start;
                returnEntities.add(entity);
            }
        }
        return Pair.create(htmlParsed.toString(), returnEntities);
    }

    // VARIOUS HTML FIXERS
    private static String fixStrangeSpace(String string) {
        if (string.indexOf("< ") < 0 && string.indexOf(" >") < 0 && string.indexOf("</ ") < 0) {
            return string;
        }
        for (int a = 0; a < list_html_params.length; a++) {
            for (String variant : STRANGE_SPACE_OPEN[a]) {
                string = string.replace(variant, OPEN_TAGS[a]);
            }
            for (String variant : STRANGE_SPACE_CLOSE[a]) {
                string = string.replace(variant, CLOSE_TAGS[a]);
            }
        }
        return string;
    }

    private static String fixDoubleSpace(String string) {
        if (string.indexOf(" <") < 0 && string.indexOf("> ") < 0) {
            return string;
        }
        for (int a = 0; a < list_html_params.length; a++) {
            string = string.replace(SPACED_OPEN[a], SPACED_OPEN_FIXED[a]);
            string = string.replace(SPACED_CLOSE[a], SPACED_CLOSE_FIXED[a]);
        }
        string = string.replace("<a> ", "<a>");
        string = string.replace(" </a>", "</a> ");
        return string;
    }

    private static String fixDoubleHtmlElement(String string) {
        if (string.indexOf('-') < 0) {
            return string;
        }
        for (int a = 0; a < list_html_params.length; a++) {
            if (string.indexOf(DOUBLE_OPEN_PREFIX[a]) < 0 && string.indexOf(DOUBLE_CLOSE_PREFIX[a]) < 0) {
                continue;
            }
            for (int b = 0; b < list_html_params.length; b++) {
                string = string.replace(DOUBLE_OPEN[a][b], DOUBLE_OPEN_FIXED[a][b]);
                string = string.replace(DOUBLE_CLOSE[a][b], DOUBLE_CLOSE_FIXED[a][b]);
            }
        }
        return string;
    }

    private static String fixHtmlCorrupted(String string) {
        ArrayList<String> listUnclosedTags = new ArrayList<>();
        ArrayList<String> listUnopenedTags = new ArrayList<>();
        HTMLTagStack stack = new HTMLTagStack();
        stack.parse(string);
        for (int i = 0; i < stack.stack.size(); i++) {
            HTMLTagPosition tagPosition = stack.stack.get(i);
            String tag = tagPosition.tag();
            tag = tag.replace("<", "").replace(">", "").replace(" ", "");
            if (!tag.contains("/")) {
                listUnclosedTags.add(0, tag);
                listUnopenedTags.add(0, tag);
            } else {
                tag = tag.replace("/", "");
                if (listUnclosedTags.contains(tag)) {
                    listUnclosedTags.remove(0);
                    listUnopenedTags.remove(0);
                } else if (!listUnclosedTags.isEmpty()) {
                    boolean isValidData = new ArrayList<>(Arrays.asList(list_html_params)).contains(tag);
                    String tagToReplace;
                    if (!listUnclosedTags.isEmpty()) {
                        tagToReplace = "/" + listUnclosedTags.get(0);
                        listUnclosedTags.remove(0);
                    } else if (!listUnopenedTags.isEmpty() && isValidData) {
                        tagToReplace = listUnopenedTags.get(0);
                        listUnopenedTags.remove(0);
                    } else {
                        continue;
                    }
                    stack.replace(tagPosition.start(), tagPosition.end(), "<" + tagToReplace + ">");
                }
            }
        }
        return stack.text;
    }

    public static Spanned fromHtml(String source) {
        return fromHtml(source, null);
    }

    public static Spanned fromHtml(String source, Html.TagHandler tagHandler) {
        return HtmlCompat.fromHtml(source, HtmlCompat.FROM_HTML_MODE_LEGACY, null, tagHandler);
    }

    public static class BlockquoteSpan extends CharacterStyle {
        @Override
        public void updateDrawState(TextPaint ds) {
        }
    }

    public static class PreSpan extends CharacterStyle {
        public final String language;

        public PreSpan(String language) {
            this.language = language;
        }

        @Override
        public void updateDrawState(TextPaint ds) {
        }
    }

    private record HTMLTagPosition(int start, int end, String tag) {
    }

    private static class HTMLTagStack {
        private final ArrayList<HTMLTagPosition> stack = new ArrayList<>();
        private String text;

        public void parse(String string) {
            stack.clear();
            int start;
            int end = 0;
            while (true) {
                start = string.indexOf("<", end);
                if (start == -1) {
                    break;
                }
                end = string.indexOf(">", start);
                if (end == -1) {
                    break;
                }
                String tag = string.substring(start + 1, end);
                stack.add(new HTMLTagPosition(start, end + 1, tag));
            }
            text = string;
        }

        public void replace(int start, int end, String string) {
            text = text.substring(0, start) + string + text.substring(end);
            parse(text);
        }
    }
}
