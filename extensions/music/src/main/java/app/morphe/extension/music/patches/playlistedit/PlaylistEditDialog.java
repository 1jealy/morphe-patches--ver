/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.playlistedit;

import static app.morphe.extension.shared.StringRef.str;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.morphe.extension.music.patches.playlistedit.PlaylistSongs.Song;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/** The songs of a playlist, to select several and take them out or move them together. */
final class PlaylistEditDialog {

    private static final int SCROLL_EDGE_DP = 64;
    private static final int MAX_SCROLL_DP_PER_SECOND = 700;
    private static final int MAX_FRAME_MILLISECONDS = 32;

    private final Context context;
    private final String playlistId;
    private final CustomDialog dialog;
    private final TextView status;
    private final LinearLayout tools;
    private final LinearLayout actions;
    private final ListView list;
    private final SongAdapter adapter = new SongAdapter();

    private List<Song> songs = List.of();
    private List<Song> shown = List.of();
    private final Set<String> selected = new HashSet<>();
    private String query = "";
    @Nullable
    private String firstSelected;
    /** Where a long press selects from. */
    @Nullable
    private Song lastTapped;
    /** The row that was held, from where dragging selects. Negative if none is held. */
    private int heldRow = -1;
    private boolean dragging;
    private int dragEnd;
    private float dragY;
    private boolean scrolling;
    private long scrolledAt;
    /** The part of a pixel that is left from the last frame. */
    private float scrollRest;
    /** What was selected before dragging, which stays selected. */
    private final Set<String> selectedBefore = new HashSet<>();
    private final Runnable scrollWhileDragging = this::scrollWhileDragging;
    private boolean busy;
    private boolean moving;
    private boolean failed;
    private boolean closed;

    /** @param firstSelected The song that is selected at first, or null. */
    static void show(Context context, String playlistId, @Nullable String firstSelected) {
        if (!PlaylistRequests.isSignedIn()) {
            Utils.showToastLong(str("morphe_music_playlist_edit_signed_out"));
            return;
        }
        final PlaylistEditDialog edit = new PlaylistEditDialog(context, playlistId);
        edit.firstSelected = firstSelected;
        edit.dialog.showFullHeight(true);
        edit.load();
    }

    PlaylistEditDialog(Context context, String playlistId) {
        this.context = context;
        this.playlistId = playlistId;
        dialog = new CustomDialog.Builder(context).build();
        dialog.getDialog().setOnDismissListener(d -> closed = true);

        final LinearLayout header = row();
        header.addView(CustomDialog.createBoldText(context, str("morphe_music_playlist_edit_menu"), 18), weighted());
        final Button close = CustomDialog.createButton(context, str("morphe_music_lyrics_web_close"), dialog::dismiss);
        header.addView(close, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp40));
        // Otherwise the search field has the focus, as if something had to be typed first.
        header.setFocusableInTouchMode(true);
        dialog.addContent(header, wide());
        header.requestFocus();

        final EditText search = CustomDialog.createSearchBar(context, str("morphe_music_playlist_edit_search"), text -> {
            query = text;
            refresh();
        });
        final LinearLayout.LayoutParams searchParams = wide();
        searchParams.topMargin = Dim.dp12;
        dialog.addContent(search, searchParams);

        tools = row();
        tools.setPadding(0, Dim.dp8, 0, 0);
        dialog.addContent(tools, wide());
        status = CustomDialog.createSecondaryText(context, "", 14);
        status.setPadding(0, Dim.dp8, 0, Dim.dp8);
        dialog.addContent(status, wide());

