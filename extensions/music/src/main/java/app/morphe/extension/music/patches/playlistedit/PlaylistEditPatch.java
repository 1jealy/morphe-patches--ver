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

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.Set;

import app.morphe.extension.music.patches.PlaylistMenus;
import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;

/** Adds an item to the menu of playlists, and of the songs in them, that opens a screen to edit several songs at once. */
@SuppressWarnings("unused")
public final class PlaylistEditPatch {

    private static final String ROW_TAG = "morphe_playlist_edit_row";
    /** Liked songs and episodes to listen to later are not edited as playlists. */
    private static final Set<String> NOT_EDITABLE = Set.of("LM", "LL", "SE", "WL");

    private PlaylistEditPatch() {
    }

    /** Injection point. */
    public static void onRequest(String url, Map<String, String> headers) {
        try {
            PlaylistRequests.rememberIdentity(url, headers);
        } catch (RuntimeException ex) {
            Logger.printException(() -> "onRequest failure", ex);
        }
    }

    /**
     * Injection point.
     *
     * @param menu The menu renderer proto the bottom sheet shows.
     */
    public static void onMenuStart(@Nullable Dialog dialog, @Nullable Object menu) {
        if (!Settings.PLAYLIST_EDIT.get() || dialog == null || menu == null) {
            return;
        }
        try {
            // Most look for it in the menu of a song, which is then selected already.
            final PlaylistMenus.Song song = PlaylistMenus.removableSongOf(menu);
            final String playlistId = song != null ? song.playlist() : PlaylistMenus.playlistOf(menu);
            if (playlistId == null || NOT_EDITABLE.contains(playlistId)) {
                return;
            }
            final View list = dialog.findViewById(ResourceUtils.getIdIdentifier("bottom_sheet_list"));
            if (list == null || !(list.getParent() instanceof ViewGroup container)) {
                Logger.printDebug(() -> "Menu bottom sheet list not found");
                return;
            }
            final View existing = container.findViewWithTag(ROW_TAG);
            if (existing != null) {
                container.removeView(existing);
            }
            container.addView(createRow(container.getContext(), list, () -> {
                final Activity activity = Utils.getActivity();
                final Context context = activity != null ? activity : container.getContext();
                dialog.dismiss();
                PlaylistEditDialog.show(context, playlistId, song == null ? null : song.setId());
            }), 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } catch (Exception ex) {
            Logger.printException(() -> "onMenuStart failure", ex);
        }
    }

    private static View createRow(Context context, View list, Runnable onClick) {
        final TextView row = CustomDialog.createText(context, str("morphe_music_playlist_edit_menu"), 16);
        row.setTag(ROW_TAG);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(Dim.dp(56));
        row.setPadding(Dim.dp(24), Dim.dp8, Dim.dp(24), Dim.dp8);
        // The background of the sheet is drawn by the list, so the row above it needs its own.
        final var background = list.getBackground() == null ? null : list.getBackground().getConstantState();
        if (background != null) {
            row.setBackground(background.newDrawable().mutate());
        } else {
            row.setBackgroundColor(ThemeUtils.getAppBackgroundColor());
        }
        row.setForeground(context.getDrawable(
                ThemeUtils.getThemeResourceId(context, android.R.attr.selectableItemBackground)));
        row.setOnClickListener(v -> onClick.run());
        return row;
    }
}
