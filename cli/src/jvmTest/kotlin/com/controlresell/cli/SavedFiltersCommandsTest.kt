package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SavedFiltersCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val filter = """{"id":"flt_1","criteria":{"platforms":["VINTED"],"estimatedPrice":{"min":{"amount":"5.00","currency":"EUR"}}}}"""

    @Test fun `list prints the criteria of each filter and paginates`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/saved-filters", body = """{"data":[$filter],"nextCursor":"c2"}""")
        val result = cli.run("saved-filters", "list", "--limit", "1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "flt_1")
        assertContains(result.stdout, "VINTED")
        assertContains(result.stderr, "--cursor c2")
    }

    @Test fun `create sends the criteria with an idempotency key`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/saved-filters", status = 201, body = filter)
        val result = cli.run("saved-filters", "create", "--platform", "VINTED", "--transaction-type", "sale", "--min-price", "5", "--max-price", "50",
            "--category-id", "10", "--category-id", "11", "--min-favorites", "3", "--sold-from", "2026-01-01T00:00:00Z", "--time-range", "08:00-12:00")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "flt_1")
        val request = cli.requests.single()
        assertTrue(request.headers["Idempotency-Key"]!!.isNotBlank())
        val criteria = request.sentJson()["criteria"]!!.jsonObject
        assertEquals(listOf("VINTED"), criteria["platforms"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("SALE", criteria["transactionType"]!!.jsonPrimitive.content)
        assertEquals("5", criteria["estimatedPrice"]!!.jsonObject["min"]!!.jsonObject["amount"]!!.jsonPrimitive.content)
        assertEquals("50", criteria["estimatedPrice"]!!.jsonObject["max"]!!.jsonObject["amount"]!!.jsonPrimitive.content)
        assertEquals(listOf(10L, 11L), criteria["categoryIds"]!!.jsonArray.map { it.jsonPrimitive.long })
        assertEquals(3L, criteria["favoritesCount"]!!.jsonObject["min"]!!.jsonPrimitive.long)
        assertEquals("2026-01-01T00:00:00Z", criteria["sellingDate"]!!.jsonObject["from"]!!.jsonPrimitive.content)
        assertEquals("08:00", criteria["timeRanges"]!!.jsonArray.single().jsonObject["from"]!!.jsonPrimitive.content)
        assertEquals("12:00", criteria["timeRanges"]!!.jsonArray.single().jsonObject["to"]!!.jsonPrimitive.content)
        assertFalse("brandIds" in criteria)
    }

    @Test fun `create and update refuse an empty or a wrong filter before anything is sent`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--transaction-type", "GIFT").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--min-price", "abc").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--min-favorites", "5", "--max-favorites", "2").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--min-price", "50", "--max-price", "10").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--sold-from", "2026-02-01T00:00:00Z", "--sold-to", "2026-01-01T00:00:00Z").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "create", "--time-range", "8-12").code)
        assertEquals(ExitCode.USAGE, cli.run("saved-filters", "update", "flt_1").code)
        assertTrue(cli.requests.isEmpty())
    }

    @Test fun `update replaces the criteria of a filter`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/saved-filters/flt_1", body = filter)
        val result = cli.run("saved-filters", "update", "flt_1", "--platform", "LEBONCOIN", "--brand-id", "53")
        assertEquals(0, result.code, result.stderr)
        val criteria = cli.requests.single().sentJson()["criteria"]!!.jsonObject
        assertEquals(listOf("LEBONCOIN"), criteria["platforms"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf(53L), criteria["brandIds"]!!.jsonArray.map { it.jsonPrimitive.long })
    }

    @Test fun `delete deletes after a yes, and a missing filter exits with 4`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Delete, "/api/public/v1/saved-filters/flt_1", status = 204, body = "")
        cli.on(HttpMethod.Delete, "/api/public/v1/saved-filters/flt_2", status = 404, body = CliHarness.error("saved_filter_not_found", "No such filter"))
        val result = cli.run("saved-filters", "delete", "flt_1", stdin = "y")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Deleted saved filter flt_1.")
        assertEquals(ExitCode.FAILURE, cli.run("saved-filters", "delete", "flt_1", stdin = "n").code)
        assertEquals(4, cli.run("saved-filters", "delete", "flt_2", "--yes").code)
        assertEquals(2, cli.requests.size)
    }
}
