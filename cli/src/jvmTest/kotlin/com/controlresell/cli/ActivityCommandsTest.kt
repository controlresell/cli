package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ActivityCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val page = """{"data":[{"id":"e_1","kind":"PUBLICATION","status":"FAILED","at":"2026-10-21T10:00:00Z","accountId":"a_1","item":{"id":7,"title":"Blue jacket"},"failure":{"code":"listing_refused"}},{"id":"e_2","kind":"PRICE_DROP","status":"DONE","at":"2026-10-21T09:00:00Z","priceChange":{"from":{"amount":"12.00","currency":"EUR"},"to":{"amount":"10.00","currency":"EUR"}}}],"nextCursor":null}"""

    @Test fun `activity list sends the window, the kinds and the account, and prints a table`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/activity", body = page)
        val result = cli.run("activity", "list", "--from", "2026-10-20T00:00:00Z", "--to", "2026-10-22T00:00:00Z", "--kind", "PUBLICATION", "--kind", "PRICE_DROP", "--account", "a_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Blue jacket")
        assertContains(result.stdout, "listing_refused")
        assertContains(result.stdout, "12.00 EUR -> 10.00 EUR")
        val url = cli.requests.single().url
        assertEquals(listOf("PUBLICATION", "PRICE_DROP"), url.parameters.getAll("kinds"))
        assertEquals("a_1", url.parameters["accountId"])
        assertEquals("2026-10-20T00:00:00Z", url.parameters["from"])
    }

    @Test fun `activity list --json prints the page as is, and bad bounds send nothing`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/activity", body = page)
        assertEquals("$page\n", cli.run("activity", "list", "--json").stdout)
        assertEquals(ExitCode.USAGE, cli.run("activity", "list", "--from", "2026-10-22T00:00:00Z", "--to", "2026-10-21T00:00:00Z").code)
        assertEquals(ExitCode.USAGE, cli.run("activity", "list", "--from", "yesterday").code)
        assertEquals(1, cli.requests.size)
    }
}
