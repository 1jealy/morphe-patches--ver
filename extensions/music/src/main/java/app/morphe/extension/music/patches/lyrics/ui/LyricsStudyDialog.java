/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.derive.ProcessingProviders;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.StudyWord;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer.WordType;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.romanizers.RomanizationDictionary;
import app.morphe.extension.music.patches.lyrics.romanizers.ScriptDetector;
import app.morphe.extension.music.patches.lyrics.study.JapaneseSpeaker;
import app.morphe.extension.music.patches.lyrics.study.LyricsWebSearch;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore;
import app.morphe.extension.music.patches.lyrics.study.VocabularyStore.SavedWord;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.translation.TextTranslator;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog.SlideDialog;

/** Goes through the lyrics a line at a time: reading, translation, and the words of the line. */
final class LyricsStudyDialog {

    /** What the dialog needs from the lyrics panel. */
    interface Host {
        int currentLineIndex();

        @Nullable
        String translationAt(LyricsLine line, int index);

        void playLine(LyricsLine line, int index);

        void searchWeb();
    }

    /** One line, ready to be shown. The meanings are null until they are fetched. */
    private record Study(List<StudyWord> words, List<String> baseReadings) {
    }

    private final Context context;
    private final Host host;
    private final Lyrics lyrics;
    private final String song;
    private final List<Integer> lineIndices = new ArrayList<>();
    private final JapaneseSpeaker speaker;
    private final SlideDialog dialog;
    private final LinearLayout content;
    private final ScrollView scroll;
    private final TextView position;
    /** Index into {@link #lineIndices}. */
    private int at;
    /** Raised by every line shown, so an answer for an earlier line is dropped. */
    private int generation;

    static void show(Context context, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        final Lyrics lyrics = manager.getCurrentLyrics();
        if (lyrics == null || lyrics.isEmpty()) {
            return;
        }
        if (!HangulReadings.isJapanese(lyrics)) {
            Utils.showToastShort(str("morphe_music_lyrics_study_not_japanese"));
            return;
        }
        new LyricsStudyDialog(context, host, lyrics, manager.getCurrentTrack()).open();
    }

    private LyricsStudyDialog(Context context, Host host, Lyrics lyrics, @Nullable TrackInfo track) {
        this.context = context;
        this.host = host;
        this.lyrics = lyrics;
        song = track == null ? "" : track.title() + " - " + track.artist();
        speaker = new JapaneseSpeaker(context);

        final int current = host.currentLineIndex();
        for (int i = 0; i < lyrics.lines().size(); i++) {
            final String text = lyrics.lines().get(i).text();
            if (ScriptDetector.containsKana(text)
                    || ScriptDetector.contains(text, Character.UnicodeScript.HAN)) {
                if (i <= current) {
                    at = lineIndices.size();
                }
                lineIndices.add(i);
            }
        }

        final LinearLayout sheet = SheetBottomDialog.createMainLayout(context);
        sheet.setPadding(Dim.dp(20), 0, Dim.dp(20), Dim.dp(16));

        final LinearLayout header = row();
        header.addView(CustomDialog.createBoldText(context, str("morphe_music_lyrics_study_title"), 18), weighted());
        position = CustomDialog.createSecondaryText(context, "", 14);
        header.addView(position);
        sheet.addView(header);

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll = SheetBottomDialog.createCappedScrollView(context, 60);
        scroll.addView(content);
        sheet.addView(scroll);

        final LinearLayout actions = row();
        actions.setPadding(0, Dim.dp12, 0, 0);
        addAction(actions, str("morphe_music_lyrics_study_previous"), () -> move(-1));
        addAction(actions, str("morphe_music_lyrics_study_vocabulary"),
                () -> VocabularyDialog.show(context, speaker, this::showLine));
        addAction(actions, str("morphe_music_lyrics_study_next"), () -> move(1));
        sheet.addView(actions);

        final LinearLayout web = row();
        web.setPadding(0, Dim.dp8, 0, 0);
        addAction(web, str("morphe_music_lyrics_web_title"), this::searchWeb);
        sheet.addView(web);

        dialog = SheetBottomDialog.createSlideDialog(context, sheet);
        dialog.setOnDismissListener(d -> {
            generation++;
            speaker.shutdown();
        });
    }

