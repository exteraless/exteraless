package app.exteraless.plugins.utils;

import com.android.dx.Code;
import com.android.dx.Comparison;
import com.android.dx.DexMaker;
import com.android.dx.FieldId;
import com.android.dx.Label;
import com.android.dx.Local;
import com.android.dx.MethodId;
import com.android.dx.TypeId;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mvel2.MVEL;
import org.mvel2.optimizers.OptimizerFactory;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.Serializable;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import app.exteraless.plugins.PluginPermissions;
import app.exteraless.plugins.PluginRuntime;
import app.exteraless.plugins.PluginSinkGate;
import app.exteraless.plugins.PythonPluginsEngine;
import dalvik.system.InMemoryDexClassLoader;

/**
 * Фабрика классов-прокси (dexmaker). Сигнатуры финальны — их зовёт
 * {@link app.exteraless.plugins.PluginServices} и Python-SDK (extera_utils.classes).
 *
 * Схема JSON-спеки (generateProxyClass):
 * <pre>{
 *   "name": "сегмент имени класса (custom_name или имя Python-класса)",
 *   "superclass": "fqcn (по умолчанию java.lang.Object)",
 *   "interfaces": ["fqcn", ...],
 *   "fields": [{"name", "type", "static": false, "initial": json, "getter": null, "setter": null}],
 *   "constructors": [{"sig": "(...)V", "super_sig": "(...)V"}],   // опц.; по умолчанию — все не-private ctor'ы суперкласса
 *   "methods": [{"key", "name", "sig": "(...)R"|null, "return": "void|fqcn|primitive"|null,
 *                "super": true|false, "mvel": "expr"|null}]
 * }</pre>
 *
 * Диспетчеризация: каждый сгенерированный метод — статический вызов
 * {@link #dispatch(String, String, Object, Object, Object[])} с зашитыми в байткод
 * classKey/methodKey; peer (PyObject) лежит в volatile-поле {@code __extera_peer__}
 * самого инстанса (реестр не нужен; освобождение — {@link #releaseProxyInstance(Object)}
 * или Python-side Base.release()).
 *
 * ClassLoader: цепочка InMemoryDexClassLoader (minSdk=27), каждый следующий класс
 * грузится лоадером с parent = предыдущий лоадер — видны все ранее сгенерированные
 * классы (прокси может наследовать прокси), коллизий имён нет за счёт random-суффикса.
 * Повторный (pluginId + sha256(spec)) → кэш, класс не перегенерируется.
 */
public final class ClassProxyFactory {

    static {
        OptimizerFactory.setDefaultOptimizer(OptimizerFactory.SAFE_REFLECTIVE);
    }

    private static final String TAG = "ClassProxyFactory";
    private static final String GENERATED_PACKAGE = "app.exteraless.plugins.proxy.";
    private static final String PEER_FIELD_NAME = "__extera_peer__";
    private static final String REF_PEER_FIELD_NAME = "__extera_internal_python_peer__";
    private static final String SUPER_PREFIX = "SUPER_";
    private static final String LEGACY_SUPER_PREFIX = "super$";
    private static final String CONSTRUCTOR_NAME = "<constructor>";
    private static final String DISPATCH_ATTR = "__extera_dispatch__";
    private static final String PRECONSTRUCT_ATTR = "__extera_java_preconstruct__";
    private static final String POSTCONSTRUCT_ATTR = "__extera_java_postconstruct__";
    private static final String PEER_ATTR = "__extera_java_peer__";
    private static final String STATIC_ATTR = "__extera_java_static__";
    private static final String CLASSES_MODULE = "extera_utils.classes";
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final int VISIBILITY_MODIFIERS = Modifier.PUBLIC | Modifier.PROTECTED | Modifier.PRIVATE;
    private static final int METHOD_MODIFIERS = VISIBILITY_MODIFIERS | Modifier.STATIC | Modifier.FINAL
            | Modifier.SYNCHRONIZED;
    private static final int OVERRIDE_MODIFIERS = Modifier.FINAL | Modifier.SYNCHRONIZED;
    private static final int FIELD_MODIFIERS = VISIBILITY_MODIFIERS | Modifier.STATIC | Modifier.FINAL
            | Modifier.VOLATILE | Modifier.TRANSIENT;

    public static final Object RETIRED_PEER = new Object();

    /** classKey -> сгенерированный класс и его методы. */
    private static final ConcurrentHashMap<String, ClassRecord> CLASSES = new ConcurrentHashMap<>();
    /** pluginId -> classKey'и (для releaseAllForPlugin). */
    private static final ConcurrentHashMap<String, Set<String>> PLUGIN_CLASSES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Serializable> MVEL_CACHE = new ConcurrentHashMap<>();
    private static final int MVEL_CACHE_LIMIT = 256;
    private static final Object GENERATE_LOCK = new Object();
    private static final Object PEER_LOCK = new Object();
    private static final Random RANDOM = new Random();
    private static final AtomicLong UNIQUE_KEYS = new AtomicLong();

    private static final String NO_OWNER = "";
    private static final ConcurrentHashMap<String, ClassLoader> PLUGIN_LOADERS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<LegacyKey, String> LEGACY_CLASSES = new ConcurrentHashMap<>();

    private static final TypeId<ClassProxyFactory> SELF_ID = TypeId.get(ClassProxyFactory.class);
    private static final TypeId<TypeHelper> HELPER_ID = TypeId.get(TypeHelper.class);
    private static final TypeId<Object> OBJECT_ID = TypeId.OBJECT;
    private static final TypeId<Object[]> OBJECT_ARRAY_ID = TypeId.get(Object[].class);
    @SuppressWarnings("rawtypes")
    private static final MethodId DISPATCH_ID = SELF_ID.getMethod(OBJECT_ID, "dispatch",
            TypeId.STRING, TypeId.STRING, OBJECT_ID, OBJECT_ID, OBJECT_ARRAY_ID);
    @SuppressWarnings("rawtypes")
    private static final MethodId PRECONSTRUCT_ID = SELF_ID.getMethod(OBJECT_ARRAY_ID, "preConstruct",
            TypeId.STRING, TypeId.STRING, OBJECT_ARRAY_ID);
    @SuppressWarnings("rawtypes")
    private static final MethodId POSTCONSTRUCT_ID = SELF_ID.getMethod(TypeId.VOID, "postConstruct",
            TypeId.STRING, TypeId.STRING, OBJECT_ID, OBJECT_ARRAY_ID);

    /** Текст последнего отказа генератора: питон видит только «see logcat». */
    private static volatile String lastError;

    public static String getLastError() {
        return lastError;
    }

    /** Отказ до генератора (нет прав, нет контекста) тоже должен доезжать до плагина. */
    public static void setLastError(String error) {
        lastError = error;
    }

    private ClassProxyFactory() {
    }

    public interface DexMakerHook {
        void apply(DexMaker dexMaker, TypeId<?> proxyType, TypeId<?> superType, List<TypeId<?>> interfaces);
    }

    public static final class ProxyMethodSpec {
        private final String name;
        private final Class<?> returnType;
        private final Class<?>[] parameterTypes;
        private final int modifiers;
        private final boolean overrideExisting;
        private final String implementation;
        private final String mvelCode;
        private final List<String> argumentNames;

        public ProxyMethodSpec(String name, Class<?> returnType, Class<?>[] parameterTypes, int modifiers,
                               boolean overrideExisting, String implementation, String mvelCode,
                               List<String> argumentNames) {
            this.name = name;
            this.returnType = returnType;
            this.parameterTypes = parameterTypes;
            this.modifiers = modifiers;
            this.overrideExisting = overrideExisting;
            this.implementation = implementation;
            this.mvelCode = mvelCode;
            this.argumentNames = argumentNames;
        }

        public ProxyMethodSpec(String name, Class<?> returnType, Class<?>[] parameterTypes, int modifiers,
                               boolean overrideExisting) {
            this(name, returnType, parameterTypes, modifiers, overrideExisting, "python", null, null);
        }

        public String name() {
            return name;
        }

        public Class<?> returnType() {
            return returnType;
        }

        public Class<?>[] parameterTypes() {
            return parameterTypes;
        }

        public int modifiers() {
            return modifiers;
        }

        public boolean overrideExisting() {
            return overrideExisting;
        }

        public String implementation() {
            return implementation;
        }

        public String mvelCode() {
            return mvelCode;
        }

        public List<String> argumentNames() {
            return argumentNames;
        }

        public boolean isMvel() {
            return "mvel".equals(implementation) && mvelCode != null;
        }
    }

    public static final class FieldSpec {
        private final String name;
        private final Class<?> type;
        private final int modifiers;
        private final List<FieldMethodSpec> methods;

        public FieldSpec(String name, Class<?> type, int modifiers, List<FieldMethodSpec> methods) {
            this.name = name;
            this.type = type;
            this.modifiers = modifiers;
            this.methods = methods;
        }

        public FieldSpec(String name, Class<?> type, int modifiers) {
            this(name, type, modifiers, null);
        }

        public String name() {
            return name;
        }

        public Class<?> type() {
            return type;
        }

        public int modifiers() {
            return modifiers;
        }

        public List<FieldMethodSpec> methods() {
            return methods;
        }
    }

    public static final class FieldMethodSpec {
        private final String name;
        private final int modifiers;
        private final boolean getter;

        public FieldMethodSpec(String name, int modifiers, boolean getter) {
            this.name = name;
            this.modifiers = modifiers;
            this.getter = getter;
        }

        public String name() {
            return name;
        }

        public int modifiers() {
            return modifiers;
        }

        public boolean getter() {
            return getter;
        }
    }

    // ---------- публичный фасад (сигнатуры финальны) ----------

    public static String generateProxyClass(String pluginId, String specJson) {
        if (pluginId == null) {
            lastError = "no current plugin: called outside plugin context";
            return null;
        }
        String permission = needsHooks(specJson) ? PluginPermissions.HOOKS : PluginPermissions.UI;
        String owner = authorize(pluginId, permission, "generateProxyClass");
        if (owner == null) {
            return null;
        }
        try {
            return generateInternal(owner, specJson, Collections.emptyList());
        } catch (Throwable t) {
            // Через logcat, а не только FileLog: причина нужна и тогда, когда логи выключены,
            // иначе плагин видит лишь «see logcat», а в logcat пусто.
            android.util.Log.e(TAG, "generateProxyClass failed for plugin " + owner, t);
            FileLog.e(TAG + ": generateProxyClass failed for plugin " + owner, t);
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        }
    }

