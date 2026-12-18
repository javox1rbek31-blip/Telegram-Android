package uz.addon.common;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The AI models, the same two services as the web app (translate.py / ai.py):
 * - FreeLLMAPI (the owner's server, OpenAI-compatible, Google Gemini models,
 *   several separated by commas, tried in that order);
 * - OpenRouter (paid, Claude).
 * The translator asks OpenRouter first and the free models after it; the AI
 * section asks the free models first and OpenRouter last (as on the server).
 * A model that is busy (502/503), at its limit (429) or keeps failing is
 * skipped for a while. Every call here blocks: run it off the main thread
 * (AiClient.POOL).
 */
public final class AiClient {

    private AiClient() {
    }

    public static final class Fail extends Exception {
        public Fail(String m) {
            super(m);
        }
    }

    /** Background threads for every network call of the add-ons. */
    public static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>());

    static {
        POOL.allowCoreThreadTimeOut(true);
    }

    private static final int OR_MAX_TOKENS = 8000;
    private static final long OR_PAUSE_LIMIT = 30_000;   // after 429/502/503
    private static final long OR_PAUSE_KEY = 600_000;    // after 401/402/403 (bad key, no credit)
    private static final long LIMIT_PAUSE = 30_000;      // a free model at its limit (429)
    private static final long BUSY_PAUSE = 20_000;       // a free model that said "busy"
    private static final long FREE_PAUSE = 120_000;      // after FREE_STRIKES failures in a row
    private static final int FREE_STRIKES = 3;
    private static final long FIRST_WAIT = 12_000;       // chat, free model: no first word after this long: the next model
    private static final long OR_FIRST_WAIT = 30_000;    // chat, the last model (OpenRouter)
    private static final long STALL = 15_000;            // chat: silent in the middle this long: the next model

    private static final Object LOCK = new Object();
    private static final Map<String, long[]> freeState = new HashMap<>(); // model -> {paused until, failures in a row}
    private static final Map<String, String> freeEffort = new HashMap<>(); // "model|effort" -> the effort it takes instead
    private static long orPausedUntil;

    private static final Pattern THINK = Pattern.compile("<(think|thinking|reasoning)>.*?</\\1>\\s*", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE = Pattern.compile("^```[\\w-]*\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final Pattern JSON_OBJ = Pattern.compile("\\{.*\\}", Pattern.DOTALL);

    // --- configuration -------------------------------------------------------

    public static boolean freeOn() {
        return !AddonKeys.freeUrl().isEmpty() && !AddonKeys.freeKey().isEmpty();
    }

    public static boolean orOn() {
        return !AddonKeys.openrouterKey().isEmpty();
    }

    public static boolean anyOn() {
        return freeOn() || orOn();
    }

    private static String freeBase() {
        String u = AddonKeys.freeUrl().trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    private static String orBase() {
        String u = AddonKeys.openrouterUrl().trim();
        if (u.isEmpty()) u = "https://openrouter.ai/api/v1";
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    public static String orModel() {
        String m = AddonKeys.openrouterModel().trim();
        return m.isEmpty() ? "anthropic/claude-sonnet-5.5" : m;
    }

    public static List<String> freeModels() {
        List<String> out = new ArrayList<>();
        for (String m : AddonKeys.freeModels().split(",")) {
            m = m.trim();
            if (!m.isEmpty()) out.add(m);
        }
        if (out.isEmpty()) out.add("gemini-3.5-flash");
        return out;
    }

    // --- skipping busy models --------------------------------------------------

    private static boolean paused(String model) {
        synchronized (LOCK) {
            long[] st = freeState.get(model);
            return st != null && System.currentTimeMillis() < st[0];
        }
    }

    private static void freeFailed(String model, long pause) {
        synchronized (LOCK) {
            long[] st = freeState.get(model);
            if (st == null) freeState.put(model, st = new long[2]);
            st[1]++;
            if (pause > 0 || st[1] >= FREE_STRIKES) {
                st[0] = System.currentTimeMillis() + Math.max(pause, st[1] >= FREE_STRIKES ? FREE_PAUSE : 0);
                if (st[1] >= FREE_STRIKES) st[1] = 0;
            }
        }
    }

    private static void freeOk(String model) {
        synchronized (LOCK) {
            long[] st = freeState.get(model);
            if (st != null) st[1] = 0;
        }
    }

    /** The free models to ask now, in the owner's order: those not paused (all of them if every one is). */
    private static List<String> readyModels() {
        List<String> all = freeModels();
        List<String> out = new ArrayList<>();
        for (String m : all) if (!paused(m)) out.add(m);
        return out.isEmpty() ? all : out;
    }

    private static boolean orReady() {
        synchronized (LOCK) {
            return orOn() && System.currentTimeMillis() >= orPausedUntil;
        }
    }

    private static void orFailed(int status) {
        long pause = (status == 401 || status == 402 || status == 403) ? OR_PAUSE_KEY
                : (status == 429 || status == 502 || status == 503) ? OR_PAUSE_LIMIT : 0;
        if (pause > 0) {
            synchronized (LOCK) {
                orPausedUntil = System.currentTimeMillis() + pause;
            }
        }
    }

    // --- HTTP ------------------------------------------------------------------

    private static final class Resp {
        int code;
        String body;
    }

    private static HttpURLConnection open(String url, String key, JSONObject body, int readTimeoutMs, boolean stream, boolean openRouter) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(10_000);
        c.setReadTimeout(Math.max(1000, readTimeoutMs));
        c.setDoOutput(true);
        c.setUseCaches(false);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Authorization", "Bearer " + key);
        if (stream) c.setRequestProperty("Accept", "text/event-stream");
        if (openRouter) {
            c.setRequestProperty("X-Title", "Chat translator");
            c.setRequestProperty("HTTP-Referer", "https://localhost/");
        }
        byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(data.length);
        try (OutputStream os = c.getOutputStream()) {
            os.write(data);
        }
        return c;
    }

    private static Resp post(String url, String key, JSONObject body, long timeoutMs, boolean openRouter) throws Exception {
        HttpURLConnection c = open(url, key, body, (int) timeoutMs, false, openRouter);
        try {
            Resp r = new Resp();
            r.code = c.getResponseCode();
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            r.body = in == null ? "" : readAll(in);
            return r;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    /** Only the answer: no "thinking" blocks, no ``` fences around it. */
    public static String clean(String text) {
        if (text == null) return "";
        text = THINK.matcher(text).replaceAll("").trim();
        Matcher m = FENCE.matcher(text);
        return (m.matches() ? m.group(1) : text).trim();
    }

    private static String contentOf(Object content) {
        if (content instanceof String) return (String) content;
        if (content instanceof JSONArray) {
            JSONArray a = (JSONArray) content;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p != null && "text".equals(p.optString("type"))) sb.append(p.optString("text"));
            }
            return sb.toString();
        }
        return "";
    }

    private static String onlyJson(String text) throws Fail {
        Matcher m = JSON_OBJ.matcher(text);
        String j = m.find() ? m.group() : text;
        try {
            new JSONObject(j);
        } catch (Exception e) {
            throw new Fail("not JSON");
        }
        return j;
    }

    private static JSONArray msgs(String system, String user) throws Exception {
        JSONArray a = new JSONArray();
        a.put(new JSONObject().put("role", "system").put("content", system));
        a.put(new JSONObject().put("role", "user").put("content", user));
        return a;
    }

    // --- one answer (translations) -----------------------------------------------

    /** One request to Claude through OpenRouter, never repeated. */
    private static String orCall(String system, String user, int maxTokens, boolean json, long timeoutMs, String effort) throws Exception {
        if (!orReady()) throw new Fail("openrouter paused");
        JSONObject body = new JSONObject()
                .put("model", orModel())
                .put("max_tokens", Math.min(maxTokens, OR_MAX_TOKENS))
                .put("messages", msgs(system, user));
        if ("high".equals(effort) || "low".equals(effort)) {
            body.put("reasoning", new JSONObject().put("effort", "low"));
        }
        Resp r = post(orBase() + "/chat/completions", AddonKeys.openrouterKey(), body, timeoutMs, true);
        if (r.code != 200) {
            orFailed(r.code);
            throw new Fail("openrouter HTTP " + r.code);
        }
        JSONObject choice = new JSONObject(r.body).getJSONArray("choices").getJSONObject(0);
        String finish = choice.isNull("finish_reason") ? null : choice.optString("finish_reason", null);
        if (finish != null && !"stop".equals(finish) && !"end_turn".equals(finish)) throw new Fail("openrouter finish " + finish);
        String text = clean(contentOf(choice.getJSONObject("message").opt("content")));
        if (json) text = onlyJson(text);
        if (text.isEmpty()) throw new Fail("openrouter empty");
        return text;
    }

    /** One free model; a refused "thinking" level is asked again with "low", a busy last model once more. */
    private static String freeOne(String model, String system, String user, int maxTokens, boolean json, long timeoutMs, String effort, boolean last) throws Exception {
        long start = System.currentTimeMillis();
        String eff = effort;
        if (eff != null && !"low".equals(eff)) {
            synchronized (LOCK) {
                String e2 = freeEffort.get(model + "|" + eff);
                if (e2 != null) eff = e2;
            }
        }
        boolean refused = false, retried = false;
        Resp r;
        while (true) {
            JSONObject body = new JSONObject()
                    .put("model", model)
                    .put("max_tokens", Math.max(maxTokens, 8000))
                    .put("messages", msgs(system, user));
            if (eff != null) body.put("reasoning_effort", eff);
            long left = timeoutMs - (System.currentTimeMillis() - start);
            if (left < 1000) throw new Fail("no time left");
            try {
                r = post(freeBase() + "/v1/chat/completions", AddonKeys.freeKey(), body, left, false);
            } catch (Exception e) {
                freeFailed(model, 0);
                throw new Fail(model + " " + e.getClass().getSimpleName());
            }
            if (r.code == 400 && !refused && eff != null && !"low".equals(eff)) {
                refused = true;
                synchronized (LOCK) {
                    freeEffort.put(model + "|" + effort, "low");
                }
                eff = "low";
                continue;
            }
            boolean busy = r.code == 502 || r.code == 503;
            if (busy && last && !retried && System.currentTimeMillis() - start + 1000 < timeoutMs / 2) {
                retried = true;
                Thread.sleep(1000);
                continue;
            }
            break;
        }
        if (r.code == 429) freeFailed(model, LIMIT_PAUSE);
        else if (r.code == 502 || r.code == 503) freeFailed(model, BUSY_PAUSE);
        else if (r.code >= 500) freeFailed(model, 0);
        if (r.code != 200) throw new Fail(model + " HTTP " + r.code);
        freeOk(model);
        JSONObject choice = new JSONObject(r.body).getJSONArray("choices").getJSONObject(0);
        String finish = choice.isNull("finish_reason") ? null : choice.optString("finish_reason", null);
        if (finish != null && !"stop".equals(finish)) throw new Fail(model + " finish " + finish);
        String text = clean(contentOf(choice.getJSONObject("message").opt("content")));
        if (text.isEmpty()) throw new Fail(model + " empty");
        if (json) text = onlyJson(text);
        return text;
    }

    private static String freeChain(String system, String user, int maxTokens, boolean json, long budgetMs, String effort) throws Fail {
        List<String> models = readyModels();
        long start = System.currentTimeMillis();
        for (int i = 0; i < models.size(); i++) {
            long left = budgetMs - (System.currentTimeMillis() - start);
            if (left < 1500) break;
            boolean last = i == models.size() - 1;
            long t = last ? left : Math.max(3000, (long) (left * 0.6));
            try {
                return freeOne(models.get(i), system, user, maxTokens, json, t, effort, last);
            } catch (Exception ignored) {
                // the next model
            }
        }
        throw new Fail("translate_failed");
    }

    /**
     * The translator's order (translate.py _ai_call): Claude through OpenRouter
     * first with half the time, then the free models with the rest.
     * json: the answer must be one JSON object.
     */
    public static String translateCall(String system, String user, int maxTokens, boolean json, long budgetMs, String effort) throws Fail {
        long start = System.currentTimeMillis();
        if (orReady()) {
            try {
                return orCall(system, user, maxTokens, json, (long) (budgetMs * (freeOn() ? 0.5 : 1.0)), effort);
            } catch (Exception ignored) {
                // the free models get the time left
            }
        }
        if (freeOn()) {
            long left = Math.max(3000, budgetMs - (System.currentTimeMillis() - start));
            return freeChain(system, user, maxTokens, json, left, effort == null ? "minimal" : effort);
        }
        throw new Fail(anyOn() ? "translate_failed" : "no_keys");
    }

    // --- the AI section: answers written piece by piece -------------------------------

    public interface StreamListener {
        /** The model writing broke off: what was shown is cleared, the next model writes it again. */
        void onReset();

        void onDelta(String text);
    }

    /** ai.py order: the free models first, Claude through OpenRouter last. Returns the whole answer. */
    public static String chatStream(JSONArray messages, AtomicBoolean cancel, StreamListener l) throws Fail {
        if (freeOn()) {
            for (String model : readyModels()) {
                if (cancel.get()) throw new Fail("cancelled");
                StringBuilder got = new StringBuilder();
                try {
                    if (streamOne(false, model, messages, cancel, l, got)) return got.toString();
                } catch (Exception ignored) {
                    // the next model
                }
                if (got.length() > 0) l.onReset();
            }
        }
        if (orReady()) {
            StringBuilder got = new StringBuilder();
            try {
                if (streamOne(true, orModel(), messages, cancel, l, got)) return got.toString();
            } catch (Exception ignored) {
                // nothing left to ask
            }
            if (got.length() > 0) l.onReset();
        }
        if (cancel.get()) throw new Fail("cancelled");
        throw new Fail(anyOn() ? "ai_failed" : "no_keys");
    }

    /** True: a complete answer was written into got. */
    private static boolean streamOne(boolean openRouter, String model, JSONArray messages, AtomicBoolean cancel, StreamListener l, StringBuilder got) throws Exception {
        JSONObject body = new JSONObject().put("model", model).put("messages", messages).put("stream", true);
        if (openRouter) {
            body.put("max_tokens", OR_MAX_TOKENS).put("reasoning", new JSONObject().put("effort", "low"));
        } else {
            // No long "thinking" before the first word: that is what made the answers slow.
            body.put("max_tokens", 8000).put("reasoning_effort", "none");
        }
        HttpURLConnection c = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            c = openRouter
                    ? open(orBase() + "/chat/completions", AddonKeys.openrouterKey(), body, (int) OR_FIRST_WAIT, true, true)
                    : open(freeBase() + "/v1/chat/completions", AddonKeys.freeKey(), body, (int) FIRST_WAIT, true, false);
            int code;
            try {
                code = c.getResponseCode();
            } catch (Exception e) {
                c.disconnect();
                if (!openRouter) freeFailed(model, 0);
                throw e;
            }
            if (code == 400 && !openRouter && body.has("reasoning_effort")) {
                c.disconnect();
                // this model does not take "none": "low", then nothing
                if ("none".equals(body.optString("reasoning_effort"))) body.put("reasoning_effort", "low");
                else body.remove("reasoning_effort");
                continue;
            }
            if (code != 200) {
                c.disconnect();
                if (openRouter) orFailed(code);
                else if (code == 429) freeFailed(model, LIMIT_PAUSE);
                else if (code == 502 || code == 503) freeFailed(model, BUSY_PAUSE);
                else if (code >= 500) freeFailed(model, 0);
                return false;
            }
            break;
        }
        if (c == null) return false;
        String finish = null;
        boolean done = false;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            c.setReadTimeout((int) STALL);
            String line;
            StringBuilder raw = new StringBuilder(); // everything written, thinking included
            while ((line = br.readLine()) != null) {
                if (cancel.get()) return false;
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.equals("[DONE]")) {
                    done = true;
                    break;
                }
                if (data.isEmpty()) continue;
                JSONObject j;
                try {
                    j = new JSONObject(data);
                } catch (Exception e) {
                    continue;
                }
                if (j.has("error")) return false;
                JSONArray ch = j.optJSONArray("choices");
                if (ch == null || ch.length() == 0) continue;
                JSONObject c0 = ch.getJSONObject(0);
                JSONObject delta = c0.optJSONObject("delta");
                if (delta != null) {
                    String piece = contentOf(delta.opt("content"));
                    if (!piece.isEmpty()) {
                        raw.append(piece);
                        String shown = visible(raw.toString());
                        if (shown.length() > got.length() && shown.startsWith(got.toString())) {
                            String add = shown.substring(got.length());
                            got.append(add);
                            l.onDelta(add);
                        }
                    }
                }
                if (!c0.isNull("finish_reason")) finish = c0.optString("finish_reason", null);
            }
        } finally {
            c.disconnect();
        }
        if (!openRouter) freeOk(model);
        boolean complete = got.length() > 0 && (finish == null ? done : ("stop".equals(finish) || "end_turn".equals(finish)));
        return complete;
    }

    /** What may be shown of the text so far: no "thinking" block (nor an unfinished one). */
    private static String visible(String raw) {
        String t = THINK.matcher(raw).replaceAll("");
        Matcher open = Pattern.compile("<(think|thinking|reasoning)>", Pattern.CASE_INSENSITIVE).matcher(t);
        if (open.find()) t = t.substring(0, open.start());
        return t.replaceFirst("^\\s+", "");
    }
}
