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
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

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
import app.morphe.extension.music.patches.lyrics.study.StudyConnection;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsLookup;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsMatcher;
import app.morphe.extension.music.patches.lyrics.study.WebLyricsStore;
import app.morphe.extension.music.settings.Settings;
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

    /** Pages often fill in their text after they report to be loaded. */
    private static final long DETECT_DELAY_MS = 1200;

    /**
     * Gives the marked text, the text on screen, and the text of the whole page. The last one also
     * holds folded sections, which wikis put lyrics in, and leaves out the readings over kanji, which
     * would otherwise run into the lines.
     */
    private static final String READ_PAGE = "(function(){"
            + "var out=[],size=0,skip=/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|RT|RP|SVG|TEXTAREA|SELECT|BUTTON)$/i,"
            + "block=/^(P|DIV|LI|UL|OL|TR|TD|TH|TABLE|DL|DT|DD|H[1-6]|SECTION|ARTICLE|BLOCKQUOTE|DETAILS|SUMMARY|FIGURE|PRE)$/i;"
            + "function add(s){if(size<" + MAX_PAGE_CHARS + "){out.push(s);size+=s.length;}}"
            + "function walk(n){"
            + "if(n.nodeType===3){var v=n.nodeValue;"
            + "if(v.indexOf('\\n')>=0&&!/pre/.test(getComputedStyle(n.parentNode).whiteSpace))v=v.replace(/\\s+/g,' ');"
            + "add(v);return;}"
            + "if(n.nodeType!==1||skip.test(n.tagName))return;"
            + "if(n.tagName==='BR'){add('\\n');return;}"
            + "if(/^I?FRAME$/i.test(n.tagName)){try{add('\\n');walk(n.contentDocument.body);}catch(e){}return;}"
            + "var b=block.test(n.tagName);if(b)add('\\n');"
            + "for(var c=n.firstChild;c;c=c.nextSibling)walk(c);if(b)add('\\n');}"
            + "if(document.body)walk(document.body);"
            + "return JSON.stringify({marked:String(window.getSelection()||'').trim(),"
            + "shown:String(document.body&&document.body.innerText||'').slice(0," + MAX_PAGE_CHARS + "),"
            + "all:out.join('')});})()";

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
    private final TextView hint;
    /** Raised by every page, so what was found on an earlier one is not reported for it. */
    private int pageGeneration;
    private boolean pronunciation;

    static void show(Context context, String title, String artist, boolean pronunciation, Host host) {
        final LyricsManager manager = LyricsManager.getInstance();
        final Lyrics lyrics = manager.getCurrentLyrics();
        final TrackInfo track = manager.getCurrentTrack();
        final WebView webView;
        try {
            webView = new WebView(context);
        } catch (Exception ex) {
            // The WebView package is missing, disabled or being updated.
            Logger.printInfo(() -> "Could not open the search in the app", ex);
            Utils.showToastShort(str("morphe_music_lyrics_web_no_browser"));
            return;
        }
        new WebLyricsDialog(context, host, lyrics, track, webView).open(title, artist, pronunciation);
    }

    private WebLyricsDialog(Context context, Host host, Lyrics lyrics, TrackInfo track, WebView webView) {
        this.context = context;
        this.host = host;
        this.lyrics = lyrics;
        this.track = track;
        this.webView = webView;
        hint = CustomDialog.createSecondaryText(context, str("morphe_music_lyrics_web_hint"), 13);
        dialog = new CustomDialog.Builder(context)
                .setTitle(str("morphe_music_lyrics_web_title"))
                .build();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void open(String title, String artist, boolean pronunciationFirst) {
        pronunciation = pronunciationFirst;
        final WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        // Lyrics are text, and the pictures and ads around them are most of what a page weighs.
        final boolean withoutPictures = StudyConnection.isMetered();
        settings.setLoadsImagesAutomatically(!withoutPictures);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Links that would open other apps do nothing.
                final String scheme = request.getUrl().getScheme();
                return !"https".equals(scheme) && !"http".equals(scheme);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageGeneration++;
                hint.setText(str("morphe_music_lyrics_web_hint"));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                final int generation = pageGeneration;
                view.postDelayed(() -> detect(generation), DETECT_DELAY_MS);
            }
        });

        final List<LyricsWebSearch.Source> sources = LyricsWebSearch.sources();
        final LyricsWebSearch.Source[] source = {sources.get(0)};
        final Runnable search = () -> webView.loadUrl(
                LyricsWebSearch.url(source[0], title, artist, pronunciation));
        final LinearLayout kinds = new LinearLayout(context);
        addButton(kinds, str("morphe_music_lyrics_web_translation"), () -> {
            pronunciation = false;
            search.run();
        });
        addButton(kinds, str("morphe_music_lyrics_web_pronunciation"), () -> {
            pronunciation = true;
            search.run();
        });
        final String line = lyrics == null ? null : WebLyricsMatcher.searchLine(lyrics.lines());
        if (line != null) {
            addButton(kinds, str("morphe_music_lyrics_web_by_line"),
                    () -> webView.loadUrl(LyricsWebSearch.lineUrl(source[0], line)));
        }
        dialog.addContent(kinds);
        if (sources.size() > 1) {
            final LinearLayout sites = new LinearLayout(context);
            sites.setPadding(0, Dim.dp8, 0, 0);
            for (LyricsWebSearch.Source site : sources) {
                addButton(sites, str(sourceName(site)), () -> {
                    source[0] = site;
                    search.run();
                });
            }
            // Five names do not fit next to each other on every phone.
            final HorizontalScrollView scroll = new HorizontalScrollView(context);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setFillViewport(true);
            for (int i = 0; i < sites.getChildCount(); i++) {
                final LinearLayout.LayoutParams params =
                        (LinearLayout.LayoutParams) sites.getChildAt(i).getLayoutParams();
                params.width = LinearLayout.LayoutParams.WRAP_CONTENT;
            }
            scroll.addView(sites);
            dialog.addContent(scroll);
        }

        final LinearLayout.LayoutParams webViewParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        webViewParams.topMargin = Dim.dp8;
        webViewParams.bottomMargin = Dim.dp8;
        dialog.addContent(webView, webViewParams);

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
        if (withoutPictures) {
            addButton(actions, str("morphe_music_lyrics_web_pictures"), () -> settings.setLoadsImagesAutomatically(true));
        }
        addButton(actions, str("morphe_music_lyrics_web_close"), dialog::dismiss);
        final Button take = CustomDialog.createAccentButton(context, str("morphe_music_lyrics_web_import"), null);
        final LinearLayout.LayoutParams takeParams = new LinearLayout.LayoutParams(0, Dim.dp(44), 2);
        takeParams.setMarginStart(Dim.dp8);
        actions.addView(take, takeParams);
        take.setOnClickListener(v -> readPage());
        dialog.addContent(actions);

        dialog.getDialog().setOnDismissListener(d -> {
            pageGeneration++;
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
        // Back goes to the search results before it closes the dialog.
        DialogBack.handle(dialog.getDialog(), () -> {
            if (!webView.canGoBack()) {
                return false;
            }
            webView.goBack();
            return true;
        });
        final String suggested = track == null ? null : WebLyricsLookup.suggestedPage(track);
        if (suggested != null) {
            webView.loadUrl(suggested);
        } else {
            search.run();
        }
    }

    private static String sourceName(LyricsWebSearch.Source source) {
        return switch (source) {
            case NAVER -> "morphe_music_lyrics_web_naver";
            case HANEUM -> "morphe_music_lyrics_web_haneum";
            case NAMUWIKI -> "morphe_music_lyrics_web_namuwiki";
            case TISTORY -> "morphe_music_lyrics_web_tistory";
            case GOOGLE -> "morphe_music_lyrics_web_google";
        };
    }

    /** What a page gave, and whether it could be read at all. */
    private interface Result {
        void onMatched(List<String> lines, @Nullable WebLyricsMatcher.Match match);
    }

    /**
     * Uses the opened page at once if it has the same lyrics, and otherwise says how much of them it
     * has, so the user does not have to try each page.
     */
    private void detect(int generation) {
        if (generation != pageGeneration || lyrics == null || lyrics.isEmpty()) {
            return;
        }
        final String url = webView.getUrl() == null ? "" : webView.getUrl();
        matchPage(false, (lines, match) -> {
            if (generation != pageGeneration || match == null || applyAutomatically(lines, match, url)) {
                return;
            }
            if (match.translationCount() + match.readingCount() > 0) {
                hint.setText(str("morphe_music_lyrics_web_found",
                        match.lineCount(), match.translationCount(), match.readingCount())
                        + "\n" + str("morphe_music_lyrics_web_matched", match.matchedPercent()));
            }
        });
    }

    private void readPage() {
        if (lyrics == null || lyrics.isEmpty() || track == null) {
            Utils.showToastShort(str("morphe_music_lyrics_web_no_lyrics"));
            return;
        }
        final String url = webView.getUrl() == null ? "" : webView.getUrl();
        matchPage(true, (lines, match) -> {
            if (match == null) {
                Utils.showToastShort(str("morphe_music_lyrics_web_nothing_found"));
            } else {
                preview(lines, match, url);
            }
        });
    }

    /** Lines the user already took from another page are never replaced without asking. */
    private boolean applyAutomatically(List<String> lines, WebLyricsMatcher.Match match, String url) {
        final int minimum;
        try {
            minimum = Integer.parseInt(Settings.LYRICS_WEB_AUTO_APPLY.get());
        } catch (NumberFormatException ex) {
            return false; // Turned off.
        }
        if (track == null || !dialog.getDialog().isShowing()) {
            return false;
        }
        final WebLyricsMatcher.Match missing = match.only(
                WebLyricsStore.translations(track, lines, LyricsAvailability.translationLanguage()) == null,
                WebLyricsStore.readings(track, lines) == null);
        if (!missing.fits(minimum)) {
            return false;
        }
        if (!apply(lines, missing, url)) {
            return true;
        }
        final String site = Uri.parse(url).getHost();
        Utils.showToastLong(str("morphe_music_lyrics_web_applied", match.matchedPercent(),
                site == null ? "" : site, missing.translationCount(), missing.readingCount()));
        return true;
    }

    /** @param useMarked Whether text the user marked is read in place of the page. */
    private void matchPage(boolean useMarked, Result result) {
        webView.evaluateJavascript(READ_PAGE, value -> Utils.runOnBackgroundThread(() -> {
            final List<String> lines = new ArrayList<>();
            WebLyricsMatcher.Match match = null;
            try {
                final JSONObject page = new JSONObject(String.valueOf(new JSONTokener(value).nextValue()));
                for (LyricsLine line : lyrics.lines()) {
                    lines.add(line.text() == null ? "" : line.text());
                }
                final List<String> sounds = sounds(lines);
                final String language = LyricsAvailability.translationLanguage();
                final String marked = page.optString("marked");
                match = useMarked && !marked.isEmpty()
                        ? WebLyricsMatcher.match(lines, sounds, marked, language, true)
                        : WebLyricsMatcher.match(lines, sounds, page.optString("all"), language, false)
                                .better(WebLyricsMatcher.match(
                                        lines, sounds, page.optString("shown"), language, false));
            } catch (Exception ex) {
                Logger.printInfo(() -> "Could not read the web page", ex);
            }
            final WebLyricsMatcher.Match found = match;
            Utils.runOnMainThread(() -> result.onMatched(lines, found));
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
                match.lineCount(), translations, readings));
        message.append('\n').append(str("morphe_music_lyrics_web_matched", match.matchedPercent()));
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

    /** @return Whether the lines were saved. */
    private boolean apply(List<String> lines, WebLyricsMatcher.Match match, String url) {
        if (!WebLyricsStore.save(track, lines, match, LyricsAvailability.translationLanguage(), url)) {
            Utils.showToastShort(str("morphe_music_lyrics_web_save_failed"));
            return false;
        }
        dialog.dismiss();
        host.onImported(match.translationCount() > 0, match.readingCount() > 0);
        return true;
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
