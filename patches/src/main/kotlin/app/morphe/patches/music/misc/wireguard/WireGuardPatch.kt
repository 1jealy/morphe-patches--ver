// SPDX-License-Identifier: GPL-3.0-only
// See the included NOTICE file for additional GPLv3 Section 7 requirements.

package app.morphe.patches.music.misc.wireguard

import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.proxy.networkProxyPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.shared.misc.wireguard.installWireGuardRuntime

@Suppress("unused")
val wireGuardProxyPatch = patch(
    name = "WireGuard proxy",
    description = "Adds settings to import a WireGuard VPN file (.conf) and send the requests of the app " +
            "through that server, without the VPN of the device. " +
            "Requires a 64-bit APK and does not support root mounting. Not yet tested on a device.",
    // Like the network proxy it is made of, this can cause connection problems on some devices.
    default = false,
) {
    dependsOn(networkProxyPatch)
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        installWireGuardRuntime(PreferenceScreen.MISC)
    }
}
