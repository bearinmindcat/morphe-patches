package org.ungoogled.samsungkeyboard.localai;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.annotation.Annotation;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/**
 * SBoard's "Local AI" (see the patch): the keyboard's Translate bar translates with the AI model Local Model Host runs
 * on the phone (ModelHost) instead of Google's or Samsung's servers. Idea and host from JohninNL's Dutch App Patches
 * (Gboard's Local AI, gitlab.com/johninnld/nl-morphe-patches, GPLv3) and Local Model Host (Apache-2.0); no code of
 * theirs is used.
 *
 * Samsung's Translate bar (off Galaxy AI) asks Google Cloud Translation through a Retrofit service with two calls: the
 * language list (GET v2/languages) and a translation (GET v2, q/source/target). The patch hands the keyboard a stand-in
 * for that service; the bar, its language picker, cache and the way it writes into the text field stay Samsung's.
 */
public final class LocalAi {
    private static final String TAG = "SBoardLocalAi";
    /** Translations can take a few seconds on a phone's CPU; the first one also loads the model. */
    private static final long TRANSLATE_TIMEOUT_MS = 90_000L;

    /**
     * Target languages offered: the 38 languages Local Model Host's Gemma setup treats as its writing baseline (as
     * Dutch's Gboard offers them), in Google's codes, Chinese as Simplified and Traditional.
     */
    private static final String[] LANGUAGES = {
            "ar", "bn", "bg", "zh-CN", "zh-TW", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de", "el", "he", "hi",
            "hu", "id", "it", "ja", "ko", "lv", "lt", "no", "pl", "pt", "ro", "ru", "sr", "sk", "sl", "es", "sw", "sv",
            "th", "tr", "uk", "vi",
    };

    private static volatile WeakReference<InputMethodService> keyboard = new WeakReference<>(null);
    private static final ExecutorService CHECKS = Executors.newSingleThreadExecutor(r -> new Thread(r, "sboard-local-ai-check"));

    private LocalAi() {
    }

    /** Called as the keyboard's input method service starts. */
    public static void keyboardCreated(InputMethodService service) {
        keyboard = new WeakReference<>(service);
    }

    static InputMethodService keyboard() {
        return keyboard.get();
    }

    /**
     * Whether the keyboard should take its Galaxy AI paths for Translate (One UI 6.1+ asks Samsung's AI service there):
     * never with Local AI, so the bar always comes to the stand-in below.
     */
    public static boolean galaxyAi(boolean samsung) {
        return false;
    }

    /** Whether a toolbar button keeps its privacy notice: Translate's (Google's) doesn't, nothing goes to Google. */
    public static boolean googlePrivacyNotice(String button) {
        return !"translation".equals(button);
    }