        list = new ListView(context);
        list.setDivider(null);
        list.setFastScrollEnabled(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> onTap(shown.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> onLongPress(position));
        installDrag();
        dialog.addContent(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        actions = row();
        actions.setPadding(0, Dim.dp8, 0, 0);
        dialog.addContent(actions, wide());
    }

    private void load() {
        busy = true;
        failed = false;
        refresh();
        Utils.runOnBackgroundThread(() -> {
            List<Song> loaded = null;
            try {
                loaded = PlaylistRequests.load(playlistId, count -> Utils.runOnMainThread(() -> {
                    if (busy && !closed) {
                        status.setText(str("morphe_music_playlist_edit_loading", count));
                    }
                }));
            } catch (IOException | JSONException | RuntimeException ex) {
                Logger.printInfo(() -> "Could not load the playlist", ex);
            }
            final List<Song> result = loaded;
            Utils.runOnMainThread(() -> {
                busy = false;
                failed = result == null;
                setSongs(result == null ? List.of() : result);
            });
        });
    }

    void setSongs(List<Song> loaded) {
        songs = loaded;
        selected.clear();
        lastTapped = null;
        moving = false;
        final String first = firstSelected;
        int at = -1;
        for (int i = 0; first != null && i < loaded.size() && at < 0; i++) {
            if (loaded.get(i).setId().equals(first)) {
                at = i;
                lastTapped = loaded.get(i);
                selected.add(first);
                // Only the first time, not after a change.
                firstSelected = null;
            }
        }
        refresh();
        if (at >= 0 && at < shown.size()) {
            list.setSelection(Math.max(0, at - 2));
        }
    }

    private void onTap(Song song) {
        if (busy) {
            return;
        }
        if (moving) {
            // The place stays where the user pointed, which cannot be one of the moving songs.
            if (!selected.contains(song.setId())) {
                move(song);
            }
            return;
        }
        if (!selected.remove(song.setId())) {
            selected.add(song.setId());
        }
        lastTapped = song;
        refresh();
    }

    /** Dragging selects from this row on. Letting go without dragging selects from the last tapped row to here. */
    private boolean onLongPress(int position) {
        if (busy || moving) {
            return true;
        }
        heldRow = position;
        dragging = false;
        selectedBefore.clear();
        selectedBefore.addAll(selected);
        selected.add(shown.get(position).setId());
        // The rest of the screen stays the same until the finger is up, or the rows would move under it.
        adapter.notifyDataSetChanged();
        list.requestDisallowInterceptTouchEvent(true);
        return true;
    }

    @SuppressLint("ClickableViewAccessibility") // Taps are left to the list.
    private void installDrag() {
        final int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        final float[] downY = new float[1];
        list.setOnTouchListener((view, event) -> {
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downY[0] = event.getY();
                heldRow = -1;
                return false;
            }
            if (heldRow < 0) {
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                dragY = event.getY();
                if (!dragging && Math.abs(dragY - downY[0]) > slop) {
                    dragging = true;
                    dragEnd = heldRow;
                }
                if (dragging) {
                    selectToFinger();
                    if (!scrolling) {
                        scrolling = true;
                        scrolledAt = SystemClock.uptimeMillis();
                        scrollRest = 0;
                        scrollWhileDragging();
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                // The list has to forget the touch too.
                final MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                list.onTouchEvent(cancel);
                cancel.recycle();
                endHold(action == MotionEvent.ACTION_UP);
            }
            return true;
        });
    }

    private void endHold(boolean lifted) {
        list.removeCallbacks(scrollWhileDragging);
        scrolling = false;
        if (!dragging && lifted && lastTapped != null) {
            final int from = shown.indexOf(lastTapped);
            if (from >= 0) {
                selectRange(from, heldRow);
            }
        }
        lastTapped = shown.get(dragging ? dragEnd : heldRow);
        heldRow = -1;
        dragging = false;
        refresh();
    }

    private void selectToFinger() {
        final float y = Math.max(0, Math.min(list.getHeight() - 1, dragY));
        int row = list.pointToPosition(list.getWidth() / 2, Math.round(y));
        if (row == ListView.INVALID_POSITION) {
            // Below the last song.
            row = list.getLastVisiblePosition();
        }
        if (row < 0 || row >= shown.size() || row == dragEnd) {
            return;
        }
        dragEnd = row;
        selected.clear();
        selected.addAll(selectedBefore);
        selectRange(heldRow, row);
        adapter.notifyDataSetChanged();
    }

    private void selectRange(int from, int to) {
        for (int i = Math.min(from, to); i <= Math.max(from, to); i++) {
            selected.add(shown.get(i).setId());
        }
    }

    /** The closer the finger is to an end of the list, the faster it scrolls. */
    private void scrollWhileDragging() {
        final float edge = Math.min(Dim.dp(SCROLL_EDGE_DP), list.getHeight() / 4f);
        final float past = dragY < edge ? dragY - edge : Math.max(0, dragY - (list.getHeight() - edge));
        if (!dragging || closed || past == 0 || !list.canScrollList(past < 0 ? -1 : 1)) {
            scrolling = false;
            return;
        }
        // By time, as screens show a different number of frames in a second.
        final long now = SystemClock.uptimeMillis();
        final float seconds = Math.min(MAX_FRAME_MILLISECONDS, now - scrolledAt) / 1000f;
        scrolledAt = now;
        scrollRest += Math.max(-1, Math.min(1, past / edge)) * Dim.dp(MAX_SCROLL_DP_PER_SECOND) * seconds;
        final int step = (int) scrollRest;
        if (step != 0) {
            scrollRest -= step;
            list.scrollListBy(step);
            selectToFinger();
        }
        list.postOnAnimation(scrollWhileDragging);
    }

    private void confirmRemoval() {
        final Set<String> removing = new HashSet<>(selected);
        new CustomDialog.Builder(context)
                .setTitle(str("morphe_music_playlist_edit_remove"))
                .setMessage(str("morphe_music_playlist_edit_remove_confirm", removing.size()))
                .setOkButton(str("morphe_music_playlist_edit_remove"), () -> {
                    try {
                        change(PlaylistSongs.removals(songs, removing), PlaylistSongs.without(songs, removing),
                                str("morphe_music_playlist_edit_removed", removing.size()));
                    } catch (JSONException ex) {
                        Logger.printException(() -> "Could not remove songs", ex);
                    }
                })
                .setCancelButton()
                .show();
    }

    /** @param before Null for the end of the playlist. */
    private void move(@Nullable Song before) {
        try {
            change(PlaylistSongs.moves(songs, selected, before), PlaylistSongs.moved(songs, selected, before),
                    str("morphe_music_playlist_edit_moved", selected.size()));
        } catch (JSONException ex) {
            Logger.printException(() -> "Could not move songs", ex);
        }
    }

    private void moveToTop() {
        final List<Song> staying = PlaylistSongs.without(songs, selected);
        if (!staying.isEmpty()) {
            move(staying.get(0));
        }
    }

    private void change(List<JSONObject> changes, List<Song> result, String done) {
        if (busy || changes.isEmpty()) {
            return;
        }
        busy = true;
        refresh();
        status.setText(str("morphe_music_playlist_edit_saving"));
        Utils.runOnBackgroundThread(() -> {
            boolean saved = false;
            try {
                PlaylistRequests.edit(playlistId, changes);
                saved = true;
            } catch (IOException | JSONException | RuntimeException ex) {
                Logger.printInfo(() -> "Could not change the playlist", ex);
            }
            final boolean succeeded = saved;
            Utils.runOnMainThread(() -> {
                busy = false;
                Utils.showToastLong(succeeded ? done : str("morphe_music_playlist_edit_failed"));
                if (closed) {
                    return;
                }
                if (succeeded) {
                    setSongs(result);
                } else {
                    // A part of the songs can have been changed.
                    load();
                }
            });
        });
    }

    private void refresh() {
        shown = PlaylistSongs.matching(songs, query);
        adapter.notifyDataSetChanged();
        tools.removeAllViews();
        actions.removeAllViews();
        if (failed) {
            status.setText(str("morphe_music_playlist_edit_load_failed"));
            add(actions, "morphe_music_playlist_edit_retry", true, this::load);
            return;
        }
        if (busy) {
            status.setText(str("morphe_music_playlist_edit_loading", songs.size()));
            return;
        }
        if (moving) {
            status.setText(str("morphe_music_playlist_edit_move_hint", selected.size()));
            add(actions, "morphe_music_playlist_edit_top", false, this::moveToTop);
            add(actions, "morphe_music_playlist_edit_bottom", false, () -> move(null));
            add(actions, "morphe_music_playlist_edit_cancel", false, () -> {
                moving = false;
                refresh();
            });
            return;
        }
        status.setText(selected.isEmpty() ? str("morphe_music_playlist_edit_hint", songs.size())
                : str("morphe_music_playlist_edit_selected", songs.size(), selected.size()));
        if (selected.isEmpty()) {
            add(tools, "morphe_music_playlist_edit_all", false, () -> {
                for (Song song : shown) {
                    selected.add(song.setId());
                }
                refresh();
            });
        } else {
            add(tools, "morphe_music_playlist_edit_none", false, () -> {
                selected.clear();
                refresh();
            });
        }
        add(tools, "morphe_music_playlist_edit_repeated", false, this::selectRepeated);
        if (!selected.isEmpty()) {
            add(actions, "morphe_music_playlist_edit_move", false, () -> {
                moving = true;
                refresh();
            });
            add(actions, "morphe_music_playlist_edit_remove", true, this::confirmRemoval);
        }
    }

    private void selectRepeated() {
        final Set<String> repeated = PlaylistSongs.repeated(songs);
        if (repeated.isEmpty()) {
            Utils.showToastShort(str("morphe_music_playlist_edit_no_repeated"));
            return;
        }
        selected.clear();
        selected.addAll(repeated);
        refresh();
    }

    private void add(LinearLayout row, String label, boolean accent, Runnable action) {
        final Button button = accent ? CustomDialog.createAccentButton(context, str(label), action)
                : CustomDialog.createButton(context, str(label), action);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Dim.dp(44), 1);
        if (row.getChildCount() > 0) {
            params.setMarginStart(Dim.dp8);
        }
        row.addView(button, params);
    }

    private LinearLayout row() {
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
    }

    private static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private final class SongAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, @Nullable View reused, ViewGroup parent) {
            final LinearLayout row = reused instanceof LinearLayout old ? old : createSongRow();
            final Song song = shown.get(position);
            final boolean isSelected = selected.contains(song.setId());
            final LinearLayout texts = (LinearLayout) row.getChildAt(0);
            ((TextView) texts.getChildAt(0)).setText(song.title());
            ((TextView) texts.getChildAt(1)).setText(song.subtitle());
            row.getChildAt(1).setVisibility(isSelected ? View.VISIBLE : View.INVISIBLE);
            row.setBackground(isSelected
                    ? CustomDialog.createRoundedBackground(12, ThemeUtils.getDialogFaintColor()) : null);
            row.setSelected(isSelected);
            return row;
        }

        private LinearLayout createSongRow() {
            final LinearLayout row = row();
            row.setMinimumHeight(Dim.dp(56));
            row.setPadding(Dim.dp12, Dim.dp4, Dim.dp12, Dim.dp4);
            final LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(CustomDialog.toSingleLine(CustomDialog.createText(context, "", 16)));
            texts.addView(CustomDialog.toSingleLine(CustomDialog.createSecondaryText(context, "", 13)));
            row.addView(texts, weighted());
            row.addView(CustomDialog.createBoldText(context, "✓", 18));
            return row;
        }
    }
}
