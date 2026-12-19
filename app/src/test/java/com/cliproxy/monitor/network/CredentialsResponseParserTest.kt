package com.cliproxy.monitor.network

import com.cliproxy.monitor.overview.CredentialAvailability
import com.cliproxy.monitor.overview.CredentialProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialsResponseParserTest {

    private val parser = CredentialsResponseParser()

    @Test
    fun `parses files wrapper with codex and antigravity credentials`() {
        val payload = """
            {
              "files": [
                {
                  "provider": "openai-codex",
                  "auth_index": "codex-01",
                  "email": "codex-user@example.com",
                  "status": "active",
                  "disabled": false,
                  "unavailable": false,
                  "id_token": {
                    "chatgpt_account_id": "acct_12345",
                    "plan_type": "plus"
                  }
                },
                {
                  "provider": "Antigravity",
                  "auth_index": 2,
                  "account": "ag-user@example.com",
                  "status": "unavailable",
                  "unavailable": true,
                  "attributes": {
                    "project_id": "cloud-proj-99"
                  }
                }
              ]
            }
        """.trimIndent()

        val result = parser.parse(payload)
        assertTrue(result is CredentialsParseResult.Success)
        val credentials = (result as CredentialsParseResult.Success).credentials
        assertEquals(2, credentials.size)

        val codex = credentials[0]
        assertEquals(CredentialProvider.CODEX, codex.provider)
        assertEquals("openai-codex", codex.rawProvider)
        assertEquals("codex-01", codex.authIndex)
        assertEquals("codex-user@example.com", codex.accountIdentity)
        assertEquals("active", codex.status)
        assertEquals(CredentialAvailability.AVAILABLE, codex.availability)
        assertEquals("acct_12345", codex.chatgptAccountId)
        assertEquals("plus", codex.planType)
        assertNull(codex.projectId)

        val antigravity = credentials[1]
        assertEquals(CredentialProvider.ANTIGRAVITY, antigravity.provider)
        assertEquals("Antigravity", antigravity.rawProvider)
        assertEquals("2", antigravity.authIndex)
        assertEquals("ag-user@example.com", antigravity.accountIdentity)
        assertEquals("unavailable", antigravity.status)
        assertEquals(CredentialAvailability.UNAVAILABLE, antigravity.availability)
        assertEquals("cloud-proj-99", antigravity.projectId)
    }

    @Test
    fun `parses credentials wrapper and bare top-level array`() {
        val credentialsWrapper = """
            {
              "credentials": [
                {
                  "provider": "CODEX",
                  "label": "Team Codex",
                  "disabled": true
                }
              ]
            }
        """.trimIndent()

        val bareArray = """
            [
              {
                "type": "codex",
                "name": "Fallback Name",
                "status": "disabled",
                "chatgpt_account_id": "acct_top",
                "id_token": null
              }
            ]
        """.trimIndent()

        val wrappedResult = parser.parse(credentialsWrapper) as CredentialsParseResult.Success
        assertEquals(1, wrappedResult.credentials.size)
        assertEquals(CredentialProvider.CODEX, wrappedResult.credentials[0].provider)
        assertEquals("Team Codex", wrappedResult.credentials[0].accountIdentity)
        assertEquals(CredentialAvailability.DISABLED, wrappedResult.credentials[0].availability)

        val arrayResult = parser.parse(bareArray) as CredentialsParseResult.Success
        assertEquals(1, arrayResult.credentials.size)
        assertEquals(CredentialProvider.CODEX, arrayResult.credentials[0].provider)
        assertEquals("Fallback Name", arrayResult.credentials[0].accountIdentity)
        assertEquals("acct_top", arrayResult.credentials[0].chatgptAccountId)
        assertEquals(CredentialAvailability.DISABLED, arrayResult.credentials[0].availability)
    }

    @Test
    fun `maps generic gemini vertex and gemini-cli to OTHER rather than ANTIGRAVITY`() {
        val payload = """
            {
              "credentials": [
                { "provider": "gemini", "id": "g-1" },
                { "provider": "vertex", "id": "v-1" },
                { "provider": "gemini-cli", "id": "gc-1" },
                { "provider": "antigravity", "id": "ag-1" }
              ]
            }
        """.trimIndent()

        val result = parser.parse(payload) as CredentialsParseResult.Success
        assertEquals(4, result.credentials.size)
        assertEquals(CredentialProvider.OTHER("gemini"), result.credentials[0].provider)
        assertEquals(CredentialProvider.OTHER("vertex"), result.credentials[1].provider)
        assertEquals(CredentialProvider.OTHER("gemini-cli"), result.credentials[2].provider)
        assertEquals(CredentialProvider.ANTIGRAVITY, result.credentials[3].provider)
    }

    @Test
    fun `missing or blank fields map to null and UNKNOWN availability`() {
        val payload = """
            {
              "files": [
                {
                  "provider": "codex",
                  "email": "   ",
                  "account": "",
                  "status": "  ",
                  "id_token": null,
                  "metadata": {
                    "project_id": "meta-proj"
                  }
                }
              ]
            }
        """.trimIndent()

        val result = parser.parse(payload) as CredentialsParseResult.Success
        val item = result.credentials.single()
        assertEquals(CredentialProvider.CODEX, item.provider)
        assertNull(item.authIndex)
        assertNull(item.accountIdentity)
        assertNull(item.status)
        assertEquals(CredentialAvailability.UNKNOWN, item.availability)
        assertEquals("meta-proj", item.projectId)
        assertNull(item.chatgptAccountId)
        assertNull(item.planType)
    }

    @Test
    fun `null files or credentials array parses as empty list`() {
        val nullFiles = parser.parse("""{"files": null}""") as CredentialsParseResult.Success
        assertTrue(nullFiles.credentials.isEmpty())

        val nullCredentials = parser.parse("""{"credentials": null}""") as CredentialsParseResult.Success
        assertTrue(nullCredentials.credentials.isEmpty())
    }

    @Test
    fun `malformed json or unrecognized object returns failure`() {
        assertTrue(parser.parse("") is CredentialsParseResult.Failure)
        assertTrue(parser.parse("{not valid json") is CredentialsParseResult.Failure)
        assertTrue(parser.parse("""{"unexpected": []}""") is CredentialsParseResult.Failure)
    }
}
