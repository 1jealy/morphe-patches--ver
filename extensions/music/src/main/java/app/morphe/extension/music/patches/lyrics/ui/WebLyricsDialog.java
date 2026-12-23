/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: imports translations and readings from web pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import static app.morphe.extension.shared.StringRef.str;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.LyricsAvailability;
import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.music.patches.lyrics.romanizers.JapaneseWordAnalyzer;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiDictStore;
import app.morphe.extension.music.patches.lyrics.romanizers.KuromojiTokenizer;
import app.morphe.extension.music.patches.lyrics.study.LyricsWebSearch;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsMatcher;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsStore;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/**
 * A web search for the translation and the reading of the playing song. The user picks and opens
 * the page, and its lines are only taken over when the user asks for it.
 */
final class WebLyricsDialog {

    /** Text beyond this is not lyrics. Checked on the page, so it is never copied out of it. */
    private static final int MAX_PAGE_CHARS = 400_000;
    private static final int PREVIEW_LINES = 4;

    /** Gives the marked text, or all the text of the page and the frames it can read. */
    private static final String READ_PAGE = "(function(){"
            + "function text(d){var s='';try{s=d.body?d.body.innerText:'';"
            + "var f=d.querySelectorAll('iframe,frame');for(var i=0;i<f.length;i++){"
            + "try{if(f[i].contentDocument)s+='\\n'+text(f[i].contentDocument);}catch(e){}}}catch(e){}return s;}"
            + "var m=String(window.getSelection()||'').trim();"
            + "return JSON.stringify({marked:m,all:text(document).slice(0," + MAX_PAGE_CHARS + ")});})()";

    interface Host {
        /** Shows the imported lines in place of the ones on screen. */
        void onImported(boolean translation, boolean reading);
    }

    private final Context context;
    private final Host host;
    private final Lyrics lyrics;
    private final TrackInfo track;
    private final CustomDialog dialog;
    private final WebView webView;

    static void show(Context context, String title, String artist, boolean pronunciation, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        final String url = pronunciation
                ? LyricsWebSearch.pronunciationUrl(title, artist) : LyricsWebSearch.translationUrl(title, artist);
        final Lyrics lyrics = manager.getCurrentLyrics();
        final TrackInfo track = manager.getCurrentTrack();
        final WebView webView;
        try {
            webView = new WebView(context);
        } catch (Exception ex) {
            // The WebView package is missing, disabled or being updated.
            Logger.printInfo(() -> "Could not open the search in the app", ex);
            Utils.openLink(url);
            return;
        }
        new WebLyricsDialog(context, host, lyrics, track, webView).open(url, title, artist, pronunciation);
    }

