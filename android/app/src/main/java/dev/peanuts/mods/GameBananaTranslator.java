package dev.peanuts.mods;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.tasks.Task;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** On-device translation for display-only mod metadata and GameBanana search. Original names and downloaded archives are never changed. */
public final class GameBananaTranslator {
    private GameBananaTranslator() {}

    private static final String PREFERENCES = "gamebanana_translations_v1";
    private static final String CACHE_ORDER = "cache_order";
    private static final String CACHE_PREFIX_ZH = "zh_";
    private static final String CACHE_PREFIX_EN = "en_";
    private static final int MAX_CACHE_ENTRIES = 500;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Map<String, List<Callback>> IN_FLIGHT = new HashMap<>();
    private static final Map<String, Translator> TRANSLATORS = new HashMap<>();
    private static final Map<String, Task<Void>> MODEL_DOWNLOADS = new HashMap<>();
    private static LanguageIdentifier languageIdentifier;

    public interface Callback { void onResult(Result result); }

    /** A failed or unsupported translation returns the unchanged original, so callers can always render usable text. */
    public static final class Result {
        public final String text;
        public final boolean translated;
        public final boolean available;

        private Result(String text, boolean translated, boolean available) {
            this.text = text;
            this.translated = translated;
            this.available = available;
        }
    }

    /**
     * Translate display metadata to Simplified Chinese with ML Kit's on-device model. The first use of a source language downloads its model;
     * subsequent translations run offline and successful results are kept in a bounded local cache. No source text is sent to a translation server.
     */
    public static void translate(Context context, String input, Callback callback) {
        String original = normalized(input);
        if (callback == null) return;
        if (original.isEmpty()) {
            deliver(callback, new Result(original, false, true));
            return;
        }
        Context app = appContext(context);
        if (app == null) {
            deliver(callback, new Result(original, false, false));
            return;
        }

        String key = cacheKey(original);
        String flightKey = "zh:" + key;
        String cached = cached(app, CACHE_PREFIX_ZH, key);
        if (cached != null) {
            deliver(callback, new Result(cached, !cached.equals(original), true));
            return;
        }
        if (enqueue(flightKey, callback)) identifyAndTranslate(app, original, key, flightKey);
    }

    /** Translate a Chinese GameBanana search term to English on device; failures return the original term for a safe fallback search. */
    public static void translateToEnglish(Context context, String input, Callback callback) {
        String original = normalized(input);
        if (callback == null) return;
        if (original.isEmpty()) {
            deliver(callback, new Result(original, false, true));
            return;
        }
        Context app = appContext(context);
        if (app == null) {
            deliver(callback, new Result(original, false, false));
            return;
        }

        String key = cacheKey(original);
        String flightKey = "en:" + key;
        String cached = cached(app, CACHE_PREFIX_EN, key);
        if (cached != null) {
            deliver(callback, new Result(cached, !cached.equals(original), true));
            return;
        }
        if (enqueue(flightKey, callback)) {
            translateWithModel(app, original, key, flightKey, CACHE_PREFIX_EN,
                    TranslateLanguage.CHINESE, TranslateLanguage.ENGLISH);
        }
    }

    private static String normalized(String input) { return input == null ? "" : input.trim(); }

