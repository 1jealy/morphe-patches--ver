/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.music.misc.datasaver

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.format.videoFormatPatch
import app.morphe.patches.shared.misc.settings.preference.ListPreference
import app.morphe.patches.shared.misc.settings.preference.NonInteractivePreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.videoformat.hookAdaptiveFormat

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/DataSaverPatch;"

private object DataSaverIncludedFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS,
    name = "isPatchIncluded",
    returnType = "Z",
    parameters = emptyList(),
)

@Suppress("unused")
val dataSaverPatch = patch(
    name = "Data saver",
    description = "Adds options to keep a slow connection, such as mobile data of 400 kbps, free for the music. " +
            "Songs are played in a smaller quality, and lyrics and other extras wait for the song."
) {
    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        videoFormatPatch,
    )

    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        PreferenceScreen.MISC.addPreferences(
            PreferenceScreenPreference(
                key = "morphe_music_data_saver_screen",
                sorting = PreferenceScreenPreference.Sorting.UNSORTED,
                preferences = setOf(
                    ListPreference("morphe_music_data_saver"),
                    ListPreference("morphe_music_data_saver_audio_quality"),
                    NonInteractivePreference(
                        key = "morphe_music_data_saver_about",
                        tag = "app.morphe.extension.shared.settings.preference.BulletPointPreference"
                    ),
                )
            )
        )

        DataSaverIncludedFingerprint.method.returnEarly(true)

        hookAdaptiveFormat("$EXTENSION_CLASS->limitAudioQuality")
    }
}
