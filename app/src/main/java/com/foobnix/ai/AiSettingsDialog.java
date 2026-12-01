package com.foobnix.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.foobnix.android.utils.TxtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;

import java.util.HashMap;
import java.util.Map;

import okhttp3.HttpUrl;

/**
 * Whether and how the AI highlights are drawn (shown at all, then bars and key sentences under it:
 * the one place for these switches; the colors' legend), then provider, server,
 * key and model, the language of summaries and the master prompt (AI highlight colors are fixed by
 * category, AiCategory).
 * Everything here stays on the device ({@link AiSettings}); Test sends a tiny request.
 */
public class AiSettingsDialog {


    private final Activity activity;
    private final Runnable onSaved;
    private final Map<String, AiSettings> edited = new HashMap<>();
    private AiSettings settings;

    private RadioGroup provider;
    private EditText url;
    private EditText key;
    private EditText model;
    private EditText language;
    private EditText masterPrompt;
    private EditText maxChars;
    private CheckBox mapFromIdeas;
    private CheckBox show;
    private CheckBox bars;
    private CheckBox sentences;
    private TextView result;

    private AiSettingsDialog(Activity activity, Runnable onSaved) {
        this.activity = activity;
        this.onSaved = onSaved;
    }

    public static void show(Activity activity, Runnable onSaved) {
        new AiSettingsDialog(activity, onSaved).open();
    }

    /** The AI section of the preferences: what is set up, and the way to these settings. */
    public static void bindPreferences(final Activity a, final View root) {
        final View header = root.findViewById(R.id.aiHeader);
        if (header == null) {
            return;
        }
        TintUtil.setSectionFillColor(header, TintUtil.color);
        root.findViewById(R.id.aiPrefSettings).setOnClickListener(v -> show(a, () -> updatePreferences(a, root)));
        updatePreferences(a, root);
    }

    private static void updatePreferences(Activity a, View root) {
        final TextView status = root.findViewById(R.id.aiPrefStatus);
        final AiSettings s = AiSettings.load(a);
        status.setText(s.isReady()
                ? a.getString(s.isClaude() ? R.string.ai_provider_claude : R.string.ai_provider_openai) + " · " + s.model
                : a.getString(R.string.webdav_not_set_up));
    }