    private void open() {
        showLine();
        dialog.show();
    }

    /** The imported lines are shown in the lyrics, so the study dialog makes room for them. */
    private void searchWeb() {
        dialog.dismissImmediately();
        host.searchWeb();
    }

    private void move(int by) {
        final int target = at + by;
        if (target < 0 || target >= lineIndices.size()) {
            return;
        }
        at = target;
        scroll.scrollTo(0, 0);
        showLine();
    }

    private void showLine() {
        final int requested = ++generation;
        final int index = lineIndices.get(at);
        final LyricsLine line = lyrics.lines().get(index);
        final String text = line.text().trim();
        position.setText((at + 1) + " / " + lineIndices.size());

        content.removeAllViews();
        final TextView original = CustomDialog.createBoldText(context, text, 22);
        original.setTextIsSelectable(true);
        original.setPadding(0, Dim.dp12, 0, 0);
        content.addView(original);
        final TextView reading = addLine("", 15, true);
        final TextView hangul = addLine("", 17, false);
        final String known = host.translationAt(line, index);
        final TextView translation = addLine(known != null ? known
                : str("morphe_music_lyrics_study_loading"), 15, true);

        final LinearLayout listen = row();
        listen.setPadding(0, Dim.dp12, 0, Dim.dp8);
        addAction(listen, str("morphe_music_lyrics_study_speak"), () -> speaker.speak(text));
        if (lyrics.synced()) {
            addAction(listen, str("morphe_music_lyrics_study_play_line"), () -> host.playLine(line, index));
        }
        content.addView(listen);

        final LinearLayout wordList = new LinearLayout(context);
        wordList.setOrientation(LinearLayout.VERTICAL);
        content.addView(wordList);

        Utils.runOnBackgroundThread(() -> {
            // Opening the dictionary for the first time reads it from storage.
            final KuromojiTokenizer tokenizer = KuromojiDictStore.tokenizer();
            final Study study = tokenizer == null ? null : study(text, tokenizer);
            Utils.runOnMainThread(() -> {
                if (requested != generation) {
                    return;
                }
                if (study == null) {
                    reading.setVisibility(View.GONE);
                    hangul.setVisibility(View.GONE);
                    addDictionaryDownload(wordList, requested);
                    return;
                }
                reading.setText(JapaneseWordAnalyzer.lineReading(study.words()));
                hangul.setText(joinHangul(study.words()));
                addWords(wordList, study, null);
            });
            fetchMeanings(requested, text, known, study, translation, wordList);
        });
    }

    private static Study study(String text, KuromojiTokenizer tokenizer) {
        final List<StudyWord> words = JapaneseWordAnalyzer.analyze(text, tokenizer);
        final List<String> baseReadings = new ArrayList<>(words.size());
        for (StudyWord word : words) {
            baseReadings.add(JapaneseWordAnalyzer.readingOf(word.base(), tokenizer));
        }
        return new Study(words, baseReadings);
    }

    /** Asks for the line and its words in one request. */
    private void fetchMeanings(int requested, String text, @Nullable String knownTranslation,
                               @Nullable Study study, TextView translation, LinearLayout wordList) {
        final List<String> texts = new ArrayList<>();
        if (knownTranslation == null) {
            texts.add(text);
        }
        final int firstWord = texts.size();
        if (study != null) {
            for (StudyWord word : study.words()) {
                texts.add(word.base());
            }
        }
        if (texts.isEmpty()) {
            return;
        }
        List<TextTranslator.Translation> answers = null;
        try {
            answers = TextTranslator.translateTexts(texts, LyricsAvailability.translationLanguage());
        } catch (Exception ex) {
            Logger.printInfo(() -> "Could not translate the words of a line", ex);
        }
        final List<TextTranslator.Translation> found =
                answers != null && answers.size() == texts.size() ? answers : null;
        Utils.runOnMainThread(() -> {
            if (requested != generation) {
                return;
            }
            if (knownTranslation == null) {
                translation.setText(found != null ? found.get(0).text()
                        : str("morphe_music_lyrics_study_no_translation"));
            }
            if (found != null && study != null) {
                final List<String> meanings = new ArrayList<>();
                for (int i = firstWord; i < found.size(); i++) {
                    meanings.add(found.get(i).text());
                }
                addWords(wordList, study, meanings);
            }
        });
    }