    public static String generateProxyClass(String pluginId, String specJson, List<DexMakerHook> hooks) {
        List<DexMakerHook> active = compactHooks(hooks);
        String permission = !active.isEmpty() || needsHooks(specJson)
                ? PluginPermissions.HOOKS : PluginPermissions.UI;
        String owner = authorize(pluginId, permission, "generateProxyClass");
        if (owner == null) {
            return null;
        }
        try {
            return generateInternal(owner, specJson, active);
        } catch (Throwable t) {
            android.util.Log.e(TAG, "generateProxyClass failed for plugin " + owner, t);
            FileLog.e(TAG + ": generateProxyClass failed for plugin " + owner, t);
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        }
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride) throws Exception {
        return createLegacy(baseClass, handler, null, null, methodsToOverride, constructorsToOverride,
                null, null, null, true);
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride,
                                            String customName) throws Exception {
        return createLegacy(baseClass, handler, null, null, methodsToOverride, constructorsToOverride,
                null, null, customName, true);
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride,
                                            List<ProxyMethodSpec> methodSpecs,
                                            List<FieldSpec> fieldSpecs) throws Exception {
        return createLegacy(baseClass, handler, null, null, methodsToOverride, constructorsToOverride,
                methodSpecs, fieldSpecs, null, false);
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride,
                                            List<ProxyMethodSpec> methodSpecs,
                                            List<FieldSpec> fieldSpecs,
                                            String customName) throws Exception {
        return createLegacy(baseClass, handler, null, null, methodsToOverride, constructorsToOverride,
                methodSpecs, fieldSpecs, customName, false);
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            DexMakerHook dexMakerHook,
                                            List<Class<?>> interfaces,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride,
                                            List<ProxyMethodSpec> methodSpecs,
                                            List<FieldSpec> fieldSpecs) throws Exception {
        return createLegacy(baseClass, handler, dexMakerHook, interfaces, methodsToOverride,
                constructorsToOverride, methodSpecs, fieldSpecs, null, false);
    }

    public static Class<?> createProxyClass(Class<?> baseClass,
                                            Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                            DexMakerHook dexMakerHook,
                                            List<Class<?>> interfaces,
                                            List<Method> methodsToOverride,
                                            List<Constructor<?>> constructorsToOverride,
                                            List<ProxyMethodSpec> methodSpecs,
                                            List<FieldSpec> fieldSpecs,
                                            String customName) throws Exception {
        return createLegacy(baseClass, handler, dexMakerHook, interfaces, methodsToOverride,
                constructorsToOverride, methodSpecs, fieldSpecs, customName, false);
    }

