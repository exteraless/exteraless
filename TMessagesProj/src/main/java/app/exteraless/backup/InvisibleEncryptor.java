package app.exteraless.backup;

import android.text.TextUtils;

import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Обёртка бэкапа настроек в невидимые символы Unicode.
 *
 * Побайтовый порт com/exteragram/messenger/backup/InvisibleEncryptor.java из exteraGram 12.9.0:
 * каждый байт UTF-8 пишется в системе счисления по основанию 11 алфавитом из невидимых
 * символов, байты разделяются U+2000, вся строка начинается с U+2001 U+2002. Формат обязан
 * совпадать до символа — иначе exteraGram не прочитает наш файл, а мы не прочитаем его.
 */
public final class InvisibleEncryptor {

    private static final String PREFIX = "\u2001\u2002";
    private static final String SEPARATOR = "\u2000";
    private static final String ALPHABET =
            "\u200a\u200b\u200c\u200f\u202f\u206a\u206b\u206c\u206d\u206e\u206f";
    private static final int BASE = 11;

    /**
     * У exteraGram в классе символов нет разделителя U+2000: на Android он проходит по {@code \s},
     * потому что регулярки там ICU-шные. Мы добавляем его явно — тот же смысл, но без зависимости
     * от реализации регулярок.
     */
    private static final String PATTERN =
            "^" + PREFIX + "([" + ALPHABET + SEPARATOR + "\\s]*)";

    private InvisibleEncryptor() {
    }

    public static String encode(String text) {
        try {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            StringBuilder builder = new StringBuilder(PREFIX);
            for (int i = 0; i < bytes.length; i++) {
                if (i > 0) {
                    builder.append(SEPARATOR);
                }
                builder.append(toStr(bytes[i] & 0xff));
            }
            return builder.toString();
        } catch (Exception e) {
            FileLog.e(e);
            return text;
        }
    }

    public static String decode(String text) {
        try {
            int length = text.length();
            int start = text.startsWith(PREFIX) ? PREFIX.length() : 0;
            char separator = SEPARATOR.charAt(0);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(16, (length - start) / 3));
            int value = 0;
            for (int i = start; i < length; i++) {
                char c = text.charAt(i);
                if (c == separator) {
                    out.write(value);
                    value = 0;
                } else {
                    value = value * BASE + ALPHABET.indexOf(c);
                }
            }
            if (start < length) {
                out.write(value);
            }
            int end = length;
            while (end > start && text.charAt(end - 1) == separator) {
                end--;
            }
            byte[] bytes = out.toByteArray();
            if (end < length) {
                int trailing = length - end;
                bytes = Arrays.copyOf(bytes, Math.max(0, bytes.length - trailing));
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            FileLog.e(e);
            return text;
        }
    }

    public static boolean isEncrypted(String text) {
        if (TextUtils.isEmpty(text) || !text.startsWith(PREFIX)) {
            return false;
        }
        char separator = SEPARATOR.charAt(0);
        for (int i = PREFIX.length(), length = text.length(); i < length; i++) {
            char c = text.charAt(i);
            if (c != separator && ALPHABET.indexOf(c) < 0 && !isRegexWhitespace(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isRegexWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private static String toStr(int value) {
        StringBuilder builder = new StringBuilder();
        while (value > 0) {
            builder.insert(0, ALPHABET.charAt(value % BASE));
            value /= BASE;
        }
        return builder.toString();
    }
}
