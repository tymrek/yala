// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YaltConfigTest {
    @Test
    fun parsesVanityhostProfile() {
        val toml = """
            # Example YaLt profile for a vanityhost cluster
            title = "YaLt · example.com"
            ssh_host = "viewer@198.51.100.10"
            ssh_args = ["-i", "~/.ssh/viewer_ed25519"]
            wg_interface = "wg0"
            wg_unit = "wg-quick@wg0"
            heartbeat_remote = "logmon@198.51.100.11:defcon/heartbeat"
            heartbeat_key = "~/.ssh/logmon_ed25519"
            digest_file = "~/.local/state/vh-digest/latest.txt"

            [[tabs]]
            title = "Web · www"
            command = "weblog -w"
            mode = "stream"

            [[tabs]]
            title = "Attack check"
            command = "attackcheck 10"
            mode = "every"
            interval_secs = 60

            [[tabs]]
            title = "Raw stream"
            command = "tail -F /var/log/syslog"
            mode = "stream"
            append_lines_flag = false
        """.trimIndent()

        val cfg = YaltConfig.parseToml(toml).getOrThrow()
        assertEquals("YaLt · example.com", cfg.title)
        assertEquals("viewer@198.51.100.10", cfg.sshHost)
        assertTrue(cfg.requireVpn)
        assertEquals("wg0", cfg.wgInterface)
        assertEquals(3, cfg.tabs.size)
        assertEquals(TabMode.STREAM, cfg.tabs[0].mode)
        assertTrue(cfg.tabs[0].appendLinesFlag)
        assertEquals(TabMode.EVERY, cfg.tabs[1].mode)
        assertEquals(60, cfg.tabs[1].intervalSecs)
        assertFalse(cfg.tabs[2].appendLinesFlag)

        val ep = cfg.resolveEndpoint().getOrThrow()
        assertEquals("viewer", ep.user)
        assertEquals("198.51.100.10", ep.host)
        assertEquals(22, ep.port)
    }

    @Test
    fun honoursPortFromSshArgsOrHostPort() {
        val cfg1 = YaltConfig(
            sshHost = "viewer@10.20.0.1",
            sshArgs = listOf("-p", "2222"),
        )
        assertEquals(2222, cfg1.resolveEndpoint().getOrThrow().port)

        val cfg2 = YaltConfig(sshHost = "viewer@10.20.0.1:2200")
        val ep2 = cfg2.resolveEndpoint().getOrThrow()
        assertEquals("10.20.0.1", ep2.host)
        assertEquals(2200, ep2.port)
        assertEquals("[10.20.0.1]:2200", ep2.hostPortKey)
    }

    @Test
    fun rejectsUnknownKeys() {
        val bad = """
            title = "Test"
            ssh_host = "viewer@10.0.0.1"
            bogus_key = "nope"
        """.trimIndent()
        val res = YaltConfig.parseToml(bad)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()!!.message!!.contains("unknown config key"))
    }

    @Test
    fun roundTripsPresetToToml() {
        val original = YaltConfig.vanityhostPreset("viewer@10.120.0.1")
        val parsed = YaltConfig.parseToml(original.toToml()).getOrThrow()
        assertEquals(original.title, parsed.title)
        assertEquals(original.sshHost, parsed.sshHost)
        assertEquals(original.requireVpn, parsed.requireVpn)
        assertEquals(original.tabs, parsed.tabs)
    }
}
