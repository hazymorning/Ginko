package io.github.hazymorning.ginko.ha

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DiscoveredServerTest {
    @Test
    fun `announced local URL and location name are preferred`() {
        val attributes =
            mapOf(
                "location_name" to "Lake House",
                "internal_url" to "http://192.168.1.20:8123",
                "external_url" to "https://ha.example.org",
                "base_url" to "https://ha.example.org",
            )
        assertThat(discoveredServer("Home._home-assistant._tcp", attributes, listOf("192.168.1.21"), 8123))
            .isEqualTo(DiscoveredServer("Lake House", "http://192.168.1.20:8123"))
    }

    @Test
    fun `without a local URL the base URL and then the address are used`() {
        assertThat(
            discoveredServer(
                "Home",
                mapOf("internal_url" to "", "base_url" to "http://ha.lan:8123/"),
                emptyList(),
                8123,
            ),
        ).isEqualTo(DiscoveredServer("Home", "http://ha.lan:8123"))
        assertThat(discoveredServer("Home", emptyMap(), listOf("10.0.0.5"), 8124))
            .isEqualTo(DiscoveredServer("Home", "http://10.0.0.5:8124"))
    }

    @Test
    fun `nothing usable means no server`() {
        assertThat(discoveredServer("Home", mapOf("internal_url" to "not a url"), emptyList(), 8123)).isNull()
    }
}
