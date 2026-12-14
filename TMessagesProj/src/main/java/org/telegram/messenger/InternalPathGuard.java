package org.telegram.messenger;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class InternalPathGuard {

    private InternalPathGuard() {
    }

    public static boolean isPrivatePath(String path, Collection<String> appRoots) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        String resolved = normalize(canonical(path));
        for (String root : resolveRoots(appRoots)) {
            String relative = relativeTo(resolved, root);
            if (relative != null) {
                return isPrivateRelative(relative);
            }
        }
        return false;
    }

    static boolean isPrivateRelative(String relative) {
        if (relative.isEmpty()) {
            return true;
        }
        String[] parts = relative.split("/");
        String top = parts[0];
        switch (top) {
            case "shared_prefs":
            case "databases":
            case "no_backup":
            case "app_webview":
                return true;
            case "files":
                return parts.length >= 2 && isPrivateFilesEntry(parts[1], parts.length == 2);
            default:
                return false;
        }
    }

    private static boolean isPrivateFilesEntry(String name, boolean directChild) {
        if (name.startsWith("account")) {
            return true;
        }
        if (!directChild) {
            return false;
        }
        return name.startsWith("tgnet")
                || name.endsWith(".dat")
                || name.endsWith(".db")
                || name.endsWith(".db-wal")
                || name.endsWith(".db-shm")
                || name.endsWith(".db-journal");
    }

    static List<String> resolveRoots(Collection<String> appRoots) {
        Set<String> result = new LinkedHashSet<>();
        if (appRoots != null) {
            for (String root : appRoots) {
                if (root == null || root.isEmpty()) {
                    continue;
                }
                String raw = normalize(root);
                if (raw.length() > 1) {
                    result.add(raw);
                }
                String resolved = normalize(canonical(root));
                if (resolved.length() > 1) {
                    result.add(resolved);
                }
            }
        }
        return new ArrayList<>(result);
    }

    static String relativeTo(String path, String root) {
        if (path.equals(root)) {
            return "";
        }
        if (path.startsWith(root + "/")) {
            return path.substring(root.length() + 1);
        }
        return null;
    }

    static String canonical(String path) {
        try {
            return new File(path).getCanonicalPath();
        } catch (Exception e) {
            return path;
        }
    }

    static String normalize(String path) {
        ArrayList<String> parts = new ArrayList<>();
        for (String part : path.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (!parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                }
                continue;
            }
            parts.add(part);
        }
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            builder.append('/').append(part);
        }
        return builder.length() == 0 ? "/" : builder.toString().toLowerCase(Locale.ROOT);
    }
}
