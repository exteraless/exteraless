package app.exteraless.plugins;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;

import com.chaquo.python.PyProxy;

import org.lsposed.hiddenapibypass.HiddenApiBypass;
import org.telegram.messenger.FileLog;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;

public final class PluginViewProxies {

    private static final String[] LISTENER_FIELDS = {"mOnClickListener", "mOnLongClickListener", "mOnTouchListener"};
    private static final String[] OPTIONAL_LISTENER_FIELDS = {"mOnKeyListener", "mOnFocusChangeListener",
            "mOnGenericMotionListener", "mOnDragListener"};

    private static volatile boolean prepared;
    private static volatile Field listenerInfoField;
    private static volatile Field[] listenerFields;
    private static volatile Field seekBarListenerField;
    private static final ClassLoader APP_LOADER = PluginViewProxies.class.getClassLoader();
    private static final ClassLoader FRAMEWORK_LOADER = View.class.getClassLoader();

    private PluginViewProxies() {
    }

    public static void release(View root) {
        if (root == null || !PluginsController.getInstance().isEngineEnabled() || !prepare()) {
            return;
        }
        ArrayDeque<View> pending = new ArrayDeque<>();
        pending.add(root);
        try {
            while (!pending.isEmpty()) {
                View view = pending.poll();
                Object info = listenerInfoField.get(view);
                if (info != null) {
                    for (Field field : listenerFields) {
                        if (isPluginProxy(field.get(info))) {
                            field.set(info, null);
                        }
                    }
                }
                if (seekBarListenerField != null && view instanceof SeekBar
                        && isPluginProxy(seekBarListenerField.get(view))) {
                    seekBarListenerField.set(view, null);
                }
                ClassLoader loader = view.getClass().getClassLoader();
                if (loader != APP_LOADER && loader != FRAMEWORK_LOADER) {
                    app.exteraless.plugins.utils.ClassProxyFactory.releaseProxyInstance(view);
                }
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child != null) {
                            pending.add(child);
                        }
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static synchronized boolean prepare() {
        if (prepared) {
            return listenerFields != null;
        }
        prepared = true;
        try {
            Class<?> infoClass = Class.forName("android.view.View$ListenerInfo");
            Field info = find(View.class, "mListenerInfo");
            ArrayList<Field> fields = new ArrayList<>();
            for (String name : LISTENER_FIELDS) {
                fields.add(find(infoClass, name));
            }
            for (String name : OPTIONAL_LISTENER_FIELDS) {
                Field field = findOptional(infoClass, name);
                if (field != null) {
                    fields.add(field);
                }
            }
            seekBarListenerField = findOptional(SeekBar.class, "mOnSeekBarChangeListener");
            listenerInfoField = info;
            listenerFields = fields.toArray(new Field[0]);
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static boolean isPluginProxy(Object listener) {
        return listener instanceof PyProxy;
    }

    private static Field findOptional(Class<?> owner, String name) {
        try {
            return find(owner, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field find(Class<?> owner, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (Field field : HiddenApiBypass.getInstanceFields(owner)) {
                if (name.equals(field.getName())) {
                    field.setAccessible(true);
                    return field;
                }
            }
            throw new NoSuchFieldException(name);
        }
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
