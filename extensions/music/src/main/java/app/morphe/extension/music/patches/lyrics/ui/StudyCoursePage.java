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

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.music.patches.lyrics.study.AnkiDeck;
import app.morphe.extension.music.patches.lyrics.study.AnkiDeck.DeckException;
import app.morphe.extension.music.patches.lyrics.study.Course;
import app.morphe.extension.music.patches.lyrics.study.Course.Count;
import app.morphe.extension.music.patches.lyrics.study.Course.Today;
import app.morphe.extension.music.patches.lyrics.study.CourseItems;
import app.morphe.extension.music.patches.lyrics.study.CourseItems.Item;
import app.morphe.extension.music.patches.lyrics.study.CourseReminder;
import app.morphe.extension.music.patches.lyrics.study.KnownWords;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog;
import app.morphe.extension.shared.ui.SheetBottomDialog.SlideDialog;

/** How far the user is on each JLPT level, and which words the cards on the lyrics are from. */
final class StudyCoursePage extends LyricsStudyDialog.Page {

    private static final String[] NEW_CARDS = {"3", "5", "10", "15", "20", "off"};
    private static final String[] REMINDERS = {"8", "12", "18", "20", "22", "off"};
    private static final int MAX_RESTING = 30;
    /** Goes on when the study screen is closed. */
    private static volatile boolean importing;

    private record Level(int number, Count words, Count kanji) {
    }

    private record Overview(Course course, int level, Today today, List<Level> levels, List<Item> resting,
                            boolean fromDeck) {
    }

    private final LyricsStudyDialog dialog;
    @Nullable
    private Overview overview;
    private boolean loading;

    StudyCoursePage(LyricsStudyDialog dialog) {
        this.dialog = dialog;
    }

