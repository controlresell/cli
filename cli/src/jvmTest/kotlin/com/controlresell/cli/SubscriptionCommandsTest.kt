package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SubscriptionCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val subscription = """{"state":"ACTIVE","currentPeriodEnd":"2026-11-01T00:00:00Z","cancelAt":"2026-11-01T00:00:00Z","billingInterval":"MONTH","renewalAmount":{"amount":"29.00","currency":"EUR"},"plans":[{"id":1,"name":"Business","quantity":1}],"limits":[{"name":"AI_LISTINGS","used":3,"included":100,"period":"MONTH"}],"features":[{"name":"AUTOMATIC_MESSAGES","included":true},{"name":"BULK_EDIT","included":false}]}"""

    @Test fun `get prints the state, the plans, the limits and the features included`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/subscription", body = subscription)
        val result = cli.run("subscription", "get")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "ACTIVE")
        assertContains(result.stdout, "Business x1")
        assertContains(result.stdout, "AI_LISTINGS 3/100 per MONTH")
        assertContains(result.stdout, "AUTOMATIC_MESSAGES")
        assertFalse("BULK_EDIT" in result.stdout)
        assertEquals("$subscription\n", cli.run("subscription", "get", "--json").stdout)
    }

    @Test fun `cancel sends the reason after a yes and nothing on a no`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/subscription/cancellation", body = subscription)
        val result = cli.run("subscription", "cancel", "--reason", "TOO_EXPENSIVE", "--comment", "Too much", stdin = "y")
        assertEquals(0, result.code, result.stderr)
        val sent = cli.requests.single().sentJson()
        assertEquals("TOO_EXPENSIVE", sent["reason"]!!.jsonPrimitive.content)
        assertEquals("Too much", sent["comment"]!!.jsonPrimitive.content)
        assertFalse("competitor" in sent)
        assertEquals(ExitCode.FAILURE, cli.run("subscription", "cancel", "--reason", "TOO_EXPENSIVE", stdin = "n").code)
        assertEquals(ExitCode.USAGE, cli.run("subscription", "cancel").code)
        assertEquals(1, cli.requests.size)
        assertEquals(0, cli.run("subscription", "cancel", "--reason", "OTHER", "--competitor", "X", "--missing-feature", "Y", "--yes").code)
    }

    @Test fun `undo-cancellation, pause and resume call their routes`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Delete, "/api/public/v1/subscription/cancellation", body = subscription)
        cli.on(HttpMethod.Put, "/api/public/v1/subscription/pause", body = subscription)
        cli.on(HttpMethod.Delete, "/api/public/v1/subscription/pause", body = subscription)
        assertEquals(0, cli.run("subscription", "undo-cancellation").code)
        assertEquals(0, cli.run("subscription", "pause", "--months", "2", "--yes").code)
        assertEquals(2L, cli.requests.last().sentJson()["months"]!!.jsonPrimitive.long)
        assertEquals(0, cli.run("subscription", "resume", "--yes").code)
        assertEquals(listOf(HttpMethod.Delete, HttpMethod.Put, HttpMethod.Delete), cli.requests.map { it.method })
        assertEquals(ExitCode.USAGE, cli.run("subscription", "pause", "--months", "3").code)
        assertEquals(ExitCode.USAGE, cli.run("subscription", "pause").code)
        assertEquals(ExitCode.USAGE, cli.run("subscription", "pause", "--months", "1").code)
        assertEquals(ExitCode.FAILURE, cli.run("subscription", "pause", "--months", "1", stdin = "n").code)
        assertEquals(ExitCode.FAILURE, cli.run("subscription", "resume", stdin = "n").code)
        assertEquals(3, cli.requests.size)
    }

    @Test fun `a refused pause exits with 7`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/subscription/pause", status = 409, body = CliHarness.error("subscriptions_not_pausable", "Not pausable"))
        val result = cli.run("subscription", "pause", "--months", "1", "--yes")
        assertEquals(ExitCode.REFUSED, result.code)
        assertContains(result.stderr, "subscriptions_not_pausable")
    }
}
