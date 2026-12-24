package app.morphe.patches.shared.misc.wireguard

import app.morphe.patches.music.misc.proxy.networkProxyPatch
import app.morphe.patches.music.misc.wireguard.wireGuardProxyPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WireGuardPatchMetadataTest {
    @Test
    fun `is opt-in and uses the hooks of the network proxy`() {
        assertFalse(wireGuardProxyPatch.default)
        assertEquals("WireGuard proxy", wireGuardProxyPatch.name)
        assertEquals(setOf(networkProxyPatch), wireGuardProxyPatch.dependencies)
        assertEquals(COMPATIBILITY_YOUTUBE_MUSIC.packageName,
            wireGuardProxyPatch.compatibility!!.single().packageName)
    }

    @Test
    fun `bundle has the engine for each supported architecture and its licenses`() {
        fun resource(path: String) = javaClass.classLoader.getResourceAsStream("wireguard/$path")?.use { it.readBytes() }

        WireGuardNativePayload.supportedAbis.forEach { abi ->
            WireGuardNativePayload.validateElf(abi, resource("$abi/libmorphewireguard.so")!!)
        }
        val licenses = String(resource("licenses/INDEX")!!).lines()
        assertEquals(emptyList(), licenses.filter { resource("licenses/$it") == null })
        assertEquals(emptyList(), listOf("MORPHE-NOTICE.txt", "MORPHE-LICENSE.txt", "dependencies/SOURCES.md") - licenses.toSet())
    }
}