    private void open() {
        final View view = LayoutInflater.from(activity).inflate(R.layout.dialog_ai_settings, null, false);
        provider = view.findViewById(R.id.aiProvider);
        url = view.findViewById(R.id.aiUrl);
        key = view.findViewById(R.id.aiKey);
        model = view.findViewById(R.id.aiModel);
        language = view.findViewById(R.id.aiLanguage);
        masterPrompt = view.findViewById(R.id.aiMasterPrompt);
        maxChars = view.findViewById(R.id.aiMaxChars);
        mapFromIdeas = view.findViewById(R.id.aiMapFromIdeas);
        show = view.findViewById(R.id.aiShow);
        bars = view.findViewById(R.id.aiBars);
        sentences = view.findViewById(R.id.aiSentences);
        // the layers only mean something while the highlights are shown
        show.setOnCheckedChangeListener((b, checked) -> layersEnabled(checked));
        TxtUtils.underlineTextView(view.findViewById(R.id.aiColors));
        view.findViewById(R.id.aiColors).setOnClickListener(v -> AiLegend.show(activity));
        result = view.findViewById(R.id.aiTestResult);
        final CheckBox showKey = view.findViewById(R.id.aiShowKey);
        showKey.setOnCheckedChangeListener((b, checked) -> {
            key.setInputType(InputType.TYPE_CLASS_TEXT | (checked
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            key.setSelection(key.length());
        });

        settings = AiSettings.load(activity);
        fill();
        provider.check(settings.isClaude() ? R.id.aiClaude : R.id.aiOpenAi);
        provider.setOnCheckedChangeListener((group, checkedId) -> {
            // each provider keeps its own server, key and model, also what was typed for it here
            final String chosen = checkedId == R.id.aiClaude ? AiSettings.CLAUDE : AiSettings.OPENAI;
            if (!chosen.equals(settings.provider)) {
                capture();
                edited.put(settings.provider, settings);
                final AiSettings other = edited.containsKey(chosen) ? edited.get(chosen) : AiSettings.load(activity, chosen);
                other.answerLanguage = settings.answerLanguage;
                other.masterPrompt = settings.masterPrompt;
                other.highlightsVisible = settings.highlightsVisible;
                other.barsVisible = settings.barsVisible;
                other.sentencesVisible = settings.sentencesVisible;
                other.mapFromIdeas = settings.mapFromIdeas;
                settings = other;
                fill();
            }
        });

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.ai_settings)
                .setView(view)
                .setPositiveButton(R.string.ok, null)
                .setNeutralButton(R.string.ai_test, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> test());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!read()) {
                    return;
                }
                settings.save(activity);
                AiHighlights.get().setLayers(settings.barsVisible, settings.sentencesVisible);
                AiHighlights.get().setVisible(settings.highlightsVisible);
                dialog.dismiss();
                if (onSaved != null) {
                    onSaved.run();
                }
            });
        });
        dialog.show();
    }

    private void fill() {
        url.setText(settings.url);
        key.setText(settings.apiKey);
        key.setHint(settings.isClaude() ? R.string.ai_key : R.string.ai_key_optional);
        model.setText(settings.model);
        language.setText(settings.answerLanguage);
        masterPrompt.setText(settings.masterPrompt);
        maxChars.setText(String.valueOf(settings.maxChars));
        mapFromIdeas.setChecked(settings.mapFromIdeas);
        show.setChecked(settings.highlightsVisible);
        bars.setChecked(settings.barsVisible);
        sentences.setChecked(settings.sentencesVisible);
        layersEnabled(settings.highlightsVisible);
        result.setVisibility(View.GONE);
    }

    private void layersEnabled(boolean on) {
        bars.setEnabled(on);
        sentences.setEnabled(on);
    }

    /** The fields into {@link #settings}. */
    private void capture() {
        settings.url = url.getText().toString().trim();
        settings.apiKey = key.getText().toString().trim();
        settings.model = model.getText().toString().trim();
        settings.answerLanguage = language.getText().toString().trim();
        settings.masterPrompt = masterPrompt.getText().toString().trim();
        settings.mapFromIdeas = mapFromIdeas.isChecked();
        settings.highlightsVisible = show.isChecked();
        settings.barsVisible = bars.isChecked();
        settings.sentencesVisible = sentences.isChecked();
        try {
            settings.maxChars = Math.max(2000, Integer.parseInt(maxChars.getText().toString().trim()));
        } catch (NumberFormatException e) {
            settings.maxChars = settings.isClaude() ? AiSettings.CLAUDE_MAX_CHARS : AiSettings.OPENAI_MAX_CHARS;
        }
    }

    /** The fields into {@link #settings}; false (and a message) when the URL is no URL. */
    private boolean read() {
        capture();
        if (HttpUrl.parse(settings.url) == null) {
            result.setVisibility(View.VISIBLE);
            result.setText(activity.getString(R.string.fail) + ": " + activity.getString(R.string.ai_url));
            return false;
        }
        return true;
    }

    private void test() {
        if (!read()) {
            return;
        }
        final AiSettings testing = settings;
        result.setVisibility(View.VISIBLE);
        result.setText(R.string.please_wait);
        new Thread(() -> {
            String answer;
            try {
                answer = new AiClient(testing).complete("Reply with the single word OK.", "Hello", null).trim();
                if (answer.length() > 60) {
                    answer = answer.substring(0, 60) + "…";
                }
                answer = activity.getString(R.string.ai_test_ok, testing.model + ": " + answer);
            } catch (Exception e) {
                answer = activity.getString(R.string.fail) + ": " + (TxtUtils.isNotEmpty(e.getMessage())
                        ? e.getMessage() : e.getClass().getSimpleName());
            }
            final String text = answer;
            activity.runOnUiThread(() -> result.setText(text));
        }, "@T AI test").start();
    }
}
