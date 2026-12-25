/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: reads lyric pages. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.music.patches.lyrics.utils.HtmlEntities;

/**
 * The lines, song links and title of an HTML page. Only what lyric pages need is understood, which
 * keeps an HTML parser library out of the app.
 *
 * @param lines Text lines. Rows of a song on Haneum come as original, reading and translation.
 * @param links Addresses of other songs and articles on the same site, without the site itself.
 */
record LyricsPageText(List<String> lines, List<String> links, String title) {

    private static final Pattern TAG = Pattern.compile(
            "<!--.*?-->|<(/?)([a-zA-Z][a-zA-Z0-9]*)((?:\"[^\"]*\"|'[^']*'|[^>\"'])*)>", Pattern.DOTALL);
    private static final Pattern HREF = Pattern.compile("(?i)\\shref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    /** Haneum opens the songs it found with a script on the card rather than with a link. */
    private static final Pattern CLICK = Pattern.compile(
            "(?i)\\sonclick\\s*=\\s*\"[^\"]*\\blocation(?:\\.href)?\\s*=\\s*'(/songs/[^'\"]+)'");
    private static final Pattern CLASS = Pattern.compile("(?i)\\sclass\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern REPEAT_MARK = Pattern.compile("[xX×]\\s*\\d{1,3}");
    private static final Pattern FOOTNOTE_MARK = Pattern.compile("\\[\\d+]");

    private static final Set<String> BLOCKS = Set.of("br", "p", "div", "tr", "li", "h1", "h2", "h3", "h4", "hr",
            "table", "td", "th", "dl", "dt", "dd", "section", "article", "blockquote", "pre");
    /** Left out with everything in them. The readings over kanji would run into the line. */
    private static final Set<String> SKIPPED = Set.of("script", "style", "noscript", "template", "rt", "rp", "sup",
            "nav", "footer", "svg");
    private static final Set<String> VOID = Set.of("br", "hr", "img", "input", "meta", "link", "wbr", "col", "area",
            "base", "embed", "source", "track");

    private static final class Element {
        final String name;
        /** The paragraphs of a lyric row, for a row of the Haneum site. */
        final List<String> columns;
        StringBuilder column;

        Element(String name, boolean row) {
            this.name = name;
            columns = row ? new ArrayList<>() : null;
        }
    }

    /** The Korean and the original title on each card of a list of songs on Haneum, by the link of the song. */
    static Map<String, List<String>> songCards(String html) {
        final Map<String, List<String>> cards = new LinkedHashMap<>();
        final Matcher card = CLICK.matcher(html);
        boolean found = card.find();
        while (found) {
            final String link = card.group(1);
            final int start = html.indexOf('>', card.end()) + 1;
            found = card.find();
            final int end = found ? card.start() : html.length();
            if (start > 0 && start < end) {
                final List<String> lines = parse(html.substring(start, end)).lines();
                // The name of the artist and the date follow.
                cards.putIfAbsent(link, lines.subList(0, Math.min(2, lines.size())));
            }
        }
        return cards;
    }

    static LyricsPageText parse(String html) {
        final StringBuilder body = new StringBuilder(html.length() / 4);
        final StringBuilder title = new StringBuilder();
        final Set<String> links = new LinkedHashSet<>();
        final List<String> rows = new ArrayList<>();
        final Deque<Element> open = new ArrayDeque<>();
        String skipping = null;
        int skippedDepth = 0;
        boolean inTitle = false;

        final Matcher tag = TAG.matcher(html);
        int at = 0;
        while (at <= html.length()) {
            final boolean found = at < html.length() && tag.find(at);
            final String text = html.substring(at, found ? tag.start() : html.length());
            if (skipping == null && !text.isEmpty()) {
                final String decoded = HtmlEntities.decode(text);
                if (inTitle) {
                    title.append(decoded);
                } else if (!REPEAT_MARK.matcher(clean(decoded)).matches()) {
                    body.append(decoded);
                    for (Element element : open) {
                        if (element.column != null) {
                            element.column.append(decoded);
                        }
                    }
                }
            }
            if (!found) {
                break;
            }
            at = tag.end();
            if (tag.group(2) == null) {
                continue;
            }
            final boolean closing = !tag.group(1).isEmpty();
            final String name = tag.group(2).toLowerCase(Locale.ROOT);
            final String attributes = tag.group(3);

            if (skipping != null) {
                if (name.equals(skipping)) {
                    skippedDepth += closing ? -1 : attributes.endsWith("/") ? 0 : 1;
                } else if (closing && name.equals("ruby")) {
                    // The end tags inside a ruby are optional.
                    skippedDepth = 0;
                }
                if (skippedDepth <= 0) {
                    skipping = null;
                }
                continue;
            }
            if (!closing && (SKIPPED.contains(name) || name.equals("a") && isFootnote(attribute(HREF, attributes)))) {
                skipping = name;
                skippedDepth = 1;
                if (name.equals("script") || name.equals("style")) {
                    // Their text can hold anything that looks like a tag.
                    final int end = html.toLowerCase(Locale.ROOT).indexOf("</" + name, at);
                    at = end < 0 ? html.length() : end;
                }
                continue;
            }
            if (name.equals("title")) {
                inTitle = !closing;
                continue;
            }
            if (BLOCKS.contains(name)) {
                body.append('\n');
            }
            if (closing) {
                close(open, name, rows);
                continue;
            }
            if (name.equals("a")) {
                final String href = HtmlEntities.decode(attribute(HREF, attributes)).split("#", 2)[0];
                if (href.startsWith("/w/") || href.startsWith("/songs/")) {
                    links.add(href);
                } else {
                    final String external = externalPostLink(href);
                    if (!external.isEmpty()) {
                        links.add(external);
                    }
                }
            }
            final Matcher click = CLICK.matcher(attributes);
            if (click.find()) {
                links.add(HtmlEntities.decode(click.group(1)).split("#", 2)[0]);
            }
            final Element parent = open.peek();
            if (name.equals("p") && parent != null && parent.columns != null) {
                parent.column = new StringBuilder();
            }
            if (!VOID.contains(name) && !attributes.endsWith("/")) {
                open.push(new Element(name, name.equals("div") && List.of(
                        attribute(CLASS, attributes).trim().split("\\s+")).contains("border-b")));
            }
        }

        final List<String> lines = new ArrayList<>(rows);
        if (rows.isEmpty()) {
            for (String line : body.toString().split("\n")) {
                final String text = clean(line);
                if (!text.isEmpty() && !REPEAT_MARK.matcher(text).matches()) {
                    lines.add(text);
                }
            }
        }
        return new LyricsPageText(lines, List.copyOf(links), clean(title.toString()));
    }

    private static void close(Deque<Element> open, String name, List<String> rows) {
        if (open.stream().noneMatch(element -> element.name.equals(name))) {
            return;
        }
        Element element;
        do {
            element = open.pop();
            if (element.columns != null && element.columns.size() == 3) {
                // Haneum puts the reading first.
                rows.add(element.columns.get(1));
                rows.add(element.columns.get(0));
                rows.add(element.columns.get(2));
            }
        } while (!element.name.equals(name));
        final Element parent = open.peek();
        if (name.equals("p") && parent != null && parent.column != null) {
            parent.columns.add(clean(parent.column.toString()));
            parent.column = null;
        }
    }

    static String clean(String text) {
        return FOOTNOTE_MARK.matcher(text.replace("\u200b", "").replace('\u00A0', ' ')).replaceAll("")
                .replaceAll("\\s+", " ").trim();
    }

    private static final Pattern NAVER_BLOG_PATH = Pattern.compile("^/([A-Za-z0-9_-]+)/(\\d+)(?:[/?].*)?$");
    private static final Pattern TISTORY_POST_PATH = Pattern.compile("^/(?:m/)?(\\d+|entry/.+)$");
    private static final Set<String> TISTORY_SKIP_PREFIXES = Set.of(
            "/tag", "/category", "/guestbook", "/admin", "/rss", "/feed", "/manage", "/search", "/notice", "/pages");

    /**
     * Normalizes Naver blog and Tistory post links found on search result pages so they can be
     * fetched as plain HTML without desktop frames.
     */
    static String externalPostLink(String href) {
        if (!href.startsWith("https://") && !href.startsWith("http://")) {
            return "";
        }
        final java.net.URI uri;
        try {
            uri = java.net.URI.create(href);
        } catch (IllegalArgumentException ex) {
            return "";
        }
        final String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        final String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (HangulReadingEngine.DESKTOP_NAVER_BLOG.equals(host)
                || HangulReadingEngine.NAVER_BLOG.equals(host)) {
            final Matcher direct = NAVER_BLOG_PATH.matcher(path);
            if (direct.matches()) {
                return "https://" + HangulReadingEngine.NAVER_BLOG + "/" + direct.group(1) + "/" + direct.group(2);
            }
            if (path.endsWith("/PostView.naver") || path.endsWith("/PostView.nhn")) {
                final String blogId = queryParam(uri.getRawQuery(), "blogId");
                final String logNo = queryParam(uri.getRawQuery(), "logNo");
                if (blogId.matches("[A-Za-z0-9_-]+") && logNo.matches("\\d+")) {
                    return "https://" + HangulReadingEngine.NAVER_BLOG + "/" + blogId + "/" + logNo;
                }
            }
            return "";
        }
        if (host.endsWith(HangulReadingEngine.TISTORY_SUFFIX)
                && host.length() > HangulReadingEngine.TISTORY_SUFFIX.length()) {
            final String lower = path.toLowerCase(Locale.ROOT);
            for (String skip : TISTORY_SKIP_PREFIXES) {
                if (lower.equals(skip) || lower.startsWith(skip + "/")) {
                    return "";
                }
            }
            if (TISTORY_POST_PATH.matcher(path).matches()) {
                final String normalizedPath = path.startsWith("/m/") ? path.substring(2) : path;
                return "https://" + host + normalizedPath;
            }
        }
        return "";
    }

    private static String queryParam(String query, String name) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        for (String pair : query.split("&")) {
            final int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                return pair.substring(eq + 1);
            }
        }
        return "";
    }

    private static boolean isFootnote(String href) {
        return href.startsWith("#fn") || href.startsWith("#rfn") || href.startsWith("#footnote");
    }

    private static String attribute(Pattern pattern, String attributes) {
        final Matcher matcher = pattern.matcher(attributes);
        if (!matcher.find()) {
            return "";
        }
        return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
    }
}