    private void addWords(LinearLayout list, Study study, @Nullable List<String> meanings) {
        list.removeAllViews();
        for (int i = 0; i < study.words().size(); i++) {
            final StudyWord word = study.words().get(i);
            // A machine translation of a lone particle is noise, so only its name is shown.
            final boolean grammar = word.type() == WordType.PARTICLE || word.type() == WordType.AUXILIARY;
            final String meaning = meanings == null || grammar ? "" : meanings.get(i);
            list.addView(SheetBottomDialog.createDivider(context));
            list.addView(createWordRow(word, study.baseReadings().get(i), meaning, grammar));
        }
    }

    private View createWordRow(StudyWord word, String baseReading, String meaning, boolean grammar) {
        final LinearLayout row = row();
        row.setMinimumHeight(Dim.dp(56));
        row.setPadding(0, Dim.dp8, 0, Dim.dp8);

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(CustomDialog.createBoldText(context, word.reading().isEmpty()
                || word.reading().equals(word.surface())
                ? word.surface() + "  " + word.hangul()
                : word.surface() + "  " + word.reading() + "  " + word.hangul(), 16));
        final StringBuilder detail = new StringBuilder(typeName(word.type()));
        if (!word.base().equals(word.surface())) {
            detail.append(" · ").append(str("morphe_music_lyrics_study_base_form", word.base()));
        }
        if (!meaning.isEmpty()) {
            detail.append(" · ").append(meaning);
        }
        texts.addView(CustomDialog.createSecondaryText(context, detail, 14));
        texts.setBackgroundResource(ThemeUtils.getThemeResourceId(
                context, android.R.attr.selectableItemBackground));
        texts.setOnClickListener(v -> Utils.openLink(LyricsWebSearch.dictionaryUrl(word.base())));
        row.addView(texts, weighted());

        addAction(row, str("morphe_music_lyrics_study_speak_word"), () -> speaker.speak(word.surface()), false);
        if (!grammar) {
            final Button save = addAction(row, "", null, false);
            save.setText(str(saveLabel(word.base())));
            save.setOnClickListener(v -> {
                if (VocabularyStore.contains(word.base())) {
                    VocabularyStore.remove(word.base());
                } else if (!VocabularyStore.add(new SavedWord(word.base(), baseReading, meaning, song))) {
                    Utils.showToastShort(str("morphe_music_lyrics_vocabulary_full"));
                }
                save.setText(str(saveLabel(word.base())));
            });
        }
        return row;
    }

    private static String saveLabel(String word) {
        return VocabularyStore.contains(word)
                ? "morphe_music_lyrics_study_saved" : "morphe_music_lyrics_study_save";
    }

    private static String typeName(WordType type) {
        return switch (type) {
            case NOUN -> str("morphe_music_lyrics_study_type_noun");
            case PRONOUN -> str("morphe_music_lyrics_study_type_pronoun");
            case VERB -> str("morphe_music_lyrics_study_type_verb");
            case ADJECTIVE -> str("morphe_music_lyrics_study_type_adjective");
            case NA_ADJECTIVE -> str("morphe_music_lyrics_study_type_na_adjective");
            case ADVERB -> str("morphe_music_lyrics_study_type_adverb");
            case PARTICLE -> str("morphe_music_lyrics_study_type_particle");
            case AUXILIARY -> str("morphe_music_lyrics_study_type_auxiliary");
            case OTHER -> str("morphe_music_lyrics_study_type_other");
        };
    }

