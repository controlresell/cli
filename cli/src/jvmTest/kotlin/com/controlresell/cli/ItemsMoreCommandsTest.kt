package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class ItemsMoreCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val action = """{"itemId":7,"action":"UPDATE","accountIds":["a_1"],"scheduledAt":"2026-10-21T10:00:00Z"}"""
    private val estimation = """{"itemId":7,"estimation":{"listingPrice":{"amount":"12.00","currency":"EUR"},"netPrice":{"amount":"11.00","currency":"EUR"},"fromModel":true,"evaluatedPrice":{"amount":"12.50","currency":"EUR"},"priceRange":{"min":{"amount":"10.00","currency":"EUR"},"max":{"amount":"15.00","currency":"EUR"}},"saleProbability30d":0.62}}"""

    @Test fun `cancel sends the action and the accounts and prints how many steps were canceled`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/cancel", body = """{"itemId":7,"action":"PUBLISH","accountIds":["a_1"],"canceled":2}""")
        val result = cli.run("items", "cancel", "7", "--action", "publish", "--account", "a_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Canceled")
        val request = cli.requests.single()
        assertEquals("PUBLISH", request.sentJson()["action"]!!.jsonPrimitive.content)
        assertEquals(listOf("a_1"), request.sentJson()["accountIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(request.headers["Idempotency-Key"]!!.isNotBlank())
        assertEquals(ExitCode.USAGE, cli.run("items", "cancel", "7", "--action", "MOVE", "--account", "a_1").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "cancel", "7", "--action", "PUBLISH").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "cancel", "7", "--action", "PUBLISH", "--account", "a_1", "--account", "a_1").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `history is paginated like the other lists`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/items/7/history", body = """{"data":[{"id":"h_1","itemId":7,"type":"PUBLISH","createdAt":"2026-10-01T10:00:00Z","accountId":"a_1","platform":"VINTED","failure":{"code":"listing_refused"}}],"nextCursor":"c2"}""")
        val result = cli.run("items", "history", "7", "--limit", "1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "PUBLISH")
        assertContains(result.stdout, "listing_refused")
        assertContains(result.stderr, "--cursor c2")
        assertEquals("1", cli.requests.single().url.parameters["limit"])
    }

    @Test fun `delete-listing asks first, then takes the listing off and prints what was scheduled`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Delete, "/api/public/v1/items/7/listings/l_1", status = 202, body = action.replace("UPDATE", "DELETE"))
        val result = cli.run("items", "delete-listing", "7", "l_1", stdin = "y")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "DELETE")
        assertEquals(ExitCode.FAILURE, cli.run("items", "delete-listing", "7", "l_1", stdin = "n").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "delete-listing", "7", "l_1").code)
        assertEquals(1, cli.requests.size)
        cli.on(HttpMethod.Delete, "/api/public/v1/items/7/listings/l_2", status = 409, body = CliHarness.error("listing_not_online", "Not online"))
        assertEquals(ExitCode.REFUSED, cli.run("items", "delete-listing", "7", "l_2", "--yes").code)
    }

    @Test fun `platform-listing sets the price of one marketplace and checks it first`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Patch, "/api/public/v1/items/7/platform-listings/VINTED", body = """{"platform":"VINTED","price":{"amount":"12.50","currency":"EUR"}}""")
        val result = cli.run("items", "platform-listing", "7", "vinted", "--price", "12.50")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "12.50 EUR")
        assertEquals("12.50", cli.requests.single().sentJson()["price"]!!.jsonObject["amount"]!!.jsonPrimitive.content)
        assertEquals(ExitCode.USAGE, cli.run("items", "platform-listing", "7", "VINTED", "--price", "abc").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "platform-listing", "7", "VINTED", "--price", "0").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "platform-listing", "7", "VINTED", "--price", "30001").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "platform-listing", "7", "VINTED").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "platform-listing", "7", "AMAZON", "--price", "12.50").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `price-estimation get prints the suggested price, or says there is none`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/items/7/price-estimation", body = estimation)
        cli.on(HttpMethod.Get, "/api/public/v1/items/8/price-estimation", body = """{"itemId":8}""")
        val result = cli.run("items", "price-estimation", "get", "7")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "12.00 EUR")
        assertContains(result.stdout, "62 %")
        assertContains(cli.run("items", "price-estimation", "get", "8").stdout, "nothing to suggest")
    }

    @Test fun `price-estimation simulate sends only the values it was given`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/price-estimation/simulate", body = estimation)
        val result = cli.run("items", "price-estimation", "simulate", "7", "--brand-id", "53", "--color-id", "1", "--color-id", "3", "--photo-count", "4", "--estimated-price", "20")
        assertEquals(0, result.code, result.stderr)
        val sent = cli.requests.single().sentJson()
        assertEquals(53L, sent["brandId"]!!.jsonPrimitive.long)
        assertEquals(listOf(1L, 3L), sent["colorIds"]!!.jsonArray.map { it.jsonPrimitive.long })
        assertEquals("20", sent["estimatedPrice"]!!.jsonObject["amount"]!!.jsonPrimitive.content)
        assertFalse("name" in sent)
        assertEquals(ExitCode.USAGE, cli.run("items", "price-estimation", "simulate", "7", "--purchase-price", "x").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `update-listings sends the options, the schedule and an idempotency key`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/update-listings", status = 202, body = action)
        val result = cli.run("items", "update-listings", "7", "--account", "a_1", "--include-text", "--scheduled-at", "2026-11-02T10:00:00Z")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "UPDATE")
        val request = cli.requests.single()
        assertTrue(request.headers["Idempotency-Key"]!!.isNotBlank())
        val sent = request.sentJson()
        assertEquals(listOf("a_1"), sent["accountIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(sent["includeText"]!!.jsonPrimitive.boolean)
        assertFalse("includePrice" in sent)
        assertEquals("2026-11-02T10:00:00Z", sent["scheduledAt"]!!.jsonPrimitive.content)
        assertEquals(ExitCode.USAGE, cli.run("items", "update-listings", "7", "--scheduled-at", "tomorrow").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "update-listings", "7", "--account", "a_1", "--account", "a_1").code)
        assertEquals(1, cli.requests.size)
    }
}