    /** Counting goes through thousands of words. */
    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        Utils.runOnBackgroundThread(() -> {
            Overview result = null;
            try {
                final Course course = Course.get();
                if (course != null) {
                    final List<Level> levels = new ArrayList<>();
                    for (int level = CourseItems.EASIEST; level >= CourseItems.HARDEST; level--) {
                        levels.add(new Level(level, course.words(level), course.kanji(level)));
                    }
                    result = new Overview(course, course.level(), course.today(), levels, course.resting(),
                            course.fromDeck());
                }
            } catch (RuntimeException ex) {
                Logger.printException(() -> "Could not count the words of the course", ex);
            }
            final Overview counted = result;
            Utils.runOnMainThread(() -> {
                loading = false;
                overview = counted;
                if (counted != null && !dialog.isClosed()) {
                    dialog.refresh(this);
                }
                // If another page is on screen, the numbers can be old by the time this one is.
                overview = null;
            });
        });
    }

    private void reload() {
        overview = null;
        if (!dialog.isClosed()) {
            dialog.refresh(this);
        }
    }

    @Override
    void fill(LinearLayout content) {
        final StudyViews views = dialog.views;
        if (overview == null) {
            views.addEmpty(content, str("morphe_music_lyrics_course_loading"));
            load();
            return;
        }
        final Overview shown = overview;
        // Shown once. Cards can be answered before the page is opened again.
        overview = null;
        views.addBold(content, str("morphe_music_lyrics_course_level", shown.level()), 22);
        for (Level level : shown.levels()) {
            if (level.number() == shown.level()) {
                addCount(content, "morphe_music_lyrics_course_words", level.words());
                addCount(content, "morphe_music_lyrics_course_kanji_count", level.kanji());
            }
        }
        final Today today = shown.today();
        final boolean unlimited = today.limit() == Course.UNLIMITED;
        views.addText(content, unlimited ? str("morphe_music_lyrics_course_today_unlimited", today.started(),
                today.reviewed(), today.waiting()) : str("morphe_music_lyrics_course_today", today.started(),
                today.limit(), today.reviewed(), today.waiting()), 15);
        views.addSecondary(content, str("morphe_music_lyrics_course_hint"), 14);

        final boolean cardOn = Settings.LYRICS_COURSE_CARD.get();
        final LinearLayout actions = views.addActions(content);
        views.addAction(actions, str(cardOn ? "morphe_music_lyrics_course_card_on"
                : "morphe_music_lyrics_course_card_off"), cardOn, () -> {
            Settings.LYRICS_COURSE_CARD.save(!cardOn);
            reload();
        });
        views.addAction(actions, unlimited ? str("morphe_music_lyrics_course_new_cards_unlimited")
                        : str("morphe_music_lyrics_course_new_cards", Course.limit()), false,
                this::chooseNewCards);
        if (cardOn) {
            views.addAction(views.addActions(content), str("morphe_music_lyrics_course_reminder",
                    reminderName(Settings.LYRICS_COURSE_REMINDER.get())), false, this::chooseReminder);
            if (CourseReminder.isOn() && !CourseReminder.isAllowed(dialog.context)) {
                views.addSecondary(content, str("morphe_music_lyrics_course_reminder_blocked"), 14);
                views.addAction(views.addActions(content), str("morphe_music_lyrics_course_reminder_allow"), true,
                        this::openNotificationSettings);
            }
        }

        views.addSection(content, str("morphe_music_lyrics_course_levels"));
        for (Level level : shown.levels()) {
            views.addText(content, str("morphe_music_lyrics_course_level_line", level.number(),
                    level.words().mastered(), level.words().total(),
                    level.kanji().mastered(), level.kanji().total()), 15);
        }
        views.addAction(views.addActions(content), str("morphe_music_lyrics_study_level",
                        StudyWordsPage.levelName(KnownWords.knownLevel())),
                false, () -> StudyWordsPage.chooseLevel(dialog, this::reload));

        if (!shown.resting().isEmpty()) {
            views.addSection(content, str("morphe_music_lyrics_course_resting", shown.resting().size()));
            views.addSecondary(content, str("morphe_music_lyrics_course_resting_hint"), 14);
            for (Item item : shown.resting().subList(0, Math.min(MAX_RESTING, shown.resting().size()))) {
                views.addEntryAction(views.addEntry(content, item.form(), item.meaning(), () -> {
                }), str("morphe_music_lyrics_course_resume"), false, () -> {
                    shown.course().resume(item);
                    reload();
                });
            }
        }

        views.addSection(content, str("morphe_music_lyrics_course_deck"));
        views.addText(content, str(importing ? "morphe_music_lyrics_course_deck_reading"
                : shown.fromDeck() ? "morphe_music_lyrics_course_deck_own"
                : "morphe_music_lyrics_course_deck_none"), 15);
        if (importing) {
            return;
        }
        final LinearLayout deck = views.addActions(content);
        views.addAction(deck, str("morphe_music_lyrics_course_deck_import"), !shown.fromDeck(),
                () -> TTMLFilePicker.pickAny(this::importDeck));
        if (shown.fromDeck()) {
            views.addAction(deck, str("morphe_music_lyrics_course_deck_remove"), false, () -> {
                Course.removeDeck();
                reload();
            });
        }
    }

    private void addCount(LinearLayout content, String label, Count count) {
        dialog.views.addText(content, str(label, count.mastered(), count.total(), count.learning()), 15);
        dialog.views.addProgress(content, count.share());
    }

    private static String reminderName(String hour) {
        return str("morphe_music_lyrics_course_reminder_"
                + (List.of(REMINDERS).contains(hour) ? hour : "off"));
    }

    private void chooseReminder() {
        choose("morphe_music_lyrics_course_reminder", Settings.LYRICS_COURSE_REMINDER, REMINDERS);
    }

    /** A page of the phone, as only the user can allow notifications. */
    private void openNotificationSettings() {
        try {
            dialog.context.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, dialog.context.getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException ex) {
            Logger.printInfo(() -> "The phone has no page for notifications", ex);
        }
    }

    private void chooseNewCards() {
        choose("morphe_music_lyrics_course_new_cards", Settings.LYRICS_COURSE_NEW_CARDS, NEW_CARDS);
    }

    private void choose(String key, StringSetting setting, String[] values) {
        final LinearLayout sheet = SheetBottomDialog.createMainLayout(dialog.context, str(key + "_title"));
        sheet.addView(CustomDialog.createSecondaryText(dialog.context, str(key + "_summary"), 14));
        final SlideDialog[] shown = new SlideDialog[1];
        for (String value : values) {
            sheet.addView(SheetBottomDialog.createActionRow(dialog.context, null, str(key + "_" + value),
                    value.equals(setting.get()) ? "✓" : null, () -> {
                        setting.save(value);
                        shown[0].dismiss();
                        reload();
                    }));
        }
        shown[0] = SheetBottomDialog.createSlideDialog(dialog.context, sheet);
        shown[0].show();
    }

    private void importDeck(@Nullable Uri file) {
        if (file == null || importing) {
            return;
        }
        importing = true;
        reload();
        final Context context = dialog.context.getApplicationContext();
        Utils.runOnBackgroundThread(() -> {
            String message;
            try (InputStream in = context.getContentResolver().openInputStream(file)) {
                if (in == null) {
                    throw new IOException("The file cannot be opened");
                }
                final int count = Course.useDeck(AnkiDeck.read(in, context.getCacheDir()));
                message = count == 0 ? str("morphe_music_lyrics_course_deck_no_words")
                        : str("morphe_music_lyrics_course_deck_done", count);
            } catch (DeckException ex) {
                Logger.printInfo(() -> "Could not read the deck", ex);
                message = str(switch (ex.problem) {
                    case NEW_FORMAT -> "morphe_music_lyrics_course_deck_new_format";
                    case NO_WORDS -> "morphe_music_lyrics_course_deck_no_words";
                    case NO_SPACE -> "morphe_music_lyrics_course_deck_no_space";
                    case UNREADABLE -> "morphe_music_lyrics_course_deck_unreadable";
                });
            } catch (IOException | RuntimeException ex) {
                Logger.printInfo(() -> "Could not import the deck", ex);
                message = str("morphe_music_lyrics_course_deck_unreadable");
            }
            final String shown = message;
            Utils.runOnMainThread(() -> {
                importing = false;
                Utils.showToastLong(shown);
                reload();
            });
        });
    }
}
