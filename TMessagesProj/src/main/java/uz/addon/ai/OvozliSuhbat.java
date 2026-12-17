package uz.addon.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import uz.addon.common.AiClient;
import uz.addon.common.Page;
import uz.addon.common.Press;

/** 11: talk with the AI by voice. Speech is turned into text by the phone's speech service, the answer is read aloud. */
public class OvozliSuhbat extends BaseFragment {

    private static final String[] LANGS = {"uz-UZ", "ru-RU", "en-US"};
    private static final String[] LANG_NAMES = {"O‘zbekcha", "Русский", "English"};

    private int lang;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady;
    private final JSONArray history = new JSONArray();
    private final AtomicBoolean cancel = new AtomicBoolean();
    private TextView status, heard, answer, micButton, langButton;
    private boolean listening, busy, alive;

    @Override
    public boolean onFragmentCreate() {
        alive = true;
        try {
            String sys = Prompts.SYSTEM.replace("{date}", new java.text.SimpleDateFormat("d MMMM yyyy", Locale.ROOT).format(new java.util.Date()))
                    + "\n\nThis is a spoken conversation: the answer is read aloud. Reply in 1-4 short sentences of plain speech, no Markdown, no lists, no emoji.";
            history.put(new JSONObject().put("role", "system").put("content", sys));
        } catch (Throwable ignore) {
        }
        tts = new TextToSpeech(getContext() != null ? getContext() : org.telegram.messenger.ApplicationLoader.applicationContext, s -> ttsReady = s == TextToSpeech.SUCCESS);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        alive = false;
        cancel.set(true);
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(org.telegram.messenger.R.drawable.ic_ab_back);
        actionBar.setTitle("AI bilan gaplashish");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(20), dp(16), dp(20), dp(24));
        root.addView(col, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        OrbView orb = new OrbView(context);
        col.addView(orb, LayoutHelper.createLinear(200, 200, Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));
        status = Page.text(context, "Mikrofonni bosing va gapiring", 17, Theme.key_windowBackgroundWhiteBlackText, true);
        status.setGravity(Gravity.CENTER);
        col.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 16, 0, 0));

        ScrollView scroll = new ScrollView(context);
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        heard = Page.text(context, "", 15, Theme.key_windowBackgroundWhiteGrayText, false);
        heard.setGravity(Gravity.CENTER);
        answer = Page.text(context, "", 17, Theme.key_windowBackgroundWhiteBlackText, false);
        answer.setGravity(Gravity.CENTER);
        answer.setLineSpacing(dp(3), 1f);
        texts.addView(heard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        texts.addView(answer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));
        scroll.addView(texts);
        col.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f, 0, 12, 0, 12));

        langButton = Page.button(context, LANG_NAMES[lang], false, v -> {
            lang = (lang + 1) % LANGS.length;
            langButton.setText(LANG_NAMES[lang]);
        });
        col.addView(langButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 12));

        micButton = Page.text(context, "🎤", 30, Theme.key_featuredStickers_buttonText, false);
        micButton.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        micButton.setBackground(bg);
        micButton.setOnClickListener(v -> {
            if (listening) stopListening();
            else if (busy) interrupt();
            else startListening();
        });
        Press.apply(micButton, 0.9f);
        col.addView(micButton, LayoutHelper.createLinear(76, 76, Gravity.CENTER_HORIZONTAL));

        TextView note = Page.text(context, "Ovozingizni matnga telefonning nutq xizmati (odatda Google) aylantiradi. Matn AI xizmatiga yuboriladi.", 12, Theme.key_windowBackgroundWhiteGrayText, false);
        note.setGravity(Gravity.CENTER);
        col.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        fragmentView = root;
        if (!AiClient.anyOn()) status.setText("AI kalitlari ulanmagan");
        return root;
    }

    private void startListening() {
        Context c = getParentActivity();
        if (c == null || !AiClient.anyOn()) return;
        if (Build.VERSION.SDK_INT >= 23 && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            getParentActivity().requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7741);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)) {
            status.setText("Telefonda nutqni tanish xizmati yo‘q");
            return;
        }
        if (tts != null) tts.stop();
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(c);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) {
                    status.setText("Eshityapman…");
                }

                public void onBeginningOfSpeech() {
                }

                public void onRmsChanged(float rms) {
                    float s = 1f + Math.max(0, Math.min(10, rms)) / 40f;
                    micButton.setScaleX(s);
                    micButton.setScaleY(s);
                }

                public void onBufferReceived(byte[] b) {
                }

                public void onEndOfSpeech() {
                    status.setText("O‘ylayapman…");
                }

                public void onError(int error) {
                    listening = false;
                    micButton.setScaleX(1f);
                    micButton.setScaleY(1f);
                    status.setText(error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ? "Eshitmadim. Mikrofonni bosib qayta gapiring" : "Nutq xizmati javob bermadi. Qayta urinib ko‘ring");
                }

                public void onResults(Bundle results) {
                    listening = false;
                    micButton.setScaleX(1f);
                    micButton.setScaleY(1f);
                    ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String said = list == null || list.isEmpty() ? "" : list.get(0);
                    if (said.trim().isEmpty()) {
                        status.setText("Eshitmadim. Mikrofonni bosib qayta gapiring");
                        return;
                    }
                    heard.setText("«" + said + "»");
                    ask(said);
                }

                public void onPartialResults(Bundle partial) {
                    ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty()) heard.setText(list.get(0));
                }

                public void onEvent(int t, Bundle b) {
                }
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGS[lang]);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        listening = true;
        heard.setText("");
        recognizer.startListening(i);
    }

    private void stopListening() {
        if (recognizer != null) recognizer.stopListening();
    }

    private void interrupt() {
        cancel.set(true);
        if (tts != null) tts.stop();
        busy = false;
        status.setText("Mikrofonni bosing va gapiring");
    }

    private void ask(String said) {
        busy = true;
        cancel.set(false);
        answer.setText("");
        status.setText("O‘ylayapman…");
        try {
            history.put(new JSONObject().put("role", "user").put("content", said));
        } catch (Throwable ignore) {
        }
        final StringBuilder shown = new StringBuilder();
        AiClient.POOL.execute(() -> {
            String reply;
            try {
                reply = AiClient.chatStream(history, cancel, new AiClient.StreamListener() {
                    @Override
                    public void onReset() {
                        shown.setLength(0);
                        AndroidUtilities.runOnUIThread(() -> answer.setText(""));
                    }

                    @Override
                    public void onDelta(String text) {
                        shown.append(text);
                        String now = shown.toString();
                        AndroidUtilities.runOnUIThread(() -> answer.setText(now));
                    }
                });
            } catch (Throwable t) {
                reply = null;
            }
            final String finalReply = reply == null ? null : AiClient.clean(reply).replace("*", "").replace("#", "").trim();
            AndroidUtilities.runOnUIThread(() -> {
                if (!alive) return;
                if (finalReply == null || finalReply.isEmpty()) {
                    busy = false;
                    status.setText(cancel.get() ? "Mikrofonni bosing va gapiring" : "AI javob bermadi. Qayta urinib ko‘ring");
                    return;
                }
                try {
                    history.put(new JSONObject().put("role", "assistant").put("content", finalReply));
                } catch (Throwable ignore) {
                }
                answer.setText(finalReply);
                speak(finalReply);
            });
        });
    }

    private void speak(String text) {
        if (tts == null || !ttsReady) {
            busy = false;
            status.setText("Mikrofonni bosing va gapiring");
            return;
        }
        status.setText("Javob berayapman… (to‘xtatish uchun bosing)");
        Locale want = lang == 1 ? new Locale("ru") : lang == 2 ? Locale.US : new Locale("uz");
        if (tts.isLanguageAvailable(want) < TextToSpeech.LANG_AVAILABLE && lang == 0) want = new Locale("tr");
        try {
            tts.setLanguage(want);
        } catch (Throwable ignore) {
        }
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {
            }

            public void onDone(String id) {
                AndroidUtilities.runOnUIThread(() -> {
                    busy = false;
                    if (alive && !cancel.get() && isLastFragment()) startListening();
                });
            }

            public void onError(String id) {
                AndroidUtilities.runOnUIThread(() -> {
                    busy = false;
                    status.setText("Mikrofonni bosing va gapiring");
                });
            }
        });
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "addon_voice");
    }

    @Override
    public void onPause() {
        super.onPause();
        if (recognizer != null) recognizer.cancel();
        listening = false;
        if (tts != null) tts.stop();
        busy = false;
    }
}