    private WebLyricsDialog(Context context, Host host, Lyrics lyrics, TrackInfo track, WebView webView) {
        this.context = context;
        this.host = host;
        this.lyrics = lyrics;
        this.track = track;
        this.webView = webView;
        dialog = new CustomDialog.Builder(context)
                .setTitle(str("morphe_music_lyrics_web_title"))
                .build();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void open(String url, String title, String artist, boolean pronunciation) {
        final WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Links that would open other apps do nothing.
                final String scheme = request.getUrl().getScheme();
                return !"https".equals(scheme) && !"http".equals(scheme);
            }
        });

        final LinearLayout searches = new LinearLayout(context);
        addButton(searches, str("morphe_music_lyrics_web_translation"),
                () -> webView.loadUrl(LyricsWebSearch.translationUrl(title, artist)));
        addButton(searches, str("morphe_music_lyrics_web_pronunciation"),
                () -> webView.loadUrl(LyricsWebSearch.pronunciationUrl(title, artist)));
        addButton(searches, str("morphe_music_lyrics_web_google"), () -> webView.loadUrl(pronunciation
                ? LyricsWebSearch.googlePronunciationUrl(title, artist)
                : LyricsWebSearch.googleTranslationUrl(title, artist)));
        dialog.addContent(searches);

        final LinearLayout.LayoutParams webViewParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        webViewParams.topMargin = Dim.dp8;
        webViewParams.bottomMargin = Dim.dp8;
        dialog.addContent(webView, webViewParams);

        final TextView hint = CustomDialog.createSecondaryText(context, str("morphe_music_lyrics_web_hint"), 13);
        dialog.addContent(hint);
        final LinearLayout actions = new LinearLayout(context);
        actions.setPadding(0, Dim.dp8, 0, 0);
        if (track != null && WebLyricsStore.exists(track)) {
            addButton(actions, str("morphe_music_lyrics_web_delete"), () -> {
                WebLyricsStore.delete(track);
                host.onImported(true, true);
                Utils.showToastShort(str("morphe_music_lyrics_web_deleted"));
                dialog.dismiss();
            });
        }
        addButton(actions, str("morphe_music_lyrics_web_close"), dialog::dismiss);
        final Button take = CustomDialog.createAccentButton(context, str("morphe_music_lyrics_web_import"), null);
        final LinearLayout.LayoutParams takeParams = new LinearLayout.LayoutParams(0, Dim.dp(44), 2);
        takeParams.setMarginStart(Dim.dp8);
        actions.addView(take, takeParams);
        take.setOnClickListener(v -> readPage());
        dialog.addContent(actions);

        dialog.getDialog().setOnKeyListener((d, keyCode, event) -> {
            // Back goes to the search results before it closes the dialog.
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP && webView.canGoBack()) {
                webView.goBack();
                return true;
            }
            return false;
        });
        dialog.getDialog().setOnDismissListener(d -> {
            webView.stopLoading();
            // A WebView must not be destroyed while it calls back.
            new Handler(Looper.getMainLooper()).post(() -> {
                if (webView.getParent() instanceof ViewGroup parent) {
                    parent.removeView(webView);
                }
                webView.destroy();
            });
        });
        dialog.showFullHeight(true);
        webView.loadUrl(url);
    }

    private void readPage() {
        if (lyrics == null || lyrics.isEmpty() || track == null) {
            Utils.showToastShort(str("morphe_music_lyrics_web_no_lyrics"));
            return;
        }
        final String url = webView.getUrl() == null ? "" : webView.getUrl();
        webView.evaluateJavascript(READ_PAGE, value -> Utils.runOnBackgroundThread(() -> {
            try {
                final JSONObject page = new JSONObject(String.valueOf(new JSONTokener(value).nextValue()));
                final String marked = page.optString("marked");
                final boolean selected = !marked.isEmpty();
                final List<String> lines = new ArrayList<>();
                for (LyricsLine line : lyrics.lines()) {
                    lines.add(line.text() == null ? "" : line.text());
                }
                final WebLyricsMatcher.Match match = WebLyricsMatcher.match(lines, sounds(lines),
                        selected ? marked : page.optString("all"),
                        LyricsAvailability.translationLanguage(), selected);
                Utils.runOnMainThread(() -> preview(lines, match, url));
            } catch (Exception ex) {
                Logger.printInfo(() -> "Could not read the web page", ex);
                Utils.runOnMainThread(() -> Utils.showToastShort(str("morphe_music_lyrics_web_nothing_found")));
            }
        }));
    }

    /** How each Japanese line is said, which tells a reading on the page from a translation. */
    private List<String> sounds(List<String> lines) {
        final KuromojiTokenizer tokenizer = HangulReadings.isJapanese(lyrics) ? KuromojiDictStore.tokenizer() : null;
        final List<String> sounds = new ArrayList<>(lines.size());
        for (String line : lines) {
            sounds.add(tokenizer == null ? "" : JapaneseWordAnalyzer.lineHangul(line, tokenizer));
        }
        return sounds;
    }

    /** Nothing is saved before the user has seen that the lines belong together. */
    private void preview(List<String> lines, WebLyricsMatcher.Match match, String url) {
        if (!dialog.getDialog().isShowing()) {
            return;
        }
        final int translations = match.translationCount();
        final int readings = match.readingCount();
        if (translations == 0 && readings == 0) {
            Utils.showToastLong(str("morphe_music_lyrics_web_nothing_found"));
            return;
        }
        final StringBuilder message = new StringBuilder(str("morphe_music_lyrics_web_found",
                lines.size(), translations, readings));
        int shown = 0;
        for (int i = 0; i < lines.size() && shown < PREVIEW_LINES; i++) {
            final String reading = match.readings().get(i);
            final String translation = match.translations().get(i);
            if (reading.isEmpty() && translation.isEmpty()) {
                continue;
            }
            message.append("\n\n").append(lines.get(i).trim());
            if (!reading.isEmpty()) {
                message.append('\n').append(reading);
            }
            if (!translation.isEmpty()) {
                message.append('\n').append(translation);
            }
            shown++;
        }
        final String host = Uri.parse(url).getHost();
        if (host != null) {
            message.append("\n\n").append(str("morphe_music_lyrics_web_source", host));
        }
        new CustomDialog.Builder(context)
                .setTitle(str("morphe_music_lyrics_web_preview_title"))
                .setMessage(message)
                .setOkButton(str("morphe_music_lyrics_web_apply"), () -> apply(lines, match, url))
                .setCancelButton()
                .show();
    }

    private void apply(List<String> lines, WebLyricsMatcher.Match match, String url) {
        if (!WebLyricsStore.save(track, lines, match, LyricsAvailability.translationLanguage(), url)) {
            Utils.showToastShort(str("morphe_music_lyrics_web_save_failed"));
            return;
        }
        dialog.dismiss();
        host.onImported(match.translationCount() > 0, match.readingCount() > 0);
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
