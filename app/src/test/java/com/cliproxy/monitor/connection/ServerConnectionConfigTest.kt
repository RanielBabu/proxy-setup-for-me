package com.cliproxy.monitor.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConnectionConfigTest {

    @Test
    fun `baseUrl formats http and https urls without trailing slash`() {
        val httpConfig = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = "100.98.138.66",
            port = 8317,
        )
        assertEquals("http://100.98.138.66:8317", httpConfig.baseUrl())

        val httpsConfig = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTPS,
            host = "proxy.tailnet.ts.net",
            port = 443,
        )
        assertEquals("https://proxy.tailnet.ts.net:443", httpsConfig.baseUrl())
    }

    @Test
    fun `baseUrl brackets ipv6 host when unbracketed`() {
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = "fd7a:115c:a1e0::1",
            port = 8317,
        )

        assertEquals("http://[fd7a:115c:a1e0::1]:8317", config.baseUrl())
    }

    @Test
    fun `validate trims host and strips trailing slash`() {
        val result = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "  100.98.138.66/  ",
            rawPort = " 8317 ",
        )

        assertTrue(result is ConnectionValidationResult.Valid)
        val valid = result as ConnectionValidationResult.Valid
        assertEquals(ConnectionScheme.HTTP, valid.config.scheme)
        assertEquals("100.98.138.66", valid.config.host)
        assertEquals(8317, valid.config.port)
        assertEquals("http://100.98.138.66:8317", valid.config.baseUrl())
    }

    @Test
    fun `validate extracts scheme host and port from pasted full url`() {
        val result = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "https://100.98.138.66:9443/v8/management/",
            rawPort = "8317",
        )

        assertTrue(result is ConnectionValidationResult.Valid)
        val valid = result as ConnectionValidationResult.Valid
        assertEquals(ConnectionScheme.HTTPS, valid.config.scheme)
        assertEquals("100.98.138.66", valid.config.host)
        assertEquals(9443, valid.config.port)
        assertEquals("https://100.98.138.66:9443", valid.config.baseUrl())
    }

    @Test
    fun `validate extracts host and port when host includes colon port`() {
        val result = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "100.98.138.66:9001",
            rawPort = "8317",
        )

        assertTrue(result is ConnectionValidationResult.Valid)
        val valid = result as ConnectionValidationResult.Valid
        assertEquals("100.98.138.66", valid.config.host)
        assertEquals(9001, valid.config.port)
    }

    @Test
    fun `validate rejects blank host and host with spaces`() {
        val blankResult = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "   ",
            rawPort = "8317",
        )
        assertTrue(blankResult is ConnectionValidationResult.Invalid)
        val blankInvalid = blankResult as ConnectionValidationResult.Invalid
        assertTrue(blankInvalid.hostError != null)
        assertNull(blankInvalid.portError)

        val spaceResult = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "100.98. 138.66",
            rawPort = "8317",
        )
        assertTrue(spaceResult is ConnectionValidationResult.Invalid)
        assertTrue((spaceResult as ConnectionValidationResult.Invalid).hostError != null)
    }

    @Test
    fun `validate rejects invalid ports and unsupported schemes`() {
        listOf("", "0", "-1", "65536", "abc").forEach { badPort ->
            val result = ConnectionValidation.validate(
                scheme = ConnectionScheme.HTTP,
                rawHost = "100.98.138.66",
                rawPort = badPort,
            )
            assertTrue("Expected invalid for port '$badPort'", result is ConnectionValidationResult.Invalid)
            val invalid = result as ConnectionValidationResult.Invalid
            assertTrue("Expected portError for '$badPort'", invalid.portError != null)
        }

        val ftpResult = ConnectionValidation.validate(
            scheme = ConnectionScheme.HTTP,
            rawHost = "ftp://100.98.138.66:8317",
            rawPort = "8317",
        )
        assertTrue(ftpResult is ConnectionValidationResult.Invalid)
        assertTrue((ftpResult as ConnectionValidationResult.Invalid).hostError != null)
    }
}
