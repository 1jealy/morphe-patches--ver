/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: automatically finds and applies Korean translations and readings without manual web browsing.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import static app.morphe.extension.shared.StringRef.str;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsLookup;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsMatcher;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsStore;
import app.morphe.extension.music.settings.preference.ThemedInput;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SheetBottomDialog;

/**
 * Automatically searches Haneum, Namuwiki, Tistory and Naver blog for the playing song's Korean
 * translation and reading, applying strong matches immediately and offering a one-tap native
 * preview for partial or clipboard matches. No WebView or manual page browsing is required.
 */
final class WebLyricsDialog {

    private static final int PREVIEW_LINES = 4;

    interface Host {
        /** Shows the imported lines in place of the ones on screen. */
        void onImported(boolean translation, boolean reading);
    }

    private final Context context;
    private final Host host;
    @Nullable
    private final Lyrics lyrics;
    @Nullable
    private final TrackInfo track;
    private final CustomDialog dialog;
    private final EditText titleInput;
    private final EditText artistInput;
    private final ProgressBar progressBar;
    private final TextView status;
    private final LinearLayout previewContainer;
    private final LinearLayout actions;
    private final Button searchButton;
    @Nullable
    private Future<?> activeSearch;
    private boolean closed;
    private int generation;

    static void show(Context context, String title, String artist, boolean pronunciation, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        new WebLyricsDialog(context, host, manager.getCurrentLyrics(), manager.getCurrentTrack())
                .open(title, artist);
    }

    private WebLyricsDialog(Context context, Host host, @Nullable Lyrics lyrics, @Nullable TrackInfo track) {
        this.context = context;
        this.host = host;
        this.lyrics = lyrics;
        this.track = track;
        dialog = new CustomDialog.Builder(context)
                .setTitle(str("morphe_music_lyrics_web_title"))
                .build();
        titleInput = ThemedInput.create(context);
        titleInput.setHint(str("morphe_music_lyrics_search_title_hint"));
        artistInput = ThemedInput.create(context);
        artistInput.setHint(str("morphe_music_lyrics_search_artist_hint"));
        progressBar = new ProgressBar(context);
        progressBar.setIndeterminate(true);
        status = CustomDialog.createSecondaryText(context, "", 14);
        previewContainer = new LinearLayout(context);
        previewContainer.setOrientation(LinearLayout.VERTICAL);
        actions = new LinearLayout(context);
        searchButton = CustomDialog.createAccentButton(context, str("morphe_music_lyrics_web_auto_retry"), null);
    }

