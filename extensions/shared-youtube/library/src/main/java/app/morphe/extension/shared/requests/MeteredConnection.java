/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Modified version: adds the data saver. Not part of the original Morphe patches.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.requests;

import android.content.Context;
import android.net.ConnectivityManager;

import java.util.concurrent.TimeUnit;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Whether the connection is one that data is paid for, such as the mobile network or a hotspot.
 */
public final class MeteredConnection {

    /** The answer needs a call to the system, and is asked for while the interface is drawn. */
    private static final long KEPT_NANOSECONDS = TimeUnit.SECONDS.toNanos(2);

    private record Answer(boolean metered, long time) {
    }

    private static volatile Answer answer;

    private MeteredConnection() {
    }

    public static boolean isMetered() {
        final long now = System.nanoTime();
        final Answer last = answer;
        if (last != null && now - last.time() < KEPT_NANOSECONDS) {
            return last.metered();
        }
        final boolean metered = ask();
        answer = new Answer(metered, now);
        return metered;
    }

    private static boolean ask() {
        try {
            final ConnectivityManager manager = (ConnectivityManager)
                    Utils.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            return manager == null || manager.isActiveNetworkMetered();
        } catch (RuntimeException ex) {
            Logger.printInfo(() -> "Could not tell the kind of connection", ex);
            return true;
        }
    }
}
