package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class OrdersMoreCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val settings = """{"disableAutomaticLabelCreation":true,"dropOffType":"MAILBOX","titleType":"SKU"}"""

    @Test fun `label-settings get prints the three settings`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/orders/label-settings", body = settings)
        val result = cli.run("orders", "label-settings", "get")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "MAILBOX")
        assertContains(result.stdout, "SKU")
        assertEquals("$settings\n", cli.run("orders", "label-settings", "get", "--json").stdout)
    }

    @Test fun `label-settings update replaces the whole settings and checks the values first`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/orders/label-settings", body = settings)
        val result = cli.run("orders", "label-settings", "update", "--disable-automatic-label-creation", "true", "--drop-off-type", "mailbox", "--title-type", "sku")
        assertEquals(0, result.code, result.stderr)
        val sent = cli.requests.single().sentJson()
        assertTrue(sent["disableAutomaticLabelCreation"]!!.jsonPrimitive.boolean)
        assertEquals("MAILBOX", sent["dropOffType"]!!.jsonPrimitive.content)
        assertEquals("SKU", sent["titleType"]!!.jsonPrimitive.content)
        assertEquals(ExitCode.USAGE, cli.run("orders", "label-settings", "update", "--disable-automatic-label-creation", "true", "--drop-off-type", "DOOR", "--title-type", "SKU").code)
        assertEquals(ExitCode.USAGE, cli.run("orders", "label-settings", "update", "--disable-automatic-label-creation", "true", "--drop-off-type", "MAILBOX").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `invoice posts with an idempotency key and prints the invoice`() = runTest {
        val cli = signedIn()
        val body = """{"id":"inv_1","number":"2026-0042","orderId":"o_1","status":"DRAFT","issueDate":"2026-10-21T10:00:00Z","total":{"amount":"24.00","currency":"EUR"},"pdfUrl":"https://s3.test/inv.pdf"}"""
        cli.on(HttpMethod.Post, "/api/public/v1/orders/o_1/invoice", body = body)
        val result = cli.run("orders", "invoice", "o_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "2026-0042")
        assertContains(result.stdout, "24.00 EUR")
        assertTrue(cli.requests.single().headers["Idempotency-Key"]!!.isNotBlank())
        cli.on(HttpMethod.Post, "/api/public/v1/orders/o_2/invoice", status = 422, body = CliHarness.error("no_active_business_profile", "No profile"))
        assertEquals(ExitCode.REFUSED, cli.run("orders", "invoice", "o_2").code)
    }
}
