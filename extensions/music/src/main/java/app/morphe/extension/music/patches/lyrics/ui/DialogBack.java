/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds Japanese study tools to the lyrics. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.ui;

import android.app.Dialog;
import android.os.Build;
import android.view.KeyEvent;
import android.window.OnBackInvokedDispatcher;

import java.util.function.BooleanSupplier;

/** Lets a dialog with several pages go back one page before it closes. */
final class DialogBack {

    private DialogBack() {
    }

    /**
     * @param dialog A dialog that is showing.
     * @param onBack Returns false if there is no page to go back to, which closes the dialog.
     */
    static void handle(Dialog dialog, BooleanSupplier onBack) {
        dialog.setOnKeyListener((d, keyCode, event) -> keyCode == KeyEvent.KEYCODE_BACK
                && event.getAction() == KeyEvent.ACTION_UP && onBack.getAsBoolean());
        // Apps for new versions of Android are not sent the key any more.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_OVERLAY, () -> {
                        if (!onBack.getAsBoolean()) {
                            dialog.dismiss();
                        }
                    });
        }
    }
}
