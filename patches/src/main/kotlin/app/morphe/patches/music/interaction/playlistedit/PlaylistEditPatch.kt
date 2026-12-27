/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds a screen to edit several songs of a playlist. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.interaction.playlistedit

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patches.music.layout.playlisttags.MenuBottomSheetItemsFingerprint
import app.morphe.patches.music.layout.playlisttags.MenuBottomSheetOnStartFingerprint
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.request.buildRequestPatch
import app.morphe.patches.shared.misc.request.hookBuildRequest
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/playlistedit/PlaylistEditPatch;"

@Suppress("unused")
val playlistEditPatch = patch(
    name = "Playlist editor",
    description = "Adds an item to the menu of playlists, and of the songs in them, to select several songs, " +
            "and to remove or move them together.",
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        buildRequestPatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PreferenceScreen.GENERAL.addPreferences(
            SwitchPreference("morphe_music_playlist_edit", summary = true)
        )

        // The requests of the screen are signed the same as those of the app.
        hookBuildRequest("$EXTENSION_CLASS->onRequest")

        val menuField = MenuBottomSheetItemsFingerprint.instructionMatches.first().fieldReference
        MenuBottomSheetOnStartFingerprint.let {
            it.method.apply {
                val dialogIndex = it.instructionMatches.first().index
                val dialogRegister = getInstruction<TwoRegisterInstruction>(dialogIndex).registerA
                addInstructions(
                    dialogIndex + 1,
                    """
                        iget-object t0, p0, $menuField
                        invoke-static { v$dialogRegister, t0 }, $EXTENSION_CLASS->onMenuStart(Landroid/app/Dialog;Ljava/lang/Object;)V
                    """
                )
            }
        }
    }
}