    private static String joinHangul(List<StudyWord> words) {
        final StringBuilder out = new StringBuilder();
        for (StudyWord word : words) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(word.hangul().isEmpty() ? word.surface() : word.hangul());
        }
        return out.toString();
    }

    /** Offered here because the words of a line cannot be told apart without the dictionary. */
    private void addDictionaryDownload(LinearLayout list, int requested) {
        list.addView(CustomDialog.createEmptyText(context, str("morphe_music_lyrics_study_dictionary_needed")));
        final Button download = CustomDialog.createAccentButton(
                context, str("morphe_music_lyrics_study_dictionary_download"), null);
        list.addView(download, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dim.dp(48)));
        download.setOnClickListener(v -> {
            CustomDialog.setEnabled(download, false);
            KuromojiDictStore.ensure(new RomanizationDictionary.Listener() {
                @Override
                public void onDownload(String fileName, int percent) {
                    showProgress(percent);
                }

                @Override
                public void onBuilding(int percent) {
                    showProgress(percent);
                }

                @Override
                public void onReady(int entries) {
                    Utils.runOnMainThread(() -> {
                        enableLocalReadings();
                        if (requested == generation) {
                            showLine();
                        }
                    });
                }

                @Override
                public void onFailed() {
                    Utils.runOnMainThread(() -> {
                        CustomDialog.setEnabled(download, true);
                        download.setText(str("morphe_music_lyrics_study_dictionary_download"));
                        Utils.showToastShort(str("morphe_music_lyrics_study_dictionary_failed"));
                    });
                }

                private void showProgress(int percent) {
                    Utils.runOnMainThread(() -> download.setText(
                            str("morphe_music_lyrics_study_dictionary_progress", Math.max(0, percent))));
                }
            });
        });
    }

    /**
     * Puts the dictionary first among the providers that read the lyrics themselves, since it
     * knows kanji readings offline. Readings that came with the lyrics still go before it.
     */
    private static void enableLocalReadings() {
        final List<String> order = new ArrayList<>();
        for (ProcessingProviders.ProviderEntry entry : ProcessingProviders.parseOrder(
                Settings.LYRICS_ROMANIZATION_PROVIDERS.get(), ProcessingProviders.ROMANIZATION_ORDER)) {
            if (!ProcessingProviders.LOCAL.equals(entry.id())) {
                order.add(entry.enabled() ? entry.id() : "-" + entry.id());
            }
        }
        final int embedded = order.indexOf(ProcessingProviders.EMBEDDED);
        order.add(embedded + 1, ProcessingProviders.LOCAL);
        Settings.LYRICS_ROMANIZATION_PROVIDERS.save(String.join(",", order));
    }

    private TextView addLine(String text, float sizeSp, boolean secondary) {
        final TextView view = secondary
                ? CustomDialog.createSecondaryText(context, text, sizeSp)
                : CustomDialog.createText(context, text, sizeSp);
        view.setPadding(0, Dim.dp4, 0, 0);
        content.addView(view);
        return view;
    }

    private void addAction(LinearLayout row, String label, Runnable action) {
        addAction(row, label, action, true);
    }

    private Button addAction(LinearLayout row, String label, @Nullable Runnable action, boolean stretch) {
        final Button button = LyricsViewSupport.pillButton(context, label,
                ThemeUtils.getCancelOrNeutralButtonTextColor(),
                ThemeUtils.getCancelOrNeutralButtonBackgroundColor(),
                action != null ? action : () -> { });
        button.setPaddingRelative(Dim.dp12, 0, Dim.dp12, 0);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                stretch ? 0 : LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp(44), stretch ? 1 : 0);
        if (row.getChildCount() > 0) {
            params.setMarginStart(Dim.dp8);
        }
        row.addView(button, params);
        return button;
    }

    private LinearLayout row() {
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }
}
