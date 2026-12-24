/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.study;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.annotation.Nullable;

import java.util.Locale;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/** Reads Japanese aloud with the system voice. The music pauses while it speaks. */
public final class JapaneseSpeaker {

    private static final float SPEECH_RATE = 0.8f;
    private static final float SLOW_SPEECH_RATE = 0.55f;
    private static final String UTTERANCE_ID = "morphe_lyrics_study";

    private final AudioManager audioManager;
    private final AudioFocusRequest focusRequest;
    @Nullable
    private TextToSpeech engine;
    private boolean ready;
    @Nullable
    private String pending;
    private boolean pendingSlow;

    public JapaneseSpeaker(Context context) {
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .build();
    }

    /** The engine is started with the first word, as most dialogs are closed without one. */
    public void speak(String text) {
        speak(text, false);
    }

    public void speak(String text, boolean slow) {
        Utils.verifyOnMainThread();
        if (ready && engine != null) {
            audioManager.requestAudioFocus(focusRequest);
            engine.setSpeechRate(slow ? SLOW_SPEECH_RATE : SPEECH_RATE);
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID);
            return;
        }
        pending = text;
        pendingSlow = slow;
        if (engine == null) {
            engine = new TextToSpeech(Utils.getContext(),
                    status -> Utils.runOnMainThread(() -> onEngineStarted(status)));
        }
    }

    private void onEngineStarted(int status) {
        final TextToSpeech current = engine;
        if (current == null) {
            return;
        }
        final int language = status == TextToSpeech.SUCCESS
                ? current.setLanguage(Locale.JAPANESE) : TextToSpeech.LANG_NOT_SUPPORTED;
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
            Utils.showToastShort(str("morphe_music_lyrics_study_no_voice"));
            shutdown();
            return;
        }
        current.setSpeechRate(SPEECH_RATE);
        current.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onDone(String id) {
                Utils.runOnMainThread(JapaneseSpeaker.this::releaseFocusWhenSilent);
            }

            @Override
            public void onError(String id) {
                Logger.printDebug(() -> "Could not read the lyrics aloud");
                Utils.runOnMainThread(JapaneseSpeaker.this::releaseFocusWhenSilent);
            }
        });
        ready = true;
        if (pending != null) {
            final String text = pending;
            final boolean slow = pendingSlow;
            pending = null;
            pendingSlow = false;
            speak(text, slow);
        }
    }

    /** A word tapped while another was being read is already speaking when the first one ends. */
    private void releaseFocusWhenSilent() {
        if (engine == null || !engine.isSpeaking()) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    public void shutdown() {
        pending = null;
        ready = false;
        if (engine != null) {
            engine.stop();
            engine.shutdown();
            engine = null;
        }
        audioManager.abandonAudioFocusRequest(focusRequest);
    }
}