    public static boolean needsHooks(String specJson) {
        try {
            JSONObject spec = new JSONObject(specJson);
            if (specHasMvel(spec)) {
                return true;
            }
            return needsHooks(resolveAcrossLoaders(optString(spec, "superclass", "java.lang.Object")));
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean specHasMvel(JSONObject spec) {
        JSONArray methods = spec.optJSONArray("methods");
        if (methods == null) {
            return false;
        }
        for (int i = 0; i < methods.length(); i++) {
            JSONObject m = methods.optJSONObject(i);
            if (m != null && optString(m, "mvel", null) != null) {
                return true;
            }
        }
        return false;
    }

    public static boolean classNeedsHooks(String classKey) {
        ClassRecord rec = CLASSES.get(classKey);
        return rec == null || needsHooks(rec.clazz.getSuperclass()) || recordHasMvel(rec);
    }

    private static boolean recordHasMvel(ClassRecord rec) {
        for (MethodRecord mr : rec.methods.values()) {
            if (mr.mvel != null) {
                return true;
            }
        }
        return false;
    }

    private static String ownerOf(ClassRecord rec, String classKey) {
        String owner = rec != null ? rec.owner : pluginIdOfClassKey(classKey);
        return owner == null || owner.isEmpty() || "?".equals(owner) ? null : owner;
    }

    private static String pluginIdOfClassKey(String classKey) {
        if (classKey == null) {
            return null;
        }
        int sep = classKey.indexOf(':');
        return sep > 0 ? classKey.substring(0, sep) : null;
    }

    private static boolean needsHooks(Class<?> superclass) {
        if (superclass == null || superclass == Object.class) {
            return false;
        }
        String name = superclass.getName();
        if (name.startsWith("android.") || name.startsWith("androidx.")) {
            return false;
        }
        if (android.view.View.class.isAssignableFrom(superclass)) {
            return false;
        }
        return !org.telegram.ui.Components.UItem.UItemFactory.class.isAssignableFrom(superclass);
    }

    public static Object newProxyInstance(String pluginId, String classKey, String ctorSig,
                                          Object[] args, PyObject peer) {
        ClassRecord rec = CLASSES.get(classKey);
        if (rec == null) {
            FileLog.e(TAG + ": newProxyInstance: unknown classKey " + classKey);
            return null;
        }
        if (pluginId == null) {
            return null;
        }
        String permission = needsHooks(rec.clazz.getSuperclass()) || recordHasMvel(rec)
                ? PluginPermissions.HOOKS : PluginPermissions.UI;
        String owner = authorize(pluginId, permission, "newProxyInstance");
        if (owner == null) {
            return null;
        }
        String classOwner = ownerOf(rec, classKey);
        if (classOwner != null && !classOwner.equals(owner)
                && !PluginPermissions.has(owner, PluginPermissions.HOOKS)) {
            lastError = "plugin " + owner + " cannot instantiate classes of " + classOwner;
            return null;
        }
        if (args == null) {
            args = EMPTY_ARGS;
        }
        try {
            Constructor<?> ctor = selectConstructor(rec, ctorSig, args);
            if (ctor == null) {
                FileLog.e(TAG + ": newProxyInstance: no matching constructor for "
                        + rec.clazz.getName() + " (sig=" + ctorSig + ", argc=" + args.length + ")");
                return null;
            }
            Object instance = ctor.newInstance(coerceArgs(args, ctor.getParameterTypes()));
            if (peer != null) {
                Field peerField = rec.clazz.getField(PEER_FIELD_NAME);
                synchronized (PEER_LOCK) {
                    Object current = peerField.get(instance);
                    if (current == null || current == peer) {
                        peerField.set(instance, peer);
                    }
                }
            }
            return instance;
        } catch (Throwable t) {
            FileLog.e(TAG + ": newProxyInstance failed for " + classKey, t);
            return null;
        }
    }

    public static Object getProxyClass(String classKey) {
        ClassRecord rec = CLASSES.get(classKey);
        return rec != null ? rec.clazz : null;
    }

    public static Object invokeSuper(String classKey, Object proxy, String methodSig, Object[] args) {
        ClassRecord rec = CLASSES.get(classKey);
        if (rec == null || proxy == null) {
            return null;
        }
        String caller = PluginSinkGate.callingPlugin();
        String classOwner = ownerOf(rec, classKey);
        if (caller != null && !caller.equals(classOwner)
                && !PluginPermissions.has(caller, PluginPermissions.HOOKS)) {
            FileLog.w(TAG + ": refused invokeSuper on " + classKey + " from plugin " + caller);
            return null;
        }
        if (args == null) {
            args = EMPTY_ARGS;
        }
        List<MethodRecord> candidates = rec.byPyKey.get(methodSig);
        if (candidates == null) {
            MethodRecord direct = rec.methods.get(methodSig);
            if (direct != null) {
                candidates = Collections.singletonList(direct);
            }
        }
        if (candidates == null || candidates.isEmpty()) {
            FileLog.e(TAG + ": invokeSuper: unknown method " + methodSig + " for " + classKey);
            return null;
        }
        MethodRecord mr = null;
        for (MethodRecord candidate : candidates) {
            if (candidate.paramTypes.length == args.length) {
                mr = candidate;
                break;
            }
        }
        if (mr == null) {
            mr = candidates.get(0);
        }
        if (mr.trampoline == null) {
            FileLog.e(TAG + ": invokeSuper: no super implementation for " + methodSig);
            return defaultValue(mr.returnType);
        }
        try {
            return mr.trampoline.invoke(proxy, coerceArgs(args, mr.paramTypes));
        } catch (Throwable t) {
            FileLog.e(TAG + ": invokeSuper failed for " + methodSig, t);
            return defaultValue(mr.returnType);
        }
    }

    /** Отвязать Python-peer от инстанса (разрывает cross-heap цикл proxy<->peer). */
    public static void releaseProxyInstance(Object proxy) {
        if (proxy == null) {
            return;
        }
        try {
            Field field = proxy.getClass().getField(PEER_FIELD_NAME);
            field.set(proxy, RETIRED_PEER);
        } catch (Throwable ignore) {
        }
    }

    public static boolean attachPeer(Object proxy, PyObject peer) {
        if (proxy == null || peer == null) {
            return false;
        }
        try {
            Field field = proxy.getClass().getField(PEER_FIELD_NAME);
            synchronized (PEER_LOCK) {
                if (field.get(proxy) != null) {
                    return false;
                }
                field.set(proxy, peer);
                return true;
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Выгрузка классов плагина из реестров. Сами dex-классы остаются загруженными
     * (ART не выгружает классы); диспетчеризация по удалённым ключам становится no-op.
     * Интегратору: звать из PluginsController при unload плагина.
     */
    public static void releaseAllForPlugin(String pluginId) {
        if (PluginSinkGate.refuseForeign(pluginId, "releaseAllForPlugin")) {
            return;
        }
        if (pluginId != null) {
            PLUGIN_LOADERS.remove(pluginId);
            LEGACY_CLASSES.keySet().removeIf(key -> pluginId.equals(key.owner));
        }
        Set<String> keys = PLUGIN_CLASSES.remove(pluginId);
        if (keys == null) {
            return;
        }
        for (String key : keys) {
            ClassRecord rec = CLASSES.remove(key);
            if (rec != null) {
                rec.handler = null;
            }
        }
    }

    // ---------- точки входа из сгенерированного байткода (public!) ----------

    public static Object dispatch(String classKey, String methodKey, Object peer, Object proxy, Object[] args) {
        ClassRecord rec = CLASSES.get(classKey);
        if (rec == null) {
            return null;
        }
        MethodRecord mr = rec.methods.get(methodKey);
        if (mr == null) {
            return null;
        }
        if (args == null) {
            args = EMPTY_ARGS;
        }
        boolean frozen = org.telegram.ui.Wallet.WalletPluginFreeze.isFrozen();
        if (mr.mvel != null) {
            return frozen ? superOrDefault(mr, proxy, args) : executeMvel(rec, mr, peer, proxy, args);
        }
        String owner = ownerOf(rec, classKey);
        String previous = owner != null ? PluginRuntime.enter(owner) : null;
        try {
            return dispatchEntered(rec, mr, classKey, methodKey, peer, proxy, args, frozen);
        } finally {
            if (owner != null) {
                PluginRuntime.exit(previous);
            }
        }
    }

    private static Object dispatchEntered(ClassRecord rec, MethodRecord mr, String classKey, String methodKey,
                                          Object peer, Object proxy, Object[] args, boolean frozen) {
        Utilities.Callback3Return<Object, String, Object[], Object> handler = rec.handler;
        if (handler != null) {
            return frozen ? superOrDefault(mr, proxy, args) : invokeHandler(handler, mr, proxy, args);
        }
        if (mr.isStatic) {
            return frozen ? defaultValue(mr.returnType) : invokeStaticPython(classKey, mr, args);
        }
        if (peer == null && proxy != null && !frozen) {
            peer = ensurePeer(rec, classKey, proxy);
        }
        if (peer instanceof PyObject && !frozen) {
            try {
                Object[] callArgs = new Object[2 + args.length];
                callArgs[0] = mr.pyKey;
                callArgs[1] = proxy;
                System.arraycopy(args, 0, callArgs, 2, args.length);
                return convertResult(((PyObject) peer).callAttr(DISPATCH_ATTR, callArgs), mr.returnType);
            } catch (Throwable t) {
                FileLog.e(TAG + ": python dispatch failed for " + methodKey, t);
            }
        }
        return superOrDefault(mr, proxy, args);
    }

    /**
     * Pre-construct hook: вызывается из сгенерированного конструктора ДО super.&lt;init&gt;.
     * Идёт в Python-модуль extera_utils.classes (classKey зарегистрирован там Python-стороной
     * до первой инстанциации). Возврат: новые аргументы или null (= оставить как есть).
     */
    public static Object[] preConstruct(String classKey, String ctorSig, Object[] args) {
        if (args == null) {
            args = EMPTY_ARGS;
        }
        ClassRecord entered = CLASSES.get(classKey);
        String owner = ownerOf(entered, classKey);
        String previous = owner != null ? PluginRuntime.enter(owner) : null;
        try {
            if (org.telegram.ui.Wallet.WalletPluginFreeze.isFrozen()) {
                return null;
            }
            ClassRecord rec = entered;
            Utilities.Callback3Return<Object, String, Object[], Object> handler = rec != null ? rec.handler : null;
            if (handler != null) {
                return checkReplacement(toObjectArray(handler.run(null, constructorName(rec, ctorSig), args)),
                        args, classKey);
            }
            if (!Python.isStarted()) {
                return null;
            }
            PyObject module = Python.getInstance().getModule(CLASSES_MODULE);
            if (module == null) {
                return null;
            }
            Object[] callArgs = new Object[2 + args.length];
            callArgs[0] = classKey;
            callArgs[1] = ctorSig;
            System.arraycopy(args, 0, callArgs, 2, args.length);
            PyObject result = module.callAttr(PRECONSTRUCT_ATTR, callArgs);
            return checkReplacement(toObjectArray(result), args, classKey);
        } catch (Throwable t) {
            FileLog.e(TAG + ": preConstruct failed for " + classKey, t);
            return null;
        } finally {
            if (owner != null) {
                PluginRuntime.exit(previous);
            }
        }
    }

    public static void postConstruct(String classKey, String ctorSig, Object proxy, Object[] args) {
        ClassRecord rec = CLASSES.get(classKey);
        if (rec == null || proxy == null) {
            return;
        }
        if (args == null) {
            args = EMPTY_ARGS;
        }
        for (FieldInitial initial : rec.instanceInitials) {
            try {
                initial.field.set(proxy, coerce(initial.value, initial.field.getType()));
            } catch (Throwable t) {
                FileLog.e(TAG + ": field initial failed for " + initial.field.getName(), t);
            }
        }
        if (org.telegram.ui.Wallet.WalletPluginFreeze.isFrozen()) {
            return;
        }
        String owner = ownerOf(rec, classKey);
        String previous = owner != null ? PluginRuntime.enter(owner) : null;
        try {
            postConstructEntered(rec, classKey, ctorSig, proxy, args);
        } finally {
            if (owner != null) {
                PluginRuntime.exit(previous);
            }
        }
    }

    private static void postConstructEntered(ClassRecord rec, String classKey, String ctorSig,
                                             Object proxy, Object[] args) {
        Utilities.Callback3Return<Object, String, Object[], Object> handler = rec.handler;
        if (handler != null) {
            try {
                handler.run(proxy, constructorName(rec, ctorSig), args);
            } catch (Throwable t) {
                FileLog.e(TAG + ": post-init handler failed for " + classKey, t);
            }
            return;
        }
        if (proxy.getClass() != rec.clazz) {
            return;
        }
        Object peer = ensurePeer(rec, classKey, proxy);
        if (!(peer instanceof PyObject)) {
            return;
        }
        try {
            PyObject module = Python.getInstance().getModule(CLASSES_MODULE);
            if (module == null) {
                return;
            }
            Object[] callArgs = new Object[4 + args.length];
            callArgs[0] = classKey;
            callArgs[1] = ctorSig;
            callArgs[2] = peer;
            callArgs[3] = proxy;
            System.arraycopy(args, 0, callArgs, 4, args.length);
            module.callAttr(POSTCONSTRUCT_ATTR, callArgs);
        } catch (Throwable t) {
            FileLog.e(TAG + ": postConstruct failed for " + classKey, t);
        }
    }

    /** Боксинг/анбоксинг для сгенерированного байткода (public — зовётся из dex). */
    public static final class TypeHelper {
        public static Object box(byte v) { return v; }
        public static Object box(char v) { return v; }
        public static Object box(double v) { return v; }
        public static Object box(float v) { return v; }
        public static Object box(int v) { return v; }
        public static Object box(long v) { return v; }
        public static Object box(Object v) { return v; }
        public static Object box(short v) { return v; }
        public static Object box(boolean v) { return v; }

        public static boolean unboxBool(Object v) { return v instanceof Boolean && (Boolean) v; }
        public static byte unboxByte(Object v) { return v instanceof Number ? ((Number) v).byteValue() : 0; }
        public static char unboxChar(Object v) {
            if (v instanceof Character) return (Character) v;
            if (v instanceof Number) return (char) ((Number) v).intValue();
            return 0;
        }
        public static double unboxDouble(Object v) { return v instanceof Number ? ((Number) v).doubleValue() : 0.0d; }
        public static float unboxFloat(Object v) { return v instanceof Number ? ((Number) v).floatValue() : 0.0f; }
        public static int unboxInt(Object v) { return v instanceof Number ? ((Number) v).intValue() : 0; }
        public static long unboxLong(Object v) { return v instanceof Number ? ((Number) v).longValue() : 0L; }
        public static short unboxShort(Object v) { return v instanceof Number ? ((Number) v).shortValue() : 0; }
    }

    // ---------- записи реестра ----------

    private static final class MethodRecord {
        String pyKey;          // spec "key" — его знает Python-сторона
        String handlerName;
        Class<?>[] paramTypes;
        Class<?> returnType;
        String mvel;           // null → диспетчеризация в Python
        String[] argNames;
        boolean isStatic;
        volatile Method trampoline;
    }

    private static final class FieldInitial {
        final Field field;
        final Object value;

        FieldInitial(Field field, Object value) {
            this.field = field;
            this.value = value;
        }
    }

    private static final class ClassRecord {
        final Class<?> clazz;
        final Map<String, MethodRecord> methods = new ConcurrentHashMap<>();       // expandedKey -> record
        final Map<String, List<MethodRecord>> byPyKey = new ConcurrentHashMap<>(); // pyKey -> перегрузки
        final List<FieldInitial> instanceInitials = new ArrayList<>();
        final Map<String, String> constructorNames = new ConcurrentHashMap<>();
        String owner;
        volatile Utilities.Callback3Return<Object, String, Object[], Object> handler;
        Field peerField;
        Field refPeerField;

        ClassRecord(Class<?> clazz) {
            this.clazz = clazz;
        }
    }

    private static final class AccessorLite {
        final String name;
        final int modifiers;
        final boolean getter;

        AccessorLite(String name, int modifiers, boolean getter) {
            this.name = name;
            this.modifiers = modifiers;
            this.getter = getter;
        }
    }

    private static final class FieldSpecLite {
        String name;
        Class<?> type;
        boolean isStatic;
        int modifiers;
        boolean hasInitial;
        Object initial;
        final List<AccessorLite> accessors = new ArrayList<>();
    }

    private static final class MethodSpecLite {
        String key;
        String name;
        String sig;
        String returnName;
        boolean wantSuper;
        String mvel;
        int modifiers = -1;
        List<String> argNames;
        Class<?>[] params;
        Class<?> returnType;
        boolean forceNew;
        boolean strict;
    }

    private static final class PendingMethod {
        String name;
        Class<?>[] params;
        Class<?> returnType;
        String pyKey;
        String handlerName;
        String mvel;
        List<String> argNames;
        int modifiers;
        Method superMethod;  // null → новый метод (jmethod)
        boolean trampoline;
    }

    private static final class GenerationRequest {
        String pluginId;
        String classKey;
        String name;
        Class<?> superclass;
        List<Class<?>> interfaces = Collections.emptyList();
        List<FieldSpecLite> fields = Collections.emptyList();
        List<MethodSpecLite> methods = Collections.emptyList();
        List<Class<?>[]> constructors = Collections.emptyList();
        List<Method> legacyMethods;
        boolean overrideAll;
        Utilities.Callback3Return<Object, String, Object[], Object> handler;
        List<DexMakerHook> hooks = Collections.emptyList();
    }

    // ---------- генерация ----------

    private static String generateInternal(String pluginId, String specJson, List<DexMakerHook> hooks)
            throws Exception {
        String classKey = (pluginId != null ? pluginId : "?") + ":" + sha256Hex(specJson);
        if (!hooks.isEmpty()) {
            classKey = classKey + "-h" + UNIQUE_KEYS.incrementAndGet();
        } else if (CLASSES.containsKey(classKey)) {
            return classKey;
        }

        JSONObject spec = new JSONObject(specJson);
        ClassLoader resolveLoader = currentLoader(pluginId);

        String superName = optString(spec, "superclass", "java.lang.Object");
        Class<?> superclass = resolveTypeName(superName, resolveLoader);
        checkSuperclass(superclass, superName);

        List<Class<?>> interfaces = new ArrayList<>();
        JSONArray ifaces = spec.optJSONArray("interfaces");
        if (ifaces != null) {
            for (int i = 0; i < ifaces.length(); i++) {
                String name = app.exteraless.plugins.JsonUtils.optStringOrNull(ifaces, i);
                if (name == null || name.isEmpty()) {
                    continue;
                }
                Class<?> iface = resolveTypeName(name, resolveLoader);
                if (!iface.isInterface()) {
                    throw new IllegalArgumentException("expected interface, got " + name);
                }
                interfaces.add(iface);
            }
        }

        GenerationRequest req = new GenerationRequest();
        req.pluginId = pluginId;
        req.classKey = classKey;
        req.name = optString(spec, "name", null);
        req.superclass = superclass;
        req.interfaces = interfaces;
        req.fields = parseFields(spec, resolveLoader);
        req.methods = parseMethodSpecs(spec);
        req.constructors = constructorParams(spec, superclass, resolveLoader);
        req.hooks = hooks;
        register(req, resolveLoader);
        return classKey;
    }

    private static Class<?> createLegacy(Class<?> baseClass,
                                         Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                         DexMakerHook dexMakerHook, List<Class<?>> interfaces,
                                         List<Method> methodsToOverride,
                                         List<Constructor<?>> constructorsToOverride,
                                         List<ProxyMethodSpec> methodSpecs, List<FieldSpec> fieldSpecs,
                                         String customName, boolean overrideAllByDefault) throws Exception {
        if (baseClass == null) {
            throw new IllegalArgumentException("baseClass is null");
        }
        if (handler == null) {
            throw new IllegalArgumentException("handler is null");
        }
        String permission = dexMakerHook != null || needsHooks(baseClass)
                ? PluginPermissions.HOOKS : PluginPermissions.UI;
        String owner = authorize(null, permission, "createProxyClass");
        if (owner == null) {
            throw new SecurityException(lastError);
        }
        try {
            checkSuperclass(baseClass, baseClass.getName());
            List<Class<?>> ifaces = new ArrayList<>();
            if (interfaces != null) {
                for (Class<?> iface : interfaces) {
                    if (iface == null) {
                        continue;
                    }
                    if (!iface.isInterface()) {
                        throw new IllegalArgumentException("expected interface, got " + iface.getName());
                    }
                    ifaces.add(iface);
                }
            }
            boolean overrideAll = overrideAllByDefault && methodsToOverride == null
                    && (methodSpecs == null || methodSpecs.isEmpty());
            LegacyKey legacyKey = dexMakerHook == null
                    && (methodSpecs == null || methodSpecs.isEmpty())
                    && (fieldSpecs == null || fieldSpecs.isEmpty())
                    ? new LegacyKey(owner, baseClass, ifaces, methodsToOverride, constructorsToOverride,
                    customName, overrideAll, handler) : null;
            if (legacyKey != null) {
                String cachedKey = LEGACY_CLASSES.get(legacyKey);
                ClassRecord cached = cachedKey != null ? CLASSES.get(cachedKey) : null;
                if (cached != null && cached.handler != null) {
                    return cached.clazz;
                }
            }
            GenerationRequest req = new GenerationRequest();
            req.pluginId = owner;
            req.classKey = owner + ":legacy-" + UNIQUE_KEYS.incrementAndGet();
            req.name = customName;
            req.superclass = baseClass;
            req.interfaces = ifaces;
            req.fields = legacyFieldSpecs(fieldSpecs);
            req.methods = legacyMethodSpecs(methodSpecs);
            req.constructors = legacyConstructors(baseClass, constructorsToOverride);
            req.legacyMethods = methodsToOverride;
            req.overrideAll = overrideAll;
            req.handler = handler;
            req.hooks = dexMakerHook != null
                    ? Collections.singletonList(dexMakerHook) : Collections.emptyList();
            ClassRecord rec = register(req, currentLoader(owner));
            if (legacyKey != null) {
                LEGACY_CLASSES.put(legacyKey, req.classKey);
            }
            return rec.clazz;
        } catch (Exception e) {
            android.util.Log.e(TAG, "createProxyClass failed for plugin " + owner, e);
            FileLog.e(TAG + ": createProxyClass failed for plugin " + owner, e);
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            throw e;
        }
    }

    private static ClassRecord register(GenerationRequest req, ClassLoader resolveLoader) throws Exception {
        synchronized (GENERATE_LOCK) {
            ClassRecord existing = CLASSES.get(req.classKey);
            if (existing != null) {
                return existing;
            }
            ClassRecord rec = doGenerate(req, resolveLoader);
            CLASSES.put(req.classKey, rec);
            if (req.pluginId != null) {
                PLUGIN_CLASSES.computeIfAbsent(req.pluginId, k -> ConcurrentHashMap.newKeySet()).add(req.classKey);
            }
            return rec;
        }
    }

    private static ClassRecord doGenerate(GenerationRequest req, ClassLoader resolveLoader) throws Exception {
        Class<?> superclass = req.superclass;
        List<Class<?>> interfaces = req.interfaces;
        String classKey = req.classKey;
        // --- разрешение методов спеки в конкретные сигнатуры ---
        Map<String, Method> overridable = getAllOverridableMethods(superclass, interfaces);
        LinkedHashMap<String, PendingMethod> pending = new LinkedHashMap<>();
        for (MethodSpecLite ms : req.methods) {
            if (ms.name == null || ms.name.isEmpty()) {
                continue;
            }
            if (ms.name.startsWith(SUPER_PREFIX) || ms.name.startsWith(LEGACY_SUPER_PREFIX)) {
                throw new IllegalArgumentException("method name reserved: " + ms.name);
            }
            Class<?>[] params = ms.params;
            if (params == null && ms.sig != null && !ms.sig.isEmpty()) {
                params = parseParameterTypes(ms.sig, resolveLoader);
            }
            if (params == null && ms.forceNew) {
                params = new Class<?>[0];
            }
            if (params != null) {
                Method superMethod = ms.forceNew ? null : overridable.get(resolutionKey(ms.name, params));
                if (superMethod != null) {
                    addOverride(pending, ms, superMethod);
                } else {
                    if (ms.strict && ms.wantSuper) {
                        throw new NoSuchMethodException("unable to resolve overridable method " + ms.name);
                    }
                    Class<?> ret = ms.returnType;
                    if (ret == null) {
                        ret = ms.returnName != null
                                ? resolveTypeName(ms.returnName, resolveLoader)
                                : ms.sig != null && !ms.sig.isEmpty()
                                ? parseReturnType(ms.sig, resolveLoader) : void.class;
                    }
                    if (ms.wantSuper && !ms.forceNew) {
                        FileLog.e(TAG + ": '" + ms.name + "' marked as override but no super method "
                                + ms.sig + " found; generating as a new method");
                    }
                    addNew(pending, ms, params, ret);
                }
            } else {
                boolean found = false;
                for (Method m : overridable.values()) {
                    if (m.getName().equals(ms.name)) {
                        addOverride(pending, ms, m);
                        found = true;
                    }
                }
                if (!found) {
                    throw new NoSuchMethodException("no overridable method '" + ms.name
                            + "' in " + superclass.getName() + " or its interfaces");
                }
            }
        }
        if (req.legacyMethods != null) {
            for (Method m : req.legacyMethods) {
                if (m == null) {
                    continue;
                }
                Method target = overridable.get(resolutionKey(m.getName(), m.getParameterTypes()));
                addOverride(pending, legacySpec(target != null ? target : m), target != null ? target : m);
            }
        }
        if (req.overrideAll) {
            for (Method m : overridable.values()) {
                if (m.getDeclaringClass() == Object.class) {
                    continue;
                }
                addOverride(pending, legacySpec(m), m);
            }
        }
        // Непокрытые abstract-методы — иначе класс не загрузится. Тело — обычная
        // диспетчеризация; Python-обработчика нет → default-значение.
        for (Method m : overridable.values()) {
            if (Modifier.isAbstract(m.getModifiers()) && !pending.containsKey(expandedKey(m))) {
                PendingMethod pm = new PendingMethod();
                pm.name = m.getName();
                pm.params = m.getParameterTypes();
                pm.returnType = m.getReturnType();
                pm.pyKey = req.handler != null ? refSignature(m.getName(), m.getParameterTypes()) : expandedKey(m);
                pm.handlerName = refSignature(m.getName(), m.getParameterTypes());
                pm.modifiers = Modifier.PUBLIC;
                pm.superMethod = m;
                pm.trampoline = false;
                pending.put(expandedKey(m), pm);
            }
        }

        // --- имя класса ---
        String simple = superclass.getSimpleName();
        if (simple.isEmpty()) {
            simple = "Anonymous";
        }
        String segment = sanitize(req.name);
        String className = GENERATED_PACKAGE + "Proxy_" + simple
                + (segment != null ? "_" + segment : "")
                + "_" + Math.abs(superclass.getName().hashCode())
                + "_" + Math.abs(RANDOM.nextInt());

        // --- dex ---
        DexMaker dexMaker = new DexMaker();
        TypeId<?> proxyType = TypeId.get("L" + className.replace('.', '/') + ";");
        TypeId<?> superType = TypeId.get(superclass);
        TypeId<?>[] ifaceIds = new TypeId[interfaces.size()];
        for (int i = 0; i < interfaces.size(); i++) {
            ifaceIds[i] = TypeId.get(interfaces.get(i));
        }
        dexMaker.declare(proxyType, "ClassProxyFactory.java", Modifier.PUBLIC, superType, ifaceIds);

        @SuppressWarnings("rawtypes")
        FieldId peerField = proxyType.getField(OBJECT_ID, PEER_FIELD_NAME);
        if (!hasPublicField(superclass, PEER_FIELD_NAME)) {
            dexMaker.declare(peerField, Modifier.PUBLIC | Modifier.VOLATILE, null);
        }

        for (FieldSpecLite f : req.fields) {
            if (PEER_FIELD_NAME.equals(f.name)) {
                throw new IllegalArgumentException("field name reserved: " + f.name);
            }
            TypeId<?> fieldType = TypeId.get(f.type);
            @SuppressWarnings("rawtypes")
            FieldId fid = proxyType.getField(fieldType, f.name);
            dexMaker.declare(fid, f.modifiers, null);
            for (AccessorLite accessor : f.accessors) {
                generateFieldAccessor(dexMaker, proxyType, f.name, f.type, f.isStatic, accessor.name,
                        accessor.getter, accessor.modifiers);
            }
        }

        Map<String, String> constructorNames = new HashMap<>();
        for (Class<?>[] params : req.constructors) {
            String ctorKey = "init|" + paramsDescriptor(params) + "V";
            constructorNames.put(ctorKey, refSignature(CONSTRUCTOR_NAME, params));
            generateConstructor(dexMaker, proxyType, superType, params, classKey, ctorKey);
        }

        for (Map.Entry<String, PendingMethod> entry : pending.entrySet()) {
            PendingMethod pm = entry.getValue();
            generateDispatchMethod(dexMaker, proxyType, pm.name, pm.returnType, pm.params, pm.modifiers,
                    peerField, classKey, entry.getKey());
            if (pm.trampoline) {
                generateSuperTrampoline(dexMaker, proxyType, pm.superMethod);
            }
        }

        if (!req.hooks.isEmpty()) {
            List<TypeId<?>> interfaceIds = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(ifaceIds)));
            for (DexMakerHook hook : req.hooks) {
                hook.apply(dexMaker, proxyType, superType, interfaceIds);
            }
        }

        byte[] dex = dexMaker.generate();

        // --- загрузка: цепочка InMemoryDexClassLoader ---
        Class<?> cls;
        synchronized (GENERATE_LOCK) {
            String loaderOwner = req.pluginId != null ? req.pluginId : NO_OWNER;
            ClassLoader parent = PLUGIN_LOADERS.get(loaderOwner);
            if (parent == null) {
                parent = appClassLoader();
            }
            InMemoryDexClassLoader loader = new InMemoryDexClassLoader(ByteBuffer.wrap(dex), parent);
            cls = loader.loadClass(className);
            PLUGIN_LOADERS.put(loaderOwner, loader);
        }

        ClassRecord rec = new ClassRecord(cls);
        rec.owner = req.pluginId;
        rec.handler = req.handler;
        rec.constructorNames.putAll(constructorNames);
        rec.peerField = publicField(cls, PEER_FIELD_NAME);
        rec.refPeerField = publicField(cls, REF_PEER_FIELD_NAME);
        for (Map.Entry<String, PendingMethod> entry : pending.entrySet()) {
            PendingMethod pm = entry.getValue();
            MethodRecord mr = new MethodRecord();
            mr.pyKey = pm.pyKey != null ? pm.pyKey : entry.getKey();
            mr.handlerName = pm.handlerName;
            mr.paramTypes = pm.params;
            mr.returnType = pm.returnType;
            mr.mvel = pm.mvel;
            mr.argNames = pm.argNames != null ? pm.argNames.toArray(new String[0]) : null;
            mr.isStatic = Modifier.isStatic(pm.modifiers);
            if (pm.trampoline) {
                try {
                    mr.trampoline = cls.getMethod(SUPER_PREFIX + pm.name, pm.params);
                } catch (NoSuchMethodException e) {
                    FileLog.e(TAG + ": trampoline missing for " + pm.name, e);
                }
            }
            rec.methods.put(entry.getKey(), mr);
            List<MethodRecord> list = rec.byPyKey.get(mr.pyKey);
            if (list == null) {
                list = new ArrayList<>();
                rec.byPyKey.put(mr.pyKey, list);
            }
            list.add(mr);
        }

        for (FieldSpecLite f : req.fields) {
            if (!f.hasInitial) {
                continue;
            }
            Field field = declaredField(cls, f.name);
            if (f.isStatic) {
                try {
                    field.set(null, coerce(f.initial, f.type));
                } catch (Throwable t) {
                    FileLog.e(TAG + ": static initial failed for " + f.name, t);
                }
            } else {
                rec.instanceInitials.add(new FieldInitial(field, f.initial));
            }
        }
        return rec;
    }

    private static void addOverride(LinkedHashMap<String, PendingMethod> pending,
                                    MethodSpecLite ms, Method superMethod) {
        PendingMethod pm = new PendingMethod();
        pm.name = superMethod.getName();
        pm.params = superMethod.getParameterTypes();
        pm.returnType = superMethod.getReturnType();
        pm.handlerName = refSignature(pm.name, pm.params);
        pm.pyKey = ms.key != null ? ms.key : pm.handlerName;
        pm.mvel = ms.mvel;
        pm.argNames = ms.argNames;
        pm.modifiers = Modifier.PUBLIC | (ms.modifiers > 0 ? ms.modifiers & OVERRIDE_MODIFIERS : 0);
        pm.superMethod = superMethod;
        pm.trampoline = !Modifier.isAbstract(superMethod.getModifiers())
                && !superMethod.getDeclaringClass().isInterface();
        String key = expandedKey(superMethod);
        if (pending.containsKey(key)) {
            FileLog.e(TAG + ": duplicate method spec for " + key + ", keeping the first");
            return;
        }
        pending.put(key, pm);
    }

    private static void addNew(LinkedHashMap<String, PendingMethod> pending,
                               MethodSpecLite ms, Class<?>[] params, Class<?> ret) {
        PendingMethod pm = new PendingMethod();
        pm.name = ms.name;
        pm.params = params;
        pm.returnType = ret;
        pm.handlerName = refSignature(ms.name, params);
        pm.pyKey = ms.key != null ? ms.key : pm.handlerName;
        pm.mvel = ms.mvel;
        pm.argNames = ms.argNames;
        pm.modifiers = newMethodModifiers(ms.modifiers);
        pm.superMethod = null;
        pm.trampoline = false;
        String key = expandedKey(ms.name, params, ret);
        if (pending.containsKey(key)) {
            FileLog.e(TAG + ": duplicate method spec for " + key + ", keeping the first");
            return;
        }
        pending.put(key, pm);
    }

    private static int newMethodModifiers(int requested) {
        if (requested <= 0) {
            return Modifier.PUBLIC;
        }
        int mods = requested & METHOD_MODIFIERS;
        if ((mods & VISIBILITY_MODIFIERS) == 0) {
            mods |= Modifier.PUBLIC;
        }
        return mods;
    }

    private static int fieldModifiers(int requested, boolean isStatic) {
        int mods = requested > 0 ? requested & FIELD_MODIFIERS : Modifier.PUBLIC;
        if ((mods & VISIBILITY_MODIFIERS) == 0) {
            mods |= Modifier.PUBLIC;
        }
        if (isStatic) {
            mods |= Modifier.STATIC;
        }
        return mods;
    }

    private static MethodSpecLite legacySpec(Method method) {
        MethodSpecLite lite = new MethodSpecLite();
        lite.name = method.getName();
        lite.key = refSignature(method.getName(), method.getParameterTypes());
        lite.wantSuper = true;
        return lite;
    }

    private static List<MethodSpecLite> legacyMethodSpecs(List<ProxyMethodSpec> specs) {
        List<MethodSpecLite> out = new ArrayList<>();
        if (specs == null) {
            return out;
        }
        for (ProxyMethodSpec spec : specs) {
            if (spec == null || spec.name() == null) {
                continue;
            }
            MethodSpecLite lite = new MethodSpecLite();
            lite.name = spec.name();
            lite.params = spec.parameterTypes();
            lite.returnType = spec.returnType();
            lite.modifiers = spec.modifiers() != 0 ? spec.modifiers() : -1;
            lite.wantSuper = spec.overrideExisting();
            lite.forceNew = !spec.overrideExisting();
            lite.strict = true;
            lite.mvel = spec.isMvel() ? spec.mvelCode() : null;
            lite.argNames = spec.argumentNames();
            out.add(lite);
        }
        return out;
    }

    private static List<FieldSpecLite> legacyFieldSpecs(List<FieldSpec> specs) {
        List<FieldSpecLite> out = new ArrayList<>();
        if (specs == null) {
            return out;
        }
        for (FieldSpec spec : specs) {
            if (spec == null || spec.name() == null || spec.type() == null) {
                continue;
            }
            if (PEER_FIELD_NAME.equals(spec.name())) {
                continue;
            }
            FieldSpecLite lite = new FieldSpecLite();
            lite.name = spec.name();
            lite.type = spec.type();
            if (lite.type == void.class) {
                throw new IllegalArgumentException("field " + lite.name + " cannot be void");
            }
            lite.isStatic = Modifier.isStatic(spec.modifiers());
            lite.modifiers = fieldModifiers(spec.modifiers(), lite.isStatic);
            if (spec.methods() != null) {
                for (FieldMethodSpec method : spec.methods()) {
                    if (method == null || method.name() == null) {
                        continue;
                    }
                    lite.accessors.add(new AccessorLite(method.name(),
                            newMethodModifiers(method.modifiers()), method.getter()));
                }
            }
            out.add(lite);
        }
        return out;
    }

    private static List<Class<?>[]> legacyConstructors(Class<?> baseClass, List<Constructor<?>> constructors) {
        List<Class<?>[]> out = new ArrayList<>();
        if (constructors != null) {
            for (Constructor<?> ctor : constructors) {
                if (ctor != null && !Modifier.isPrivate(ctor.getModifiers())) {
                    out.add(ctor.getParameterTypes());
                }
            }
            return out;
        }
        for (Constructor<?> ctor : baseClass.getDeclaredConstructors()) {
            if (!Modifier.isPrivate(ctor.getModifiers())) {
                out.add(ctor.getParameterTypes());
            }
        }
        return out;
    }

    private static List<DexMakerHook> compactHooks(List<DexMakerHook> hooks) {
        if (hooks == null || hooks.isEmpty()) {
            return Collections.emptyList();
        }
        List<DexMakerHook> out = new ArrayList<>();
        for (DexMakerHook hook : hooks) {
            if (hook != null) {
                out.add(hook);
            }
        }
        return out;
    }

    private static void checkSuperclass(Class<?> superclass, String superName) {
        if (superclass.isPrimitive() || superclass.isArray() || superclass.isInterface()) {
            throw new IllegalArgumentException("superclass must be a class, got " + superName);
        }
        if (Modifier.isFinal(superclass.getModifiers())) {
            throw new IllegalArgumentException("cannot subclass final class " + superName);
        }
    }

    private static String authorize(String pluginId, String permission, String what) {
        String caller = callerPlugin();
        String owner = pluginId != null ? pluginId : caller;
        if (owner == null) {
            lastError = "no current plugin: called outside plugin context";
            return null;
        }
        if (caller != null && !caller.equals(owner)
                && !PluginPermissions.has(caller, PluginPermissions.HOOKS)) {
            lastError = "plugin " + caller + " cannot generate classes for " + owner;
            FileLog.w(TAG + ": refused " + what + " on " + owner + " from plugin " + caller);
            return null;
        }
        if (!PluginPermissions.check(owner, permission, what)) {
            lastError = "permission '" + permission + "' not granted to " + owner;
            return null;
        }
        return owner;
    }

    private static String callerPlugin() {
        String pluginId = null;
        try {
            pluginId = PluginSinkGate.callingPlugin();
        } catch (Throwable ignore) {
        }
        if (pluginId == null) {
            try {
                pluginId = PythonPluginsEngine.getInstance().pluginFromPythonStack();
            } catch (Throwable ignore) {
            }
        }
        return pluginId;
    }

    // ---------- кодогенерация dexmaker ----------

    // ВНИМАНИЕ: com.android.dx API строго generic-типизирован (move/compare требуют
    // одинаковый T с обеих сторон, invokeDirect — receiver Local<? extends D> от D
    // MethodId). Capture'ы от TypeId<?> между собой не унифицируются, поэтому вся
    // кодогенерация ниже работает на raw Local/MethodId/FieldId (как и референс).
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void generateDispatchMethod(DexMaker dexMaker, TypeId<?> proxyType, String name,
                                               Class<?> returnType, Class<?>[] paramTypes, int modifiers,
                                               FieldId peerField, String classKey, String methodKey) {
        boolean isStatic = Modifier.isStatic(modifiers);
        TypeId<?>[] paramTypeIds = toTypeIds(paramTypes);
        TypeId<?> retTypeId = TypeId.get(returnType);
        Code code = dexMaker.declare(proxyType.getMethod(retTypeId, name, paramTypeIds), modifiers);
        Local thisLocal = isStatic ? null : code.getThis(proxyType);
        Local peerLocal = code.newLocal(OBJECT_ID);
        Local receiverLocal = isStatic ? code.newLocal(OBJECT_ID) : null;
        Local classKeyLocal = code.newLocal(TypeId.STRING);
        Local methodKeyLocal = code.newLocal(TypeId.STRING);
        Local argsLocal = code.newLocal(OBJECT_ARRAY_ID);
        Local sizeLocal = code.newLocal(TypeId.INT);
        Local indexLocal = code.newLocal(TypeId.INT);
        Local resultLocal = code.newLocal(OBJECT_ID);
        // dexmaker разрешает заводить локальные только до первой инструкции,
        // поэтому и боксы аргументов, и переменная возврата объявляются здесь.
        Local[] boxedLocals = new Local[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            boxedLocals[i] = code.newLocal(OBJECT_ID);
        }
        Local returnLocal = returnType == void.class || returnType == Void.class
                ? null : code.newLocal(retTypeId);

        if (isStatic) {
            code.loadConstant(peerLocal, null);
            code.loadConstant(receiverLocal, null);
        } else {
            code.iget(peerField, peerLocal, thisLocal);
        }
        code.loadConstant(classKeyLocal, classKey);
        code.loadConstant(methodKeyLocal, methodKey);
        code.loadConstant(sizeLocal, paramTypes.length);
        code.newArray(argsLocal, sizeLocal);
        for (int i = 0; i < paramTypes.length; i++) {
            Local param = code.getParameter(i, paramTypeIds[i]);
            boxValue(code, paramTypes[i], paramTypeIds[i], param, boxedLocals[i]);
            code.loadConstant(indexLocal, i);
            code.aput(argsLocal, indexLocal, boxedLocals[i]);
        }
        code.invokeStatic(DISPATCH_ID, resultLocal, classKeyLocal, methodKeyLocal, peerLocal,
                isStatic ? receiverLocal : thisLocal, argsLocal);
        emitReturn(code, returnType, resultLocal, returnLocal);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void generateSuperTrampoline(DexMaker dexMaker, TypeId<?> proxyType, Method method) {
        Class<?>[] paramTypes = method.getParameterTypes();
        TypeId<?>[] paramTypeIds = toTypeIds(paramTypes);
        TypeId<?> retTypeId = TypeId.get(method.getReturnType());
        Code code = dexMaker.declare(
                proxyType.getMethod(retTypeId, SUPER_PREFIX + method.getName(), paramTypeIds),
                Modifier.PUBLIC);
        Local thisLocal = code.getThis(proxyType);
        Local[] params = new Local[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            params[i] = code.getParameter(i, paramTypeIds[i]);
        }
        Local retLocal = method.getReturnType() == void.class ? null : code.newLocal(retTypeId);
        MethodId superMethod = TypeId.get(method.getDeclaringClass())
                .getMethod(retTypeId, method.getName(), paramTypeIds);
        code.invokeSuper(superMethod, retLocal, thisLocal, params);
        if (retLocal == null) {
            code.returnVoid();
        } else {
            code.returnValue(retLocal);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void generateConstructor(DexMaker dexMaker, TypeId<?> proxyType, TypeId<?> superType,
                                            Class<?>[] paramTypes, String classKey, String ctorKey) {
        TypeId<?>[] paramTypeIds = toTypeIds(paramTypes);
        Code code = dexMaker.declare(proxyType.getConstructor(paramTypeIds), Modifier.PUBLIC);
        Local thisLocal = code.getThis(proxyType);
        Local classKeyLocal = code.newLocal(TypeId.STRING);
        Local ctorKeyLocal = code.newLocal(TypeId.STRING);
        Local argsLocal = code.newLocal(OBJECT_ARRAY_ID);
        Local replacedLocal = code.newLocal(OBJECT_ARRAY_ID);
        Local nullLocal = code.newLocal(OBJECT_ID);
        Local sizeLocal = code.newLocal(TypeId.INT);
        Local indexLocal = code.newLocal(TypeId.INT);
        Local elemLocal = code.newLocal(OBJECT_ID);
        Local[] typedParams = new Local[paramTypes.length];
        Local[] boxedParams = new Local[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            typedParams[i] = code.newLocal(paramTypeIds[i]);
            boxedParams[i] = code.newLocal(OBJECT_ID);
        }

        for (int i = 0; i < paramTypes.length; i++) {
            code.move(typedParams[i], code.getParameter(i, paramTypeIds[i]));
        }
        code.loadConstant(classKeyLocal, classKey);
        code.loadConstant(ctorKeyLocal, ctorKey);
        code.loadConstant(sizeLocal, paramTypes.length);
        code.newArray(argsLocal, sizeLocal);
        for (int i = 0; i < paramTypes.length; i++) {
            boxValue(code, paramTypes[i], paramTypeIds[i], typedParams[i], boxedParams[i]);
            code.loadConstant(indexLocal, i);
            code.aput(argsLocal, indexLocal, boxedParams[i]);
        }
        code.loadConstant(nullLocal, null);
        code.invokeStatic(PRECONSTRUCT_ID, replacedLocal, classKeyLocal, ctorKeyLocal, argsLocal);
        Label keepOriginal = new Label();
        code.compare(Comparison.EQ, keepOriginal, replacedLocal, nullLocal);
        for (int i = 0; i < paramTypes.length; i++) {
            code.loadConstant(indexLocal, i);
            code.aget(elemLocal, replacedLocal, indexLocal);
            if (paramTypes[i].isPrimitive()) {
                MethodId unbox = HELPER_ID.getMethod(paramTypeIds[i],
                        "unbox" + capitalize(paramTypes[i].getName()), OBJECT_ID);
                code.invokeStatic(unbox, typedParams[i], elemLocal);
            } else {
                code.cast(typedParams[i], elemLocal);
            }
        }
        code.mark(keepOriginal);
        MethodId superCtor = superType.getConstructor(paramTypeIds);
        code.invokeDirect(superCtor, null, thisLocal, typedParams);
        code.invokeStatic(POSTCONSTRUCT_ID, null, classKeyLocal, ctorKeyLocal, thisLocal, argsLocal);
        code.returnVoid();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void generateFieldAccessor(DexMaker dexMaker, TypeId<?> proxyType, String fieldName,
                                              Class<?> fieldType, boolean isStatic, String accessorName,
                                              boolean getter, int modifiers) {
        TypeId<?> fieldTypeId = TypeId.get(fieldType);
        FieldId fieldId = proxyType.getField(fieldTypeId, fieldName);
        int accessorModifiers = isStatic ? modifiers : modifiers & ~Modifier.STATIC;
        boolean staticAccessor = Modifier.isStatic(accessorModifiers);
        if (getter) {
            Code code = dexMaker.declare(proxyType.getMethod(fieldTypeId, accessorName), accessorModifiers);
            Local value = code.newLocal(fieldTypeId);
            Local thisLocal = staticAccessor ? null : code.getThis(proxyType);
            if (isStatic) {
                code.sget(fieldId, value);
            } else {
                code.iget(fieldId, value, thisLocal);
            }
            code.returnValue(value);
        } else {
            Code code = dexMaker.declare(proxyType.getMethod(TypeId.VOID, accessorName, fieldTypeId),
                    accessorModifiers);
            Local param = code.getParameter(0, fieldTypeId);
            Local thisLocal = staticAccessor ? null : code.getThis(proxyType);
            if (isStatic) {
                code.sput(fieldId, param);
            } else {
                code.iput(fieldId, thisLocal, param);
            }
            code.returnVoid();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void boxValue(Code code, Class<?> type, TypeId<?> typeId, Local value, Local out) {
        MethodId box = HELPER_ID.getMethod(OBJECT_ID, "box", type.isPrimitive() ? typeId : OBJECT_ID);
        code.invokeStatic(box, out, value);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void emitReturn(Code code, Class<?> returnType,
                                   Local resultLocal, Local typed) {
        if (typed == null) {
            code.returnVoid();
            return;
        }
        TypeId<?> retTypeId = TypeId.get(returnType);
        if (returnType.isPrimitive()) {
            MethodId unbox = HELPER_ID.getMethod(retTypeId,
                    "unbox" + capitalize(returnType.getName()), OBJECT_ID);
            code.invokeStatic(unbox, typed, resultLocal);
        } else {
            code.cast(typed, resultLocal);
        }
        code.returnValue(typed);
    }

    // ---------- разбор спеки ----------

    private static List<FieldSpecLite> parseFields(JSONObject spec, ClassLoader cl) throws ClassNotFoundException {
        List<FieldSpecLite> out = new ArrayList<>();
        JSONArray fields = spec.optJSONArray("fields");
        if (fields == null) {
            return out;
        }
        for (int i = 0; i < fields.length(); i++) {
            JSONObject f = fields.optJSONObject(i);
            if (f == null) {
                continue;
            }
            FieldSpecLite lite = new FieldSpecLite();
            lite.name = optString(f, "name", null);
            String typeName = optString(f, "type", null);
            if (lite.name == null || typeName == null) {
                continue;
            }
            lite.type = resolveTypeName(typeName, cl);
            if (lite.type == void.class) {
                throw new IllegalArgumentException("field " + lite.name + " cannot be void");
            }
            int modifiers = optModifiers(f);
            lite.isStatic = f.optBoolean("static", false) || (modifiers > 0 && Modifier.isStatic(modifiers));
            lite.modifiers = fieldModifiers(modifiers, lite.isStatic);
            lite.hasInitial = f.has("initial") && !f.isNull("initial");
            if (lite.hasInitial) {
                lite.initial = f.opt("initial");
            }
            String getter = optString(f, "getter", null);
            if (getter != null) {
                lite.accessors.add(new AccessorLite(getter, Modifier.PUBLIC, true));
            }
            String setter = optString(f, "setter", null);
            if (setter != null) {
                lite.accessors.add(new AccessorLite(setter, Modifier.PUBLIC, false));
            }
            JSONArray accessors = f.optJSONArray("methods");
            if (accessors != null) {
                for (int j = 0; j < accessors.length(); j++) {
                    JSONObject accessor = accessors.optJSONObject(j);
                    String accessorName = accessor != null ? optString(accessor, "name", null) : null;
                    if (accessorName == null) {
                        continue;
                    }
                    boolean isGetter = accessor.has("getter")
                            ? accessor.optBoolean("getter", true)
                            : !"set".equals(optString(accessor, "kind", "get"));
                    lite.accessors.add(new AccessorLite(accessorName,
                            newMethodModifiers(optModifiers(accessor)), isGetter));
                }
            }
            out.add(lite);
        }
        return out;
    }

    private static List<MethodSpecLite> parseMethodSpecs(JSONObject spec) {
        List<MethodSpecLite> out = new ArrayList<>();
        JSONArray methods = spec.optJSONArray("methods");
        if (methods == null) {
            return out;
        }
        for (int i = 0; i < methods.length(); i++) {
            JSONObject m = methods.optJSONObject(i);
            if (m == null) {
                continue;
            }
            MethodSpecLite lite = new MethodSpecLite();
            lite.name = optString(m, "name", null);
            lite.key = optString(m, "key", null);
            lite.sig = optString(m, "sig", null);
            lite.returnName = optString(m, "return", null);
            lite.wantSuper = m.optBoolean("super", true);
            lite.mvel = optString(m, "mvel", null);
            lite.modifiers = optModifiers(m);
            JSONArray argNames = m.optJSONArray("arg_names");
            if (argNames != null) {
                lite.argNames = new ArrayList<>();
                for (int j = 0; j < argNames.length(); j++) {
                    lite.argNames.add(app.exteraless.plugins.JsonUtils.optStringOrNull(argNames, j));
                }
            }
            out.add(lite);
        }
        return out;
    }

    private static int optModifiers(JSONObject o) {
        if (o == null || !o.has("modifiers") || o.isNull("modifiers")) {
            return -1;
        }
        return o.optInt("modifiers", -1);
    }

    private static List<Class<?>[]> constructorParams(JSONObject spec, Class<?> superclass,
                                                      ClassLoader cl) throws ClassNotFoundException {
        List<Class<?>[]> out = new ArrayList<>();
        JSONArray ctors = spec.optJSONArray("constructors");
        if (ctors != null && ctors.length() > 0) {
            for (int i = 0; i < ctors.length(); i++) {
                JSONObject c = ctors.optJSONObject(i);
                if (c == null) {
                    continue;
                }
                String sig = optString(c, "sig", null);
                if (sig == null) {
                    continue;
                }
                String superSig = optString(c, "super_sig", null);
                if (superSig != null && !superSig.equals(sig)) {
                    FileLog.e(TAG + ": constructor super_sig != sig is not supported, using sig");
                }
                out.add(parseParameterTypes(sig, cl));
            }
            return out;
        }
        for (Constructor<?> ctor : superclass.getDeclaredConstructors()) {
            if (!Modifier.isPrivate(ctor.getModifiers())) {
                out.add(ctor.getParameterTypes());
            }
        }
        return out;
    }

    // ---------- рефлексия/типы ----------

    private static Map<String, Method> getAllOverridableMethods(Class<?> superclass,
                                                                List<Class<?>> interfaces) {
        Map<String, Method> out = new LinkedHashMap<>();
        // Сначала иерархия классов (конкретные реализации побеждают interface-abstract),
        // включая Object (equals/hashCode/toString переопределять можно).
        Set<String> sealed = new HashSet<>();
        for (Class<?> c = superclass; c != null; c = c.getSuperclass()) {
            collectDeclared(c, out);
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isFinal(m.getModifiers()) && !Modifier.isStatic(m.getModifiers())) {
                    sealed.add(resolutionKey(m.getName(), m.getParameterTypes()));
                }
            }
        }
        // Затем интерфейсы (BFS по всей иерархии).
        ArrayDeque<Class<?>> queue = new ArrayDeque<>(interfaces);
        for (Class<?> c = superclass; c != null; c = c.getSuperclass()) {
            Collections.addAll(queue, c.getInterfaces());
        }
        while (!queue.isEmpty()) {
            Class<?> iface = queue.poll();
            collectDeclared(iface, out);
            Collections.addAll(queue, iface.getInterfaces());
        }
        out.keySet().removeAll(sealed);
        return out;
    }

    private static void collectDeclared(Class<?> cls, Map<String, Method> out) {
        for (Method m : cls.getDeclaredMethods()) {
            int mod = m.getModifiers();
            if (Modifier.isStatic(mod) || Modifier.isFinal(mod) || m.isBridge() || m.isSynthetic()) {
                continue;
            }
            if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod)) {
                continue;
            }
            if (m.getName().startsWith(SUPER_PREFIX) || m.getName().startsWith(LEGACY_SUPER_PREFIX)) {
                continue;
            }
            out.putIfAbsent(resolutionKey(m.getName(), m.getParameterTypes()), m);
        }
    }

    private static Constructor<?> selectConstructor(ClassRecord rec, String ctorSig, Object[] args)
            throws Exception {
        if (ctorSig != null && !ctorSig.isEmpty()) {
            Class<?>[] params = parseParameterTypes(ctorSig, rec.clazz.getClassLoader());
            return rec.clazz.getDeclaredConstructor(params);
        }
        for (Constructor<?> ctor : rec.clazz.getDeclaredConstructors()) {
            if (ctor.getParameterTypes().length == args.length
                    && argsCompatible(args, ctor.getParameterTypes())) {
                return ctor;
            }
        }
        return null;
    }

    private static boolean argsCompatible(Object[] args, Class<?>[] params) {
        for (int i = 0; i < params.length; i++) {
            Object a = args[i];
            if (a == null) {
                if (params[i].isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (params[i].isPrimitive()) {
                if (params[i] == boolean.class) {
                    if (!(a instanceof Boolean)) return false;
                } else if (params[i] == char.class) {
                    if (!(a instanceof Character) && !(a instanceof Number)
                            && !(a instanceof String && ((String) a).length() == 1)) return false;
                } else if (!(a instanceof Number)) {
                    return false;
                }
                continue;
            }
            if (params[i].isInstance(a)) {
                continue;
            }
            if (params[i] == String.class && a instanceof CharSequence) {
                continue;
            }
            return false;
        }
        return true;
    }

    private static Object[] coerceArgs(Object[] args, Class<?>[] params) {
        Object[] out = new Object[params.length];
        for (int i = 0; i < params.length; i++) {
            out[i] = i < args.length ? coerce(args[i], params[i]) : defaultValue(params[i]);
        }
        return out;
    }

    private static Object convertResult(PyObject result, Class<?> returnType) {
        if (returnType == void.class || returnType == Void.class) {
            return null;
        }
        if (result == null) {
            return defaultValue(returnType);
        }
        try {
            if (returnType.isPrimitive()) {
                return coerce(result.toJava(Object.class), returnType);
            }
            return result.toJava(returnType);
        } catch (Throwable t) {
            FileLog.e(TAG + ": cannot convert dispatch result to " + returnType.getName(), t);
            return defaultValue(returnType);
        }
    }

    private static Object safeResult(Object value, Class<?> returnType) {
        if (value instanceof PyObject) {
            return convertResult((PyObject) value, returnType);
        }
        Object coerced = coerce(value, returnType);
        if (coerced != null && !returnType.isPrimitive() && !returnType.isInstance(coerced)) {
            FileLog.e(TAG + ": result " + coerced.getClass().getName() + " is not a " + returnType.getName());
            return null;
        }
        return coerced;
    }

    private static Object superOrDefault(MethodRecord mr, Object proxy, Object[] args) {
        if (mr.trampoline != null && proxy != null) {
            try {
                return mr.trampoline.invoke(proxy, args);
            } catch (Throwable t) {
                FileLog.e(TAG + ": super fallback failed for " + mr.pyKey, t);
            }
        }
        return defaultValue(mr.returnType);
    }

    private static Object invokeHandler(Utilities.Callback3Return<Object, String, Object[], Object> handler,
                                        MethodRecord mr, Object proxy, Object[] args) {
        try {
            return safeResult(handler.run(proxy, mr.handlerName, args), mr.returnType);
        } catch (Throwable t) {
            FileLog.e(TAG + ": handler dispatch failed for " + mr.handlerName, t);
            return defaultValue(mr.returnType);
        }
    }

    private static Object invokeStaticPython(String classKey, MethodRecord mr, Object[] args) {
        String owner = ownerOf(CLASSES.get(classKey), classKey);
        String previous = owner != null ? PluginRuntime.enter(owner) : null;
        try {
            if (!Python.isStarted()) {
                return defaultValue(mr.returnType);
            }
            PyObject module = Python.getInstance().getModule(CLASSES_MODULE);
            if (module == null) {
                return defaultValue(mr.returnType);
            }
            Object[] callArgs = new Object[2 + args.length];
            callArgs[0] = classKey;
            callArgs[1] = mr.pyKey;
            System.arraycopy(args, 0, callArgs, 2, args.length);
            return convertResult(module.callAttr(STATIC_ATTR, callArgs), mr.returnType);
        } catch (Throwable t) {
            FileLog.e(TAG + ": static dispatch failed for " + mr.pyKey, t);
            return defaultValue(mr.returnType);
        } finally {
            if (owner != null) {
                PluginRuntime.exit(previous);
            }
        }
    }

    private static Object ensurePeer(ClassRecord rec, String classKey, Object proxy) {
        Field field = rec.peerField;
        if (field == null) {
            return null;
        }
        try {
            Object current = field.get(proxy);
            if (current != null || !Python.isStarted()) {
                return current;
            }
            PyObject module = Python.getInstance().getModule(CLASSES_MODULE);
            if (module == null) {
                return null;
            }
            String owner = ownerOf(rec, classKey);
            String previous = owner != null ? PluginRuntime.enter(owner) : null;
            PyObject created;
            try {
                created = module.callAttr(PEER_ATTR, classKey, proxy);
            } finally {
                if (owner != null) {
                    PluginRuntime.exit(previous);
                }
            }
            if (created == null) {
                return null;
            }
            synchronized (PEER_LOCK) {
                Object again = field.get(proxy);
                if (again != null) {
                    return again;
                }
                field.set(proxy, created);
                return created;
            }
        } catch (Throwable t) {
            FileLog.e(TAG + ": peer creation failed for " + classKey, t);
            return null;
        }
    }

    private static String constructorName(ClassRecord rec, String ctorKey) {
        String name = rec.constructorNames.get(ctorKey);
        return name != null ? name : CONSTRUCTOR_NAME;
    }

    private static Object[] toObjectArray(Object result) {
        if (result == null) {
            return null;
        }
        if (result instanceof Object[]) {
            return (Object[]) result;
        }
        if (result instanceof List) {
            return ((List<?>) result).toArray();
        }
        if (result instanceof PyObject) {
            PyObject py = (PyObject) result;
            try {
                Object[] arr = py.toJava(Object[].class);
                if (arr != null) {
                    return arr;
                }
            } catch (Throwable ignore) {
            }
            try {
                List<PyObject> items = py.asList();
                if (items != null) {
                    Object[] out = new Object[items.size()];
                    for (int i = 0; i < items.size(); i++) {
                        out[i] = items.get(i) != null ? items.get(i).toJava(Object.class) : null;
                    }
                    return out;
                }
            } catch (Throwable ignore) {
            }
            return null;
        }
        return new Object[]{result};
    }

    private static Object[] checkReplacement(Object[] replaced, Object[] original, String classKey) {
        if (replaced == null) {
            return null;
        }
        if (replaced.length != original.length) {
            FileLog.e(TAG + ": pre-init for " + classKey + " returned " + replaced.length
                    + " args, expected " + original.length);
            return null;
        }
        return replaced;
    }

    private static Object executeMvel(ClassRecord rec, MethodRecord mr, Object peer, Object proxy, Object[] args) {
        Object python = peer;
        if ((python == null || python == RETIRED_PEER) && rec.refPeerField != null && proxy != null) {
            try {
                python = rec.refPeerField.get(proxy);
            } catch (Throwable ignore) {
            }
        }
        if (python == RETIRED_PEER) {
            python = null;
        }
        String previous = PluginRuntime.enter(rec.owner);
        try {
            Map<String, Object> vars = new HashMap<>();
            vars.put("java", proxy);
            vars.put("proxy", proxy);
            vars.put("python", python);
            vars.put("py", python);
            vars.put("self", python);
            vars.put("args", args);
            vars.put("argc", args.length);
            for (int i = 0; i < args.length; i++) {
                vars.put("arg" + i, args[i]);
                if (mr.argNames != null && i < mr.argNames.length) {
                    String argName = mr.argNames[i];
                    if (argName != null && !argName.isEmpty()) {
                        vars.put(argName, args[i]);
                    }
                }
            }
            if (MVEL_CACHE.size() >= MVEL_CACHE_LIMIT) {
                MVEL_CACHE.clear();
            }
            Serializable compiled = MVEL_CACHE.computeIfAbsent(mr.mvel, MVEL::compileExpression);
            return safeResult(MVEL.executeExpression(compiled, proxy, vars), mr.returnType);
        } catch (Throwable t) {
            FileLog.e(TAG + ": MVEL failed for " + mr.pyKey, t);
            return defaultValue(mr.returnType);
        } finally {
            PluginRuntime.exit(previous);
        }
    }

    static Object coerce(Object value, Class<?> type) {
        if (type == void.class || type == Void.class) {
            return null;
        }
        if (value == null || value == JSONObject.NULL) {
            return defaultValue(type);
        }
        if (type.isPrimitive()) {
            if (type == boolean.class) {
                if (value instanceof Boolean) return value;
                if (value instanceof Number) return ((Number) value).intValue() != 0;
                return Boolean.parseBoolean(String.valueOf(value));
            }
            if (type == char.class) {
                if (value instanceof Character) return value;
                if (value instanceof Number) return (char) ((Number) value).intValue();
                String s = String.valueOf(value);
                return s.isEmpty() ? (char) 0 : s.charAt(0);
            }
            Number n = value instanceof Number ? (Number) value : null;
            if (n == null && value instanceof Boolean) {
                n = (Boolean) value ? 1 : 0;
            }
            if (n == null) {
                try {
                    n = Double.parseDouble(String.valueOf(value));
                } catch (Exception e) {
                    return defaultValue(type);
                }
            }
            if (type == int.class) return n.intValue();
            if (type == long.class) return n.longValue();
            if (type == double.class) return n.doubleValue();
            if (type == float.class) return n.floatValue();
            if (type == short.class) return n.shortValue();
            if (type == byte.class) return n.byteValue();
            return defaultValue(type);
        }
        if (type.isInstance(value)) {
            return value;
        }
        if (type == String.class) {
            return String.valueOf(value);
        }
        return value;
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) return false;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0d;
        if (type == float.class) return 0.0f;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return (char) 0;
        return 0;
    }

    // ---------- имена/дескрипторы ----------

    private static String resolutionKey(String name, Class<?>[] params) {
        return name + "|" + paramsDescriptor(params);
    }

    private static String refSignature(String name, Class<?>[] params) {
        StringBuilder sb = new StringBuilder(name);
        if (params != null) {
            for (Class<?> param : params) {
                sb.append(':').append(param.getName());
            }
        }
        return sb.toString();
    }

    private static String expandedKey(Method m) {
        return expandedKey(m.getName(), m.getParameterTypes(), m.getReturnType());
    }

    private static String expandedKey(String name, Class<?>[] params, Class<?> ret) {
        return name + "|" + paramsDescriptor(params) + descriptorOf(ret);
    }

    private static String paramsDescriptor(Class<?>[] params) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : params) {
            sb.append(descriptorOf(p));
        }
        return sb.append(')').toString();
    }

    private static String descriptorOf(Class<?> type) {
        if (type.isPrimitive()) {
            if (type == void.class) return "V";
            if (type == boolean.class) return "Z";
            if (type == byte.class) return "B";
            if (type == char.class) return "C";
            if (type == short.class) return "S";
            if (type == int.class) return "I";
            if (type == long.class) return "J";
            if (type == float.class) return "F";
            if (type == double.class) return "D";
        }
        if (type.isArray()) {
            return type.getName().replace('.', '/');
        }
        return "L" + type.getName().replace('.', '/') + ";";
    }

    private static Class<?> typeFromDescriptor(String desc, int[] pos, ClassLoader cl)
            throws ClassNotFoundException {
        char c = desc.charAt(pos[0]++);
        switch (c) {
            case 'V': return void.class;
            case 'Z': return boolean.class;
            case 'B': return byte.class;
            case 'C': return char.class;
            case 'S': return short.class;
            case 'I': return int.class;
            case 'J': return long.class;
            case 'F': return float.class;
            case 'D': return double.class;
            case 'L': {
                int semi = desc.indexOf(';', pos[0]);
                String name = desc.substring(pos[0], semi).replace('/', '.');
                pos[0] = semi + 1;
                return forName(name, cl);
            }
            case '[':
                return Array.newInstance(typeFromDescriptor(desc, pos, cl), 0).getClass();
            default:
                throw new ClassNotFoundException("bad descriptor: " + desc);
        }
    }

    private static Class<?>[] parseParameterTypes(String sig, ClassLoader cl) throws ClassNotFoundException {
        int open = sig.indexOf('(');
        int close = sig.indexOf(')', open);
        if (open < 0 || close < 0) {
            throw new ClassNotFoundException("bad method signature: " + sig);
        }
        List<Class<?>> out = new ArrayList<>();
        int[] pos = {open + 1};
        while (pos[0] < close) {
            out.add(typeFromDescriptor(sig, pos, cl));
        }
        return out.toArray(new Class<?>[0]);
    }

    private static Class<?> parseReturnType(String sig, ClassLoader cl) throws ClassNotFoundException {
        int close = sig.indexOf(')');
        if (close < 0) {
            throw new ClassNotFoundException("bad method signature: " + sig);
        }
        int[] pos = {close + 1};
        return typeFromDescriptor(sig, pos, cl);
    }

    private static Class<?> resolveTypeName(String name, ClassLoader cl) throws ClassNotFoundException {
        switch (name) {
            case "void": return void.class;
            case "boolean": return boolean.class;
            case "byte": return byte.class;
            case "char": return char.class;
            case "short": return short.class;
            case "int": return int.class;
            case "long": return long.class;
            case "float": return float.class;
            case "double": return double.class;
            default:
        }
        if (name.endsWith("[]")) {
            return Array.newInstance(resolveTypeName(name.substring(0, name.length() - 2), cl), 0).getClass();
        }
        if (name.startsWith("[")) {
            int[] pos = {0};
            return typeFromDescriptor(name, pos, cl);
        }
        if (name.startsWith("L") && name.endsWith(";")) {
            int[] pos = {0};
            return typeFromDescriptor(name, pos, cl);
        }
        return forName(name, cl);
    }

    private static Class<?> forName(String name, ClassLoader cl) throws ClassNotFoundException {
        try {
            return Class.forName(name, false, cl);
        } catch (ClassNotFoundException e) {
            String n = name;
            int idx;
            while ((idx = n.lastIndexOf('.')) > 0) {
                n = n.substring(0, idx) + "$" + n.substring(idx + 1);
                try {
                    return Class.forName(n, false, cl);
                } catch (ClassNotFoundException ignore) {
                }
            }
            throw e;
        }
    }

    // ---------- утилиты ----------

    private static ClassLoader appClassLoader() {
        if (ApplicationLoader.applicationContext != null) {
            return ApplicationLoader.applicationContext.getClassLoader();
        }
        return ClassProxyFactory.class.getClassLoader();
    }

    private static ClassLoader currentLoader(String pluginId) {
        ClassLoader loader = PLUGIN_LOADERS.get(pluginId != null ? pluginId : NO_OWNER);
        return loader != null ? loader : appClassLoader();
    }

    private static Class<?> resolveAcrossLoaders(String name) throws Exception {
        try {
            return resolveTypeName(name, appClassLoader());
        } catch (Exception e) {
            for (ClassLoader loader : PLUGIN_LOADERS.values()) {
                try {
                    return resolveTypeName(name, loader);
                } catch (Exception ignored) {
                }
            }
            throw e;
        }
    }

    private static final class LegacyKey {
        final String owner;
        final Class<?> baseClass;
        final List<Class<?>> interfaces;
        final List<Method> methods;
        final List<Constructor<?>> constructors;
        final String name;
        final boolean overrideAll;
        final Utilities.Callback3Return<Object, String, Object[], Object> handler;
        final int hash;

        LegacyKey(String owner, Class<?> baseClass, List<Class<?>> interfaces, List<Method> methods,
                  List<Constructor<?>> constructors, String name, boolean overrideAll,
                  Utilities.Callback3Return<Object, String, Object[], Object> handler) {
            this.owner = owner;
            this.baseClass = baseClass;
            this.interfaces = interfaces != null ? new ArrayList<>(interfaces) : null;
            this.methods = methods != null ? new ArrayList<>(methods) : null;
            this.constructors = constructors != null ? new ArrayList<>(constructors) : null;
            this.name = name;
            this.overrideAll = overrideAll;
            this.handler = handler;
            this.hash = java.util.Objects.hash(owner, baseClass, this.interfaces, this.methods,
                    this.constructors, name, overrideAll, handlerHash(handler));
        }

        private static int handlerHash(Object handler) {
            if (handler == null) {
                return 0;
            }
            try {
                return handler.hashCode();
            } catch (Throwable t) {
                return System.identityHashCode(handler);
            }
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof LegacyKey)) {
                return false;
            }
            LegacyKey other = (LegacyKey) o;
            if (hash != other.hash || overrideAll != other.overrideAll || baseClass != other.baseClass
                    || !java.util.Objects.equals(owner, other.owner)
                    || !java.util.Objects.equals(name, other.name)
                    || !java.util.Objects.equals(interfaces, other.interfaces)
                    || !java.util.Objects.equals(methods, other.methods)
                    || !java.util.Objects.equals(constructors, other.constructors)) {
                return false;
            }
            if (handler == other.handler) {
                return true;
            }
            try {
                return handler != null && handler.equals(other.handler);
            } catch (Throwable t) {
                return false;
            }
        }
    }

    private static boolean hasPublicField(Class<?> cls, String name) {
        return publicField(cls, name) != null;
    }

    private static Field publicField(Class<?> cls, String name) {
        try {
            return cls.getField(name);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field declaredField(Class<?> cls, String name) throws NoSuchFieldException {
        Field field = cls.getDeclaredField(name);
        if (!Modifier.isPublic(field.getModifiers())) {
            field.setAccessible(true);
        }
        return field;
    }

    private static String optString(JSONObject o, String key, String fallback) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return fallback;
        }
        return o.optString(key, fallback);
    }

    private static String sanitize(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            sb.append(Character.isLetterOrDigit(c) || c == '_' ? c : '_');
        }
        return sb.toString();
    }

    private static String capitalize(String name) {
        switch (name) {
            case "int": return "Int";
            case "boolean": return "Bool";
            case "short": return "Short";
            case "byte": return "Byte";
            case "char": return "Char";
            default:
                return name.substring(0, 1).toUpperCase() + name.substring(1);
        }
    }

    private static TypeId<?>[] toTypeIds(Class<?>[] classes) {
        TypeId<?>[] out = new TypeId[classes.length];
        for (int i = 0; i < classes.length; i++) {
            out[i] = TypeId.get(classes[i]);
        }
        return out;
    }

    private static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
