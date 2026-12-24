// SPDX-License-Identifier: GPL-3.0-only
// See the included NOTICE file for additional GPLv3 Section 7 requirements.

package app.morphe.extension.shared.wireguard;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Many providers name their server instead of giving its address, but the tunnel only takes an
 * address, so that starting it never looks a name up. The name is looked up once, on import.
 */
final class ProfileEndpoint {
    /** The host is group 1. An address in brackets, or one with an empty port, does not match. */
    private static final Pattern NAMED_ENDPOINT = Pattern.compile(
            "^[ \\t]*Endpoint[ \\t]*=[ \\t]*([A-Za-z0-9._-]{1,253}):[0-9]{1,5}[ \\t]*(?:#.*)?\\r?$",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    private static final Pattern IPV4 = Pattern.compile("[0-9.]+");
    private static final Pattern WIREGUARD_SECTION = Pattern.compile(
            "^[ \\t]*\\[Interface]", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    private static final Pattern OPENVPN = Pattern.compile(
            "^[ \\t]*(?:client[ \\t]*\\r?$|remote[ \\t]+\\S|dev[ \\t]+tun|<ca>)",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    private ProfileEndpoint() {
    }

    interface Lookup {
        InetAddress[] addresses(String host) throws IOException;
    }

    static boolean isOpenVpn(String config) {
        return !WIREGUARD_SECTION.matcher(config).find() && OPENVPN.matcher(config).find();
    }

    /**
     * @return The profile with the address of the server in place of its name, or the same profile
     *         if it already has an address. Anything malformed is left to the validation.
     */
    static String withAddress(String config, Lookup lookup) throws IOException {
        Matcher endpoint = NAMED_ENDPOINT.matcher(config);
        if (!endpoint.find() || IPV4.matcher(endpoint.group(1)).matches()) return config;

        InetAddress[] addresses = lookup.addresses(endpoint.group(1));
        if (addresses == null || addresses.length == 0) throw new IOException("No address");
        InetAddress chosen = addresses[0];
        for (InetAddress address : addresses) {
            if (address instanceof Inet4Address) {
                chosen = address;
                break;
            }
        }
        String host = chosen.getHostAddress();
        if (host == null) throw new IOException("No address");
        final int scope = host.indexOf('%');
        if (scope >= 0) host = host.substring(0, scope);
        if (host.indexOf(':') >= 0) host = "[" + host + "]";
        return config.substring(0, endpoint.start(1)) + host + config.substring(endpoint.end(1));
    }
}