    /** The keyboard's Google Translate service, created by Retrofit: replaced by one answered on the phone. */
    public static Object translationService(Object google) {
        if (google == null) return null;
        Class<?>[] interfaces = google.getClass().getInterfaces();
        if (interfaces.length != 1) {
            Log.w(TAG, "Translate's service has " + interfaces.length + " interfaces; left as it is");
            return google;
        }
        Class<?> type = interfaces[0];
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new Translator());
    }

    /** The stand-in: languages from the list above, translations from the host. Both are called off the main thread. */
    private static final class Translator implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    default:
                        return "SBoard Local AI translator";
                }
            }
            String[] query = queryNames(method);
            Type result = resultType(method);
            if (indexOf(query, "q") < 0) {
                // The language list: the bar opens. Tell now if the host can't translate yet.
                checkInBackground();
                return google(result, languages());
            }
            String text = string(args, indexOf(query, "q"));
            String target = string(args, indexOf(query, "target"));
            Context context = context();
            if (context == null) throw new IllegalStateException("no keyboard");
            try {
                String translated = ModelHost.text(context, "translate", text, languageName(target), TRANSLATE_TIMEOUT_MS);
                return google(result, translation(translated));
            } catch (ModelHost.Failure f) {
                Log.i(TAG, "translate: " + f.code);
                Notice.show(context, f.code);
                // Samsung's own "couldn't translate" message follows.
                throw new IllegalStateException("Local AI: " + f.code);
            }
        }
    }

    private static Context context() {
        InputMethodService service = keyboard.get();
        return service == null ? null : service.getApplicationContext();
    }

    private static void checkInBackground() {
        Context context = context();
        if (context == null) return;
        CHECKS.execute(() -> {
            String problem = ModelHost.check(context);
            if (problem != null) Notice.show(context, problem);
        });
    }

    /** Each parameter's @Query name (Retrofit's annotation, kept for Retrofit), in order; null where there is none. */
    private static String[] queryNames(Method method) {
        Annotation[][] annotations = method.getParameterAnnotations();
        String[] names = new String[annotations.length];
        for (int i = 0; i < annotations.length; i++) {
            for (Annotation a : annotations[i]) {
                if (!a.annotationType().getName().endsWith(".Query")) continue;
                try {
                    names[i] = String.valueOf(a.annotationType().getMethod("value").invoke(a));
                } catch (ReflectiveOperationException e) {
                    names[i] = null;
                }
            }
        }
        // Retrofit's interface without its annotations: (key, format, q, source, target, continuation).
        if (indexOf(names, "key") < 0 && annotations.length == 6) return new String[] {"key", "format", "q", "source", "target", null};
        return names;
    }

    private static int indexOf(String[] names, String name) {
        for (int i = 0; i < names.length; i++) if (name.equals(names[i])) return i;
        return -1;
    }

    private static String string(Object[] args, int index) {
        return index < 0 || args == null || index >= args.length || args[index] == null ? "" : String.valueOf(args[index]);
    }

    /**
     * The result type a suspend call returns (Retrofit's own view of it: Continuation<? super T>), the keyboard's
     * GoogleResult.
     */
    private static Type resultType(Method method) {
        Type[] parameters = method.getGenericParameterTypes();
        if (parameters.length > 0 && parameters[parameters.length - 1] instanceof ParameterizedType) {
            Type argument = ((ParameterizedType) parameters[parameters.length - 1]).getActualTypeArguments()[0];
            if (argument instanceof WildcardType) {
                Type[] lower = ((WildcardType) argument).getLowerBounds();
                if (lower.length > 0) return lower[0];
            }
            return argument;
        }
        try {
            return Class.forName("com.samsung.android.honeyboard.textboard.translate.engine.google.GoogleResult", false,
                    LocalAi.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("no GoogleResult", e);
        }
    }

    /** Google's answer, read by the keyboard's own Gson, as from the network. */
    private static Object google(Type type, String json) throws ReflectiveOperationException {
        Class<?> gsonType = Class.forName("com.google.gson.Gson", true, LocalAi.class.getClassLoader());
        Object gson = gsonType.getConstructor().newInstance();
        // fromJson(String, Class) is what the keyboard itself calls (R8 may have dropped the other overloads).
        Class<?> raw = type instanceof Class ? (Class<?>) type
                : type instanceof ParameterizedType ? (Class<?>) ((ParameterizedType) type).getRawType() : Object.class;
        return gsonType.getMethod("fromJson", String.class, Class.class).invoke(gson, json, raw);
    }

    private static String languages() throws JSONException {
        JSONArray list = new JSONArray();
        for (String code : LANGUAGES) list.put(new JSONObject().put("language", code));
        return new JSONObject().put("data", new JSONObject().put("languages", list)).toString();
    }

    /** As Google returns it: HTML-escaped (the keyboard unescapes it). */
    private static String translation(String text) throws JSONException {
        String escaped = text.trim().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
        JSONArray list = new JSONArray().put(new JSONObject().put("translatedText", escaped));
        return new JSONObject().put("data", new JSONObject().put("translations", list)).toString();
    }

    /** The host takes the target language by name. */
    static String languageName(String code) {
        String c = code == null ? "" : code.trim().replace('_', '-');
        String lower = c.toLowerCase(Locale.ROOT);
        if (lower.equals("zh-tw") || lower.equals("zh-hant") || lower.equals("zh-hk")) return "Traditional Chinese";
        if (lower.startsWith("zh")) return "Simplified Chinese";
        Locale locale = Locale.forLanguageTag(lower);
        String name = locale.getDisplayLanguage(Locale.ENGLISH);
        return name == null || name.isEmpty() ? c : name;
    }
}
