package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import java.nio.file.Files
import kotlin.test.*

class PurchasePricesCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private fun grid(text: String = """[{"allOf":[["shirt","t-shirt"]],"noneOf":["sport"],"price":{"amount":"3.00","currency":"EUR"},"name":"Shirts"}]""") =
        Files.createTempDirectory("controlresell-cli-grid-").resolve("rules.json").also { Files.writeString(it, text) }.toString()
    private val simulation = """{"items":10,"toWrite":{"sold":1,"unsold":4,"total":5},"alreadySet":{"sold":0,"unsold":2,"total":2},"unmatched":{"sold":0,"unsold":3,"total":3},"ambiguous":1,"rules":[{"rule":0,"name":"Shirts","price":{"amount":"3.00","currency":"EUR"},"toWrite":{"sold":1,"unsold":4,"total":5},"alreadySet":2,"examples":[{"id":1,"name":"Blue shirt","sold":false,"rules":[0]}]}],"ambiguousItems":[{"id":2,"name":"Sport shirt","sold":false,"rules":[0,1]}],"unmatchedItems":[{"id":3,"name":"Scarf","sold":true,"rules":[]}],"nextOffset":100}"""
    private val application = """{"written":1,"remaining":4,"items":[{"id":1,"name":"Blue shirt","sold":false,"rule":0,"after":{"amount":"3.00","currency":"EUR"}}],"skipped":[{"id":2,"reason":"ALREADY_SET"}],"errors":[]}"""

    @Test fun `simulate sends the grid and prints the totals, the rules and the lists`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/purchase-prices/simulate", body = simulation)
        val result = cli.run("items", "purchase-prices", "simulate", "--rules", grid(), "--offset", "0", "--limit", "50")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Shirts")
        assertContains(result.stdout, "Sport shirt")
        assertContains(result.stdout, "Scarf")
        assertContains(result.stdout, "100")
        val request = cli.requests.single()
        val sent = request.sentJson()
        assertEquals(listOf("shirt", "t-shirt"), sent["rules"]!!.jsonArray.single().jsonObject["allOf"]!!.jsonArray.single().jsonArray.map { it.jsonPrimitive.content })
        assertEquals(50L, sent["limit"]!!.jsonPrimitive.long)
    }

    @Test fun `the currency of a rule is sent in capitals`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/purchase-prices/simulate", body = simulation)
        val lower = grid("""[{"allOf":[["shirt"]],"price":{"amount":"3.00","currency":"eur"}}]""")
        assertEquals(0, cli.run("items", "purchase-prices", "simulate", "--rules", lower).code)
        assertEquals("EUR", cli.requests.single().sentJson()["rules"]!!.jsonArray.single().jsonObject["price"]!!.jsonObject["currency"]!!.jsonPrimitive.content)
    }

    @Test fun `apply writes the next batch, or the chosen items, with an idempotency key`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/purchase-prices/apply", body = application)
        val batch = cli.run("items", "purchase-prices", "apply", "--rules", grid(), "--batch-size", "200")
        assertEquals(0, batch.code, batch.stderr)
        assertContains(batch.stdout, "Remaining")
        assertContains(batch.stdout, "ALREADY_SET")
        assertTrue(cli.requests.single().headers["Idempotency-Key"]!!.isNotBlank())
        assertEquals(200L, cli.requests.single().sentJson()["batchSize"]!!.jsonPrimitive.long)
        assertEquals(0, cli.run("items", "purchase-prices", "apply", "--rules", grid(), "--item-id", "1", "--item-id", "2").code)
        assertEquals(listOf(1L, 2L), cli.requests.last().sentJson()["itemIds"]!!.jsonArray.map { it.jsonPrimitive.long })
    }

    @Test fun `a bad grid or bad bounds send nothing`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", "/nonexistent/rules.json").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", java.nio.file.Files.createTempDirectory("controlresell-cli-grid-").toString()).code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", grid("not json")).code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", grid("[]")).code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", grid("""[{"allOf":[],"price":{"amount":"3.00","currency":"EUR"}}]""")).code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", grid("""[{"allOf":[["shirt"]],"price":{"amount":"three","currency":"EUR"}}]""")).code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "simulate", "--rules", grid(), "--limit", "101").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "apply", "--rules", grid(), "--item-id", "1", "--batch-size", "10").code)
        assertEquals(ExitCode.USAGE, cli.run("items", "purchase-prices", "apply", "--rules", grid(), "--batch-size", "501").code)
        assertTrue(cli.requests.isEmpty())
    }
}