    private static Context appContext(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    /** Adds a callback to an in-flight translation; true means this caller must start the operation. */
    private static boolean enqueue(String flightKey, Callback callback) {
        synchronized (LOCK) {
            List<Callback> callbacks = IN_FLIGHT.get(flightKey);
            boolean start = callbacks == null;
            if (callbacks == null) {
                callbacks = new ArrayList<>();
                IN_FLIGHT.put(flightKey, callbacks);
            }
            callbacks.add(callback);
            return start;
        }
    }

    private static void identifyAndTranslate(Context app, String original, String key, String flightKey) {
        try {
            LanguageIdentifier identifier = languageIdentifier();
            identifier.identifyLanguage(original)
                    .addOnSuccessListener(language -> {
                        if (language == null || language.equals("und") || language.length() != 2) {
                            finish(flightKey, original, null, false);
                            return;
                        }
                        if (TranslateLanguage.CHINESE.equals(language)) {
                            finish(flightKey, original, null, true);
                            return;
                        }
                        translateWithModel(app, original, key, flightKey, CACHE_PREFIX_ZH, language, TranslateLanguage.CHINESE);
                    })
                    .addOnFailureListener(error -> finish(flightKey, original, null, false));
        } catch (RuntimeException error) {
            finish(flightKey, original, null, false);
        }
    }

    private static LanguageIdentifier languageIdentifier() {
        synchronized (LOCK) {
            if (languageIdentifier == null) languageIdentifier = LanguageIdentification.getClient();
            return languageIdentifier;
        }
    }

    private static void translateWithModel(Context app, String original, String key, String flightKey,
                                           String cachePrefix, String sourceLanguage, String targetLanguage) {
        String modelKey = sourceLanguage + "->" + targetLanguage;
        final Translator translator;
        final Task<Void> model;
        try {
            synchronized (LOCK) {
                Translator found = TRANSLATORS.get(modelKey);
                if (found == null) {
                    TranslatorOptions options = new TranslatorOptions.Builder()
                            .setSourceLanguage(sourceLanguage)
                            .setTargetLanguage(targetLanguage)
                            .build();
                    found = Translation.getClient(options);
                    TRANSLATORS.put(modelKey, found);
                }
                translator = found;
                Task<Void> existing = MODEL_DOWNLOADS.get(modelKey);
                if (existing == null) {
                    existing = translator.downloadModelIfNeeded(new DownloadConditions.Builder().build());
                    MODEL_DOWNLOADS.put(modelKey, existing);
                }
                model = existing;
            }
            model.addOnSuccessListener(ignored -> {
                try {
                    translator.translate(original)
                            .addOnSuccessListener(output -> {
                                if (output == null || output.trim().isEmpty()) {
                                    finish(flightKey, original, null, false);
                                    return;
                                }
                                String translated = output.trim();
                                if (!translated.equals(original)) store(app, cachePrefix, key, translated);
                                finish(flightKey, original, translated, true);
                            })
                            .addOnFailureListener(error -> finish(flightKey, original, null, false));
                } catch (RuntimeException error) {
                    finish(flightKey, original, null, false);
                }
            }).addOnFailureListener(error -> {
                synchronized (LOCK) {
                    if (MODEL_DOWNLOADS.get(modelKey) == model) MODEL_DOWNLOADS.remove(modelKey);
                }
                finish(flightKey, original, null, false);
            });
        } catch (RuntimeException error) {
            finish(flightKey, original, null, false);
        }
    }

    private static String cached(Context context, String prefix, String key) {
        try { return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(prefix + key, null); }
        catch (RuntimeException error) { return null; }
    }

    private static void store(Context context, String prefix, String key, String translated) {
        try {
            SharedPreferences preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
            synchronized (LOCK) {
                String cacheId = prefix + key;
                List<String> order = new ArrayList<>();
                String saved = preferences.getString(CACHE_ORDER, "");
                if (!saved.isEmpty()) {
                    for (String old : saved.split(",")) {
                        if (old.isEmpty()) continue;
                        // Old versions stored raw hashes and only had zh_ values; preserve their cache order on upgrade.
                        String namespaced = old.startsWith(CACHE_PREFIX_ZH) || old.startsWith(CACHE_PREFIX_EN) ? old : CACHE_PREFIX_ZH + old;
                        if (!namespaced.equals(cacheId) && !order.contains(namespaced)) order.add(namespaced);
                    }
                }
                order.add(cacheId);
                SharedPreferences.Editor editor = preferences.edit().putString(cacheId, translated);
                while (order.size() > MAX_CACHE_ENTRIES) editor.remove(order.remove(0));
                editor.putString(CACHE_ORDER, String.join(",", order)).apply();
            }
        } catch (RuntimeException ignored) {
            // Translation remains usable for this screen even if the local preference store is unavailable.
        }
    }

    private static String cacheKey(String text) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private static void finish(String flightKey, String original, String translated, boolean available) {
        List<Callback> callbacks;
        synchronized (LOCK) { callbacks = IN_FLIGHT.remove(flightKey); }
        if (callbacks == null || callbacks.isEmpty()) return;
        String value = translated == null ? original : translated;
        Result result = new Result(value, translated != null && !translated.equals(original), available);
        MAIN.post(() -> {
            for (Callback callback : callbacks) {
                try { callback.onResult(result); }
                catch (RuntimeException ignored) { /* one screen going away must not block other waiters */ }
            }
        });
    }

    private static void deliver(Callback callback, Result result) {
        MAIN.post(() -> {
            try { callback.onResult(result); }
            catch (RuntimeException ignored) { /* the caller's screen may have gone away */ }
        });
    }
}
