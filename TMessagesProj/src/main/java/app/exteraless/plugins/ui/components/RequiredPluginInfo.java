package app.exteraless.plugins.ui.components;

import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

public final class RequiredPluginInfo {

    public static final int STATE_MISSING = 0;
    public static final int STATE_DISABLED = 1;
    public static final int STATE_OUTDATED = 2;
    public static final int STATE_SATISFIED = 3;

    public final String id;
    public String name;
    public String requiredVersion;
    public String currentVersion;
    public String downloadUrl;
    public int state;

    public RequiredPluginInfo(String id) {
        this.id = id;
    }

    public boolean isSatisfied() {
        return state == STATE_SATISFIED;
    }

    public CharSequence title() {
        return name != null ? name : id;
    }

    public CharSequence subtitle() {
        switch (state) {
            case STATE_DISABLED:
                return LocaleController.getString(R.string.PluginRequiredDisabled);
            case STATE_OUTDATED:
                return LocaleController.formatString(R.string.PluginRequiredOutdated,
                        currentVersion != null ? currentVersion : "",
                        requiredVersion != null ? requiredVersion : "");
            case STATE_SATISFIED:
                return LocaleController.formatString(R.string.PluginVersionValue,
                        currentVersion != null ? currentVersion : "");
            case STATE_MISSING:
            default:
                return TextUtils.isEmpty(requiredVersion)
                        ? LocaleController.getString(R.string.PluginRequiredMissing)
                        : LocaleController.formatString(R.string.PluginRequiredVersion, requiredVersion);
        }
    }

    public CharSequence actionText() {
        switch (state) {
            case STATE_DISABLED:
                return LocaleController.getString(R.string.Enable);
            case STATE_OUTDATED:
                return LocaleController.getString(R.string.PluginRequiredUpdate);
            case STATE_SATISFIED:
                return LocaleController.getString(R.string.PluginRequiredInstalled);
            case STATE_MISSING:
            default:
                return LocaleController.getString(R.string.PluginRequiredDownload);
        }
    }

    public String contentKey() {
        return state + "|" + name + "|" + currentVersion + "|" + requiredVersion + "|" + downloadUrl;
    }
}
