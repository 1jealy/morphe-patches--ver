// SPDX-License-Identifier: GPL-3.0-only
// See the included NOTICE file for additional GPLv3 Section 7 requirements.

package app.morphe.extension.shared.wireguard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;

public class ProfileEndpointTest {
    private static final ProfileEndpoint.Lookup NONE = host -> {
        throw new AssertionError("Looked up " + host);
    };

    private static String profile(String endpoint) {
        return "[Interface]\r\nAddress = 10.0.0.2/32\r\n[Peer]\r\nEndpoint = " + endpoint
                + "\r\nAllowedIPs = 0.0.0.0/0\r\n";
    }

    private static InetAddress address(int... bytes) throws UnknownHostException {
        byte[] address = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) address[i] = (byte) bytes[i];
        return InetAddress.getByAddress(address);
    }

    private static InetAddress v6() throws UnknownHostException {
        return address(0x20, 1, 0xd, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1);
    }

    @Test
    public void nameIsReplacedByItsIpv4Address() throws IOException {
        String result = ProfileEndpoint.withAddress(profile("kr-1.vpn.example.invalid:51820 # seoul"), host -> {
            assertEquals("kr-1.vpn.example.invalid", host);
            return new InetAddress[]{v6(), address(192, 0, 2, 7)};
        });
        assertEquals(profile("192.0.2.7:51820 # seoul"), result);
    }

    @Test
    public void ipv6AddressIsPutInBrackets() throws IOException {
        assertEquals(profile("[2001:db8:0:0:0:0:0:1]:51820"), ProfileEndpoint.withAddress(
                profile("vpn.example.invalid:51820"), host -> new InetAddress[]{v6()}));
    }

    @Test
    public void addressesAndMalformedEndpointsAreNotLookedUp() throws IOException {
        for (String endpoint : new String[]{"192.0.2.7:51820", "[2001:db8::1]:51820", "vpn.example.invalid",
                "a b:51820", "https://vpn.example.invalid:51820"}) {
            String profile = profile(endpoint);
            assertSame(profile, ProfileEndpoint.withAddress(profile, NONE));
        }
        String commented = "#Endpoint = vpn.example.invalid:51820\n";
        assertSame(commented, ProfileEndpoint.withAddress(commented, NONE));
    }

    @Test
    public void unknownNameFails() {
        assertThrows(IOException.class, () -> ProfileEndpoint.withAddress(
                profile("vpn.example.invalid:51820"), host -> new InetAddress[0]));
    }

    @Test
    public void openVpnFilesAreRecognized() {
        assertTrue(ProfileEndpoint.isOpenVpn("client\r\nproto udp\r\nremote vpn.example.invalid 1194\r\n"));
        assertTrue(ProfileEndpoint.isOpenVpn("# comment\ndev tun\n"));
        assertFalse(ProfileEndpoint.isOpenVpn(profile("192.0.2.7:51820")));
        assertFalse(ProfileEndpoint.isOpenVpn("hello"));
    }
}
