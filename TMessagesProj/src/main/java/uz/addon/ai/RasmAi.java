package uz.addon.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.util.Base64;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.LayoutHelper;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import uz.addon.common.AddonKeys;
import uz.addon.common.AiClient;
import uz.addon.common.Page;
import uz.addon.vault.Vault;

/** Change a photo with the AI: pick a photo, write what to change, get a new picture. Uses OpenRouter credit. */
public class RasmAi extends Page {

    private static final int PICK = 8103;
    private static final String MODEL = "google/gemini-2.5-flash-image";

    private Bitmap source;
    private Bitmap result;
    private File saved;
    private String prompt = "";
    private boolean busy;
    private String error;

    @Override
    protected String title() {
        return "AI bilan rasmni o‘zgartirish";
    }

    @Override
    protected void build(Context c) {
        LinearLayout k = addCard(c);
        add(k, head(c, "1. Rasm tanlang"), 0);
        if (source != null) add(k, image(c, source), 8);
        add(k, button(c, source == null ? "Rasm tanlash" : "Boshqa rasm", source == null, v -> pick()), 10);

        LinearLayout p = addCard(c);
        add(p, head(c, "2. Nimani o‘zgartirish kerak?"), 0);
        EditText in = input(c, "Masalan: fonni dengiz qirg‘og‘iga almashtir", true);
        in.setText(prompt);
        in.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            public void afterTextChanged(android.text.Editable s) {
                prompt = s.toString();
            }
        });
        add(p, in, 8);
        add(p, button(c, busy ? "Tayyorlanmoqda…" : "O‘zgartirish", true, v -> run()), 10);
        add(p, body(c, "Rasm OpenRouter orqali AIga yuboriladi va har safar biroz kredit sarflanadi. Natija faqat telefoningizda saqlanadi."), 8);

        if (error != null) {
            LinearLayout e = addCard(c);
            add(e, verdict(c, 2, error), 0);
        }
        if (result != null) {
            LinearLayout r = addCard(c);
            add(r, head(c, "Natija"), 0);
            add(r, image(c, result), 8);
            if (saved != null) add(r, body(c, "Ilova galereyasiga saqlandi."), 8);
            add(r, button(c, "Ulashish", false, v -> share()), 10);
        }
    }

    private ImageView image(Context c, Bitmap b) {
        ImageView iv = new ImageView(c);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setMaxHeight(dp(360));
        iv.setImageBitmap(b);
        iv.setLayoutParams(LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        return iv;
    }

    private void pick() {
        if (busy) return;
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, PICK);
        } catch (Throwable ignore) {
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != PICK || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Context c = getParentActivity();
        if (c == null) return;
        Uri uri = data.getData();
        AiClient.POOL.execute(() -> {
            Bitmap b = load(c, uri);
            AndroidUtilities.runOnUIThread(() -> {
                if (b == null) {
                    error = "Rasmni ochib bo‘lmadi.";
                } else {
                    source = b;
                    result = null;
                    saved = null;
                    error = null;
                }
                rebuild();
            });
        });
    }

    /** Reads the photo at most 1280 px on its long side, turned upright. */
    private static Bitmap load(Context c, Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int side = Math.max(o.outWidth, o.outHeight);
            if (side <= 0) return null;
            int sample = 1;
            while (side / (sample * 2) >= 1280) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                b = BitmapFactory.decodeStream(in, null, o);
            }
            if (b == null) return null;
            int rot = 0;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                androidx.exifinterface.media.ExifInterface ex = new androidx.exifinterface.media.ExifInterface(in);
                rot = ex.getRotationDegrees();
            } catch (Throwable ignore) {
            }
            float scale = Math.min(1f, 1280f / Math.max(b.getWidth(), b.getHeight()));
            if (rot != 0 || scale < 1f) {
                Matrix m = new Matrix();
                m.postScale(scale, scale);
                m.postRotate(rot);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void run() {
        if (busy) return;
        if (source == null) {
            Toast.makeText(getParentActivity(), "Avval rasm tanlang", Toast.LENGTH_SHORT).show();
            return;
        }
        String ask = prompt.trim();
        if (ask.isEmpty()) {
            Toast.makeText(getParentActivity(), "Nimani o‘zgartirishni yozing", Toast.LENGTH_SHORT).show();
            return;
        }
        if (AddonKeys.openrouterKey().isEmpty()) {
            error = "Bu bo‘lim OpenRouter kaliti bilan ishlaydi, kalit topilmadi.";
            rebuild();
            return;
        }
        Context c = getParentActivity();
        if (c == null) return;
        busy = true;
        error = null;
        rebuild();
        Bitmap src = source;
        AiClient.POOL.execute(() -> {
            Bitmap out = null;
            String fail = null;
            try {
                out = call(src, ask);
                if (out == null) fail = "AI rasm qaytarmadi. Boshqacharoq yozib ko‘ring.";
            } catch (Throwable t) {
                fail = t.getMessage() == null ? "Ulanib bo‘lmadi. Internetni tekshiring." : t.getMessage();
            }
            File f = null;
            if (out != null) {
                try {
                    File dir = Vault.dir(c, Vault.SAVED);
                    f = new File(dir, "AI_rasm_" + System.currentTimeMillis() + ".jpg");
                    try (OutputStream os = new FileOutputStream(f)) {
                        out.compress(Bitmap.CompressFormat.JPEG, 92, os);
                    }
                } catch (Throwable ignore) {
                    f = null;
                }
            }
            Bitmap res = out;
            File file = f;
            String err = fail;
            AndroidUtilities.runOnUIThread(() -> {
                busy = false;
                if (res != null) {
                    result = res;
                    saved = file;
                }
                error = err;
                rebuild();
            });
        });
    }

    private static Bitmap call(Bitmap src, String ask) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        src.compress(Bitmap.CompressFormat.JPEG, 88, bos);
        String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);

        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "text").put("text",
                "Edit this photo as asked and return the edited image. Request: " + ask));
        content.put(new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", dataUrl)));
        JSONObject body = new JSONObject()
                .put("model", MODEL)
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", content)))
                .put("modalities", new JSONArray().put("image").put("text"));

        String base = AddonKeys.openrouterUrl().trim();
        if (base.isEmpty()) base = "https://openrouter.ai/api/v1";
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);

        HttpURLConnection c = (HttpURLConnection) new URL(base + "/chat/completions").openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(15_000);
            c.setReadTimeout(120_000);
            c.setDoOutput(true);
            c.setUseCaches(false);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Authorization", "Bearer " + AddonKeys.openrouterKey());
            c.setRequestProperty("X-Title", "Chat translator");
            c.setRequestProperty("HTTP-Referer", "https://localhost/");
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream os = c.getOutputStream()) {
                os.write(data);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : readAll(in);
            if (code == 401 || code == 403) throw new Exception("OpenRouter kaliti ishlamadi.");
            if (code == 402) throw new Exception("OpenRouter hisobida kredit tugagan.");
            if (code == 429) throw new Exception("Juda ko‘p so‘rov. Birozdan keyin urinib ko‘ring.");
            if (code >= 400) throw new Exception("AI xato qaytardi (" + code + ").");
            return firstImage(new JSONObject(text));
        } finally {
            c.disconnect();
        }
    }

    /** Takes the first picture from the answer: message.images, or an image part in the content. */
    private static Bitmap firstImage(JSONObject root) {
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return null;
        JSONObject msg = choices.optJSONObject(0) == null ? null : choices.optJSONObject(0).optJSONObject("message");
        if (msg == null) return null;
        JSONArray parts = msg.optJSONArray("images");
        Bitmap b = fromParts(parts);
        if (b != null) return b;
        return fromParts(msg.optJSONArray("content"));
    }

    private static Bitmap fromParts(JSONArray parts) {
        if (parts == null) return null;
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.optJSONObject(i);
            if (p == null) continue;
            JSONObject iu = p.optJSONObject("image_url");
            String url = iu != null ? iu.optString("url", "") : p.optString("image_url", "");
            Bitmap b = decode(url);
            if (b != null) return b;
        }
        return null;
    }

    private static Bitmap decode(String url) {
        if (url == null) return null;
        try {
            byte[] bytes;
            if (url.startsWith("data:")) {
                int comma = url.indexOf(',');
                if (comma < 0) return null;
                bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT);
            } else if (url.startsWith("https://")) {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(60_000);
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    bytes = bos.toByteArray();
                } finally {
                    c.disconnect();
                }
            } else {
                return null;
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Throwable t) {
            return null;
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

    private void share() {
        Context c = getParentActivity();
        if (c == null || saved == null) return;
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/jpeg");
            i.putExtra(Intent.EXTRA_STREAM, Vault.uri(c, saved));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(Intent.createChooser(i, "Ulashish"));
        } catch (Throwable ignore) {
        }
    }
}
