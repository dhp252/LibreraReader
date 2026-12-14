package com.foobnix.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.canvas.HelpTip;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
    private CheckBox useBatch;
    private CheckBox show;
    private CheckBox bars;
    private CheckBox sentences;
    private CheckBox xrayStyle;
    private CheckBox updatedMarks;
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
        useBatch = view.findViewById(R.id.aiUseBatch);
        show = view.findViewById(R.id.aiShow);
        bars = view.findViewById(R.id.aiBars);
        sentences = view.findViewById(R.id.aiSentences);
        xrayStyle = view.findViewById(R.id.aiXrayStyle);
        updatedMarks = view.findViewById(R.id.aiUpdatedMarks);
        // not per provider: set once here
        xrayStyle.setChecked(com.foobnix.assist.xray.XrayStyle.shown());
        updatedMarks.setChecked(com.foobnix.assist.AssistSwitch.UPDATED_MARKS.isOn());
        // the layers only mean something while the highlights are shown
        show.setOnCheckedChangeListener((b, checked) -> layersEnabled(checked));
        if (!CanvasLook.isOn()) {
            TxtUtils.underlineTextView(view.findViewById(R.id.aiColors));
        }
        view.findViewById(R.id.aiColors).setOnClickListener(v -> AiLegend.show(activity));
        result = view.findViewById(R.id.aiTestResult);
        final CheckBox showKey = view.findViewById(R.id.aiShowKey);
        showKey.setOnCheckedChangeListener((b, checked) -> {
            key.setInputType(InputType.TYPE_CLASS_TEXT | (checked
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            key.setSelection(key.length());
        });

        settings = AiSettings.load(activity);
        // an AI row that found nothing set up opened this: say why, before the reader wonders
        view.findViewById(R.id.aiNotSetUp).setVisibility(settings.isReady() ? View.GONE : View.VISIBLE);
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
                other.useBatch = settings.useBatch;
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
                if (xrayStyle.isChecked() != com.foobnix.assist.xray.XrayStyle.shown()) {
                    com.foobnix.assist.xray.XrayStyle.setShown(activity, xrayStyle.isChecked());
                }
                if (updatedMarks.isChecked() != com.foobnix.assist.AssistSwitch.UPDATED_MARKS.isOn()) {
                    com.foobnix.assist.AssistSwitch.UPDATED_MARKS.set(updatedMarks.isChecked());
                    com.foobnix.model.AppProfile.save(activity);
                    org.greenrobot.eventbus.EventBus.getDefault().post(new MessageAiHighlights());
                }
                dialog.dismiss();
                if (onSaved != null) {
                    onSaved.run();
                }
            });
        });
        dialog.show();
        canvas(dialog, view);
        // every book's AI results, here and on the server (DHP 2026-12-14); it asks first
        final TextView clearAll = view.findViewById(R.id.aiClearAll);
        clearAll.setTextColor(CanvasLook.danger());
        clearAll.setOnClickListener(v -> ClearAi.askAll(activity, null));
        help();
    }

    /** A "?" beside each setting whose name alone does not say what it does (after canvas()). */
    private void help() {
        HelpTip.add(show, R.string.help_ai_show);
        HelpTip.add(bars, R.string.help_ai_bars);
        HelpTip.add(sentences, R.string.help_ai_sentences);
        HelpTip.add(xrayStyle, R.string.help_ai_xray);
        HelpTip.add(updatedMarks, R.string.help_ai_updated);
        HelpTip.add(language, activity.getString(R.string.ai_language), R.string.help_ai_language);
        HelpTip.add(masterPrompt, activity.getString(R.string.ai_master_prompt), R.string.help_ai_master_prompt);
        HelpTip.add(maxChars, activity.getString(R.string.ai_max_chars), R.string.help_ai_max_chars);
        HelpTip.add(mapFromIdeas, R.string.help_ai_map_from_ideas);
        HelpTip.add(useBatch, R.string.ai_batch_setting_info);
    }

    /**
     * The canvas look ({@link CanvasLook}; nothing when it is off): the dialog as CanvasDialogs
     * draws it (title, buttons, fields as wells), section heads and field names as mono labels,
     * boxes and radios in accent, and every row on the title's left edge.
     */
    private void canvas(AlertDialog dialog, View view) {
        if (!CanvasLook.isOn()) {
            return;
        }
        try {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(dialog);
            final LinearLayout list = view.findViewById(R.id.aiList);
            // the rows start where the title does
            int edge = CanvasLook.dp(24);
            final TypedValue v = new TypedValue();
            if (dialog.getContext().getTheme().resolveAttribute(android.R.attr.dialogPreferredPadding, v, true)) {
                edge = TypedValue.complexToDimensionPixelSize(v.data, activity.getResources().getDisplayMetrics());
            }
            list.setPadding(edge, CanvasLook.dp(4), edge, CanvasLook.dp(8));

            final List<View> rows = new ArrayList<>();
            for (int i = 0; i < list.getChildCount(); i++) {
                rows.add(list.getChildAt(i));
            }
            View before = null;
            for (View row : rows) {
                if (row instanceof RadioGroup) {
                    insertLabel(list, row, activity.getString(R.string.wp_aimenu_provider), true);
                    final RadioGroup group = (RadioGroup) row;
                    for (int k = 0; k < group.getChildCount(); k++) {
                        if (group.getChildAt(k) instanceof CompoundButton) {
                            box((CompoundButton) group.getChildAt(k));
                        }
                    }
                } else if (row instanceof CompoundButton) {
                    box((CompoundButton) row);
                } else if (row instanceof EditText) {
                    final boolean named = before instanceof TextView && !(before instanceof EditText)
                            && !(before instanceof CompoundButton) && before.getId() == View.NO_ID;
                    if (!named) {
                        // a hint goes once the field is filled: its name stays above it
                        // the key's hint says "optional" for some providers: its name does not change
                        insertLabel(list, row, row.getId() == R.id.aiKey ? activity.getString(R.string.ai_key)
                                : ((EditText) row).getHint(), false);
                    }
                } else if (row.getId() == R.id.aiColors || row.getId() == R.id.aiClearAll) {
                    // a link; the clear's colour is set after (danger)
                    final TextView link = (TextView) row;
                    CanvasParts.text(link, CanvasLook.TEXT_BODY, 500);
                    link.setTextColor(CanvasLook.accent());
                    link.setPaintFlags(link.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
                    link.setMinHeight(CanvasLook.target());
                    link.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    link.setPadding(0, 0, CanvasLook.dp(8), 0);
                    link.setBackground(CanvasParts.ripple(null));
                } else if (row.getId() == R.id.aiNotSetUp) {
                    CanvasParts.text((TextView) row, CanvasLook.TEXT_BODY, 400);
                    ((TextView) row).setTextColor(CanvasLook.ink());
                    ((TextView) row).setLineSpacing(0, 1.25f);
                    row.setPadding(0, CanvasLook.dp(4), 0, CanvasLook.dp(6));
                } else if (row.getId() == R.id.aiTestResult) {
                    CanvasParts.text((TextView) row, CanvasLook.TEXT_SMALL + 1, 400);
                    ((TextView) row).setTextColor(CanvasLook.ink2());
                    row.setPadding(0, CanvasLook.dp(8), 0, 0);
                } else if (row instanceof TextView) {
                    // the Highlights head and the request size's name
                    CanvasParts.label((TextView) row, false);
                    row.setPadding(0, CanvasLook.dp(14), 0, CanvasLook.dp(2));
                } else if (!(row instanceof ViewGroup)) {
                    // the line between the highlights and the connection
                    row.setBackgroundColor(CanvasLook.line());
                    final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
                    lp.topMargin = CanvasLook.dp(8);
                    lp.bottomMargin = CanvasLook.dp(4);
                    row.setLayoutParams(lp);
                }
                before = row;
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** A check box or radio: Instrument Sans in ink, the mark in accent, a full touch target. */
    private static void box(CompoundButton b) {
        CanvasParts.text(b, CanvasLook.TEXT_BODY, 500);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{CanvasLook.muted(), CanvasLook.ink()}));
        b.setButtonTintList(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{CanvasLook.lineStrong(), CanvasLook.accent()}));
        b.setMinHeight(CanvasLook.target());
        b.setPadding(CanvasLook.dp(8), 0, 0, 0);
        if (b.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            // the button's own inset puts the box a little in from the edge: pull it back
            final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) b.getLayoutParams();
            lp.leftMargin = lp.leftMargin - CanvasLook.dp(6);
            b.setLayoutParams(lp);
        }
    }

    /** A mono label naming {@code row}, put above it. */
    private void insertLabel(LinearLayout list, View row, CharSequence text, boolean head) {
        if (text == null || text.length() == 0) {
            return;
        }
        final TextView label = new TextView(activity);
        label.setText(text);
        CanvasParts.label(label, false);
        label.setPadding(0, CanvasLook.dp(head ? 14 : 10), 0, CanvasLook.dp(2));
        list.addView(label, list.indexOfChild(row));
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
        useBatch.setChecked(settings.useBatch);
        show.setChecked(settings.highlightsVisible);
        bars.setChecked(settings.barsVisible);
        sentences.setChecked(settings.sentencesVisible);
        layersEnabled(settings.highlightsVisible);
        result.setVisibility(View.GONE);
    }

    private void layersEnabled(boolean on) {
        bars.setEnabled(on);
        sentences.setEnabled(on);
        xrayStyle.setEnabled(on);
    }

    /** The fields into {@link #settings}. */
    private void capture() {
        settings.url = url.getText().toString().trim();
        settings.apiKey = key.getText().toString().trim();
        settings.model = model.getText().toString().trim();
        settings.answerLanguage = language.getText().toString().trim();
        settings.masterPrompt = masterPrompt.getText().toString().trim();
        settings.mapFromIdeas = mapFromIdeas.isChecked();
        settings.useBatch = useBatch.isChecked();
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
