package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class ConversationsMoreCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val conversation = """{"id":"c_1","accountId":"a_1","unread":false,"pinned":false,"aiEnabled":false,"updatedAt":"2026-10-21T10:00:00Z"}"""
    private val answer = """{"id":"m_1","conversationId":"c_1","author":"SELLER","type":"OFFER","status":"SENT","createdAt":"2026-10-21T10:00:00Z","offer":{"id":"o_1","price":{"amount":"10.00","currency":"EUR"},"originalPrice":{"amount":"12.00","currency":"EUR"},"status":"ACCEPTED"}}"""
    private val extension = """{"state":"IN_PROGRESS","orderId":"ord_1"}"""

    @Test fun `conversations ai sends enabled and prints the conversation with its AI switch`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/conversations/c_1/ai", body = conversation)
        val result = cli.run("conversations", "ai", "c_1", "--enabled", "false")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "AI")
        assertContains(result.stdout, "off")
        assertFalse(cli.requests.single().sentJson()["enabled"]!!.jsonPrimitive.boolean)
        assertEquals(ExitCode.USAGE, cli.run("conversations", "ai", "c_1").code)
    }

    @Test fun `conversations items prints the items as a table`() = runTest {
        val cli = signedIn()
        val body = """{"data":[{"id":7,"name":"Blue jacket","sold":true,"transactionIds":["t_1","t_2"],"sku":"SKU-7","price":{"amount":"20.00","currency":"EUR"}}],"nextCursor":null}"""
        cli.on(HttpMethod.Get, "/api/public/v1/conversations/c_1/items", body = body)
        val result = cli.run("conversations", "items", "c_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Blue jacket")
        assertContains(result.stdout, "SKU-7")
        assertContains(result.stdout, "t_1, t_2")
        assertEquals("$body\n", cli.run("conversations", "items", "c_1", "--json").stdout)
    }

    @Test fun `accept-offer and decline-offer answer the offer after a yes`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/conversations/c_1/offers/o_1", body = answer)
        val accepted = cli.run("conversations", "accept-offer", "c_1", "o_1", stdin = "y")
        assertEquals(0, accepted.code, accepted.stderr)
        assertContains(accepted.stdout, "o_1")
        assertContains(accepted.stderr, "cannot be undone")
        assertTrue(cli.requests.single().sentJson()["accept"]!!.jsonPrimitive.boolean)
        assertEquals(0, cli.run("conversations", "decline-offer", "c_1", "o_1", "--yes").code)
        assertFalse(cli.requests.last().sentJson()["accept"]!!.jsonPrimitive.boolean)
    }

    @Test fun `an offer is not answered on a no, and a settled offer exits with 7`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/conversations/c_1/offers/o_1", status = 409, body = CliHarness.error("offer_not_pending", "Settled"))
        assertEquals(ExitCode.FAILURE, cli.run("conversations", "accept-offer", "c_1", "o_1", stdin = "n").code)
        assertTrue(cli.requests.isEmpty())
        val result = cli.run("conversations", "accept-offer", "c_1", "o_1", "--yes")
        assertEquals(ExitCode.REFUSED, result.code)
        assertContains(result.stderr, "offer_not_pending")
    }

    @Test fun `shipping-extension get prints the state`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/conversations/c_1/shipping-extension", body = extension)
        val result = cli.run("conversations", "shipping-extension", "get", "c_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "IN_PROGRESS")
        assertContains(result.stdout, "ord_1")
    }

    @Test fun `shipping-extension request sends the order with an idempotency key after a yes`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/conversations/c_1/shipping-extension", status = 202, body = extension)
        val result = cli.run("conversations", "shipping-extension", "request", "c_1", "--order", "ord_1", "--idempotency-key", "k-1", stdin = "yes")
        assertEquals(0, result.code, result.stderr)
        val request = cli.requests.single()
        assertEquals("ord_1", request.sentJson()["orderId"]!!.jsonPrimitive.content)
        assertEquals("k-1", request.headers["Idempotency-Key"])
        assertEquals(ExitCode.USAGE, cli.run("conversations", "shipping-extension", "request", "c_1").code)
        assertEquals(ExitCode.FAILURE, cli.run("conversations", "shipping-extension", "request", "c_1", "--order", "ord_1", stdin = "n").code)
        assertEquals(1, cli.requests.size)
    }
}