    private void open(String title, String artist) {
        final LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        titleInput.setText(title);
        artistInput.setText(artist);
        form.addView(titleInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        final LinearLayout.LayoutParams artistParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        artistParams.topMargin = Dim.dp8;
        form.addView(artistInput, artistParams);

        final LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dim.dp(44));
        searchParams.topMargin = Dim.dp8;
        searchButton.setOnClickListener(v -> startSearch());
        form.addView(searchButton, searchParams);
        dialog.addContent(form);

        final LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        statusRow.setPadding(0, Dim.dp12, 0, Dim.dp8);
        final LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(Dim.dp24, Dim.dp24);
        spinnerParams.setMarginEnd(Dim.dp8);
        progressBar.setVisibility(View.GONE);
        statusRow.addView(progressBar, spinnerParams);
        statusRow.addView(status, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        dialog.addContent(statusRow);

        if (track != null && WebLyricsStore.exists(track)) {
            final String sourceHost = WebLyricsStore.sourceHost(track);
            if (sourceHost != null && !sourceHost.isEmpty()) {
                final TextView existing = CustomDialog.createSecondaryText(
                        context, str("morphe_music_lyrics_web_source", displaySource(sourceHost)), 13);
                existing.setPadding(0, 0, 0, Dim.dp8);
                dialog.addContent(existing);
            }
        }

        final ScrollView scroll = new ScrollView(context);
        scroll.addView(previewContainer);
        dialog.addContent(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        actions.setPadding(0, Dim.dp8, 0, 0);
        dialog.addContent(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        renderIdleActions();

        dialog.getDialog().setOnDismissListener(d -> {
            closed = true;
            generation++;
            cancelActiveSearch();
        });
        dialog.showFullHeight(true);

        if (lyrics == null || lyrics.isEmpty() || track == null) {
            status.setText(str("morphe_music_lyrics_web_no_lyrics"));
            CustomDialog.setEnabled(searchButton, false);
            return;
        }
        if (!title.trim().isEmpty()) {
            startSearch();
        } else {
            status.setText(str("morphe_music_lyrics_search_empty"));
        }
    }

    private void cancelActiveSearch() {
        if (activeSearch != null) {
            activeSearch.cancel(true);
            activeSearch = null;
        }
    }

    private void startSearch() {
        if (lyrics == null || lyrics.isEmpty() || track == null) {
            Utils.showToastShort(str("morphe_music_lyrics_web_no_lyrics"));
            return;
        }
        final String queryTitle = titleInput.getText().toString().trim();
        final String queryArtist = artistInput.getText().toString().trim();
        if (queryTitle.isEmpty()) {
            Utils.showToastShort(str("morphe_music_lyrics_search_empty"));
            return;
        }
        cancelActiveSearch();
        final int requestId = ++generation;
        previewContainer.removeAllViews();
        progressBar.setVisibility(View.VISIBLE);
        status.setText(str("morphe_music_lyrics_web_auto_searching"));
        CustomDialog.setEnabled(searchButton, false);
        renderIdleActions();
        activeSearch = WebLyricsLookup.findNow(track, lyrics, queryTitle, queryArtist, (lines, result) -> {
            if (closed || requestId != generation) {
                return;
            }
            activeSearch = null;
            progressBar.setVisibility(View.GONE);
            CustomDialog.setEnabled(searchButton, true);
            onSearchResult(lines, result);
        });
    }

    private void onSearchResult(List<String> lines, WebLyricsLookup.ManualResult result) {
        final WebLyricsMatcher.Match match = result.match();
        if (result.autoApplied() && match != null) {
            final String hostName = displaySource(hostOf(result.url()));
            Utils.showToastLong(str("morphe_music_lyrics_web_applied", match.matchedPercent(),
                    hostName, match.translationCount(), match.readingCount()));
            dialog.dismiss();
            host.onImported(match.translationCount() > 0, match.readingCount() > 0);
            return;
        }
        if (match != null && match.translationCount() + match.readingCount() > 0) {
            showPreview(lines, match, result.url(), false);
            return;
        }
        if (result.refused()) {
            status.setText(str("morphe_music_lyrics_web_refused"));
        } else if (result.failed()) {
            status.setText(str("morphe_music_lyrics_web_auto_failed"));
        } else {
            status.setText(str("morphe_music_lyrics_web_auto_empty"));
        }
        renderIdleActions();
    }

    private void importFromClipboard() {
        if (lyrics == null || lyrics.isEmpty() || track == null) {
            Utils.showToastShort(str("morphe_music_lyrics_web_no_lyrics"));
            return;
        }
        final ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        final ClipData clip = manager == null ? null : manager.getPrimaryClip();
        final CharSequence text = clip == null || clip.getItemCount() == 0
                ? null : clip.getItemAt(0).coerceToText(context);
        final String raw = text == null ? "" : text.toString().trim();
        if (raw.isEmpty()) {
            Utils.showToastShort(str("morphe_music_lyrics_web_clipboard_empty"));
            return;
        }
        cancelActiveSearch();
        final int requestId = ++generation;
        progressBar.setVisibility(View.VISIBLE);
        status.setText(str("morphe_music_lyrics_web_auto_searching"));
        previewContainer.removeAllViews();
        Utils.runOnBackgroundThread(() -> {
            final List<String> lines = new ArrayList<>(lyrics.lines().size());
            for (LyricsLine line : lyrics.lines()) {
                lines.add(line.text() == null ? "" : line.text());
            }
            final KuromojiTokenizer tokenizer = HangulReadings.isJapanese(lyrics) ? KuromojiDictStore.tokenizer() : null;
            final List<String> sounds = new ArrayList<>(lines.size());
            for (String line : lines) {
                sounds.add(tokenizer == null ? "" : JapaneseWordAnalyzer.lineHangul(line, tokenizer));
            }
            final String language = LyricsAvailability.translationLanguage();
            WebLyricsMatcher.Match match = WebLyricsMatcher.match(lines, sounds, raw, language, false);
            if (match.translationCount() + match.readingCount() == 0) {
                match = WebLyricsMatcher.match(lines, sounds, raw, language, true);
            }
            final WebLyricsMatcher.Match found = match;
            Utils.runOnMainThread(() -> {
                if (closed || requestId != generation) {
                    return;
                }
                progressBar.setVisibility(View.GONE);
                if (found.translationCount() + found.readingCount() == 0) {
                    status.setText(str("morphe_music_lyrics_web_nothing_found"));
                    renderIdleActions();
                    return;
                }
                showPreview(lines, found, "clipboard", true);
            });
        });
    }

    private void showPreview(List<String> lines, WebLyricsMatcher.Match match, String url, boolean fromClipboard) {
        final String hostName = displaySource(fromClipboard ? "clipboard" : hostOf(url));
        status.setText(str("morphe_music_lyrics_web_found",
                match.lineCount(), match.translationCount(), match.readingCount())
                + "\n" + str("morphe_music_lyrics_web_matched", match.matchedPercent())
                + " · " + str("morphe_music_lyrics_web_source", hostName));
        previewContainer.removeAllViews();
        int shown = 0;
        for (int i = 0; i < lines.size() && shown < PREVIEW_LINES; i++) {
            final String reading = match.readings().get(i);
            final String translation = match.translations().get(i);
            if (reading.isEmpty() && translation.isEmpty()) {
                continue;
            }
            if (shown > 0) {
                previewContainer.addView(SheetBottomDialog.createDivider(context));
            }
            final TextView orig = CustomDialog.createBoldText(context, lines.get(i).trim(), 15);
            orig.setPadding(0, Dim.dp8, 0, 0);
            previewContainer.addView(orig);
            if (!reading.isEmpty()) {
                previewContainer.addView(CustomDialog.createText(context, reading, 14));
            }
            if (!translation.isEmpty()) {
                previewContainer.addView(CustomDialog.createSecondaryText(context, translation, 14));
            }
            shown++;
        }
        actions.removeAllViews();
        if (track != null && WebLyricsStore.exists(track)) {
            addDeleteButton(actions);
        }
        addButton(actions, str("morphe_music_lyrics_web_close"), dialog::dismiss);
        final Button apply = CustomDialog.createAccentButton(context, str("morphe_music_lyrics_web_apply"), null);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Dim.dp(44), 2);
        params.setMarginStart(Dim.dp8);
        actions.addView(apply, params);
        apply.setOnClickListener(v -> apply(lines, match, url));
    }

    private void renderIdleActions() {
        actions.removeAllViews();
        if (track != null && WebLyricsStore.exists(track)) {
            addDeleteButton(actions);
        }
        addButton(actions, str("morphe_music_lyrics_web_clipboard"), this::importFromClipboard);
        addButton(actions, str("morphe_music_lyrics_web_close"), dialog::dismiss);
    }

    private void addDeleteButton(LinearLayout row) {
        addButton(row, str("morphe_music_lyrics_web_delete"), () -> {
            if (track == null) {
                return;
            }
            WebLyricsStore.delete(track);
            host.onImported(true, true);
            Utils.showToastShort(str("morphe_music_lyrics_web_deleted"));
            dialog.dismiss();
        });
    }

    private boolean apply(List<String> lines, WebLyricsMatcher.Match match, String url) {
        if (track == null || !WebLyricsStore.save(track, lines, match, LyricsAvailability.translationLanguage(), url)) {
            Utils.showToastShort(str("morphe_music_lyrics_web_save_failed"));
            return false;
        }
        dialog.dismiss();
        host.onImported(match.translationCount() > 0, match.readingCount() > 0);
        return true;
    }

    private static String hostOf(String url) {
        if ("clipboard".equals(url)) {
            return url;
        }
        try {
            final String host = URI.create(url).getHost();
            return host == null ? "" : host;
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    static String displaySource(String host) {
        return switch (host) {
            case "clipboard" -> str("morphe_music_lyrics_web_clipboard_source");
            case "haneum.site" -> str("morphe_music_lyrics_web_haneum");
            case "namu.wiki" -> str("morphe_music_lyrics_web_namuwiki");
            default -> host;
        };
    }

    private void addButton(LinearLayout row, String label, Runnable action) {
        final View button = CustomDialog.createButton(context, label, action);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Dim.dp(44), 1);
        if (row.getChildCount() > 0) {
            params.setMarginStart(Dim.dp8);
        }
        row.addView(button, params);
    }
}
