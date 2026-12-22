package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class ItemsAiCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val pending = """{"itemId":7,"analysisId":"ana_1","status":"PENDING"}"""
    private val settings = """{"instructions":"Short titles.","examplesSource":"TEXT","titleExamples":["Nike jacket"],"descriptionExamples":[],"leboncoinShortDescription":true}"""

    @Test fun `analyze sends the options with an idempotency key and prints the status`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/analysis", status = 202, body = pending)
        val result = cli.run("items", "analyze", "7", "--information", "Worn twice", "--auto-style", "--language", "FR", "--yes")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "PENDING")
        assertContains(result.stdout, "ana_1")
        val request = cli.requests.single()
        assertTrue(request.headers["Idempotency-Key"]!!.isNotBlank())
        val sent = request.sentJson()
        assertEquals("Worn twice", sent["information"]!!.jsonPrimitive.content)
        assertTrue(sent["autoStyle"]!!.jsonPrimitive.boolean)
        assertEquals("fr", sent["language"]!!.jsonPrimitive.content)
    }

    @Test fun `analyze asks before using an AI analysis and sends nothing without a yes`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("items", "analyze", "7").code)
        assertEquals(ExitCode.FAILURE, cli.run("items", "analyze", "7", stdin = "n").code)
        assertTrue(cli.requests.isEmpty())
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/analysis", status = 202, body = pending)
        assertEquals(0, cli.run("items", "analyze", "7", stdin = "y").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `analyze checks the language before anything is sent, and a missing language exits with 7`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("items", "analyze", "7", "--language", "xx").code)
        assertTrue(cli.requests.isEmpty())
        cli.on(HttpMethod.Post, "/api/public/v1/items/7/analysis", status = 422, body = CliHarness.error("item_analysis_language_required", "Which language?"))
        val result = cli.run("items", "analyze", "7", "--yes")
        assertEquals(ExitCode.REFUSED, result.code)
        assertContains(result.stderr, "item_analysis_language_required")
    }

    @Test fun `analysis prints where the analysis stands`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/items/7/analysis", body = """{"itemId":7,"status":"NONE"}""")
        val result = cli.run("items", "analysis", "7")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "NONE")
    }

    @Test fun `create-from-photos sends the photos in order`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/items/analysis", status = 201, body = pending)
        val result = cli.run("items", "create-from-photos", "--photo-id", "f_1", "--photo-id", "f_2", "--language", "en")
        assertEquals(0, result.code, result.stderr)
        assertEquals(listOf("f_1", "f_2"), cli.requests.single().sentJson()["photoIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(ExitCode.USAGE, cli.run("items", "create-from-photos").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `ai-analysis-settings get and update`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/items/ai-analysis-settings", body = settings)
        cli.on(HttpMethod.Put, "/api/public/v1/items/ai-analysis-settings", body = settings)
        val read = cli.run("items", "ai-analysis-settings", "get")
        assertEquals(0, read.code, read.stderr)
        assertContains(read.stdout, "Short titles.")
        assertContains(read.stdout, "Nike jacket")
        val written = cli.run("items", "ai-analysis-settings", "update", "--instructions", "Short titles.", "--examples-source", "text",
            "--title-example", "Nike jacket", "--leboncoin-short-description", "true")
        assertEquals(0, written.code, written.stderr)
        val sent = cli.requests.last().sentJson()
        assertEquals("TEXT", sent["examplesSource"]!!.jsonPrimitive.content)
        assertEquals(listOf("Nike jacket"), sent["titleExamples"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(sent["leboncoinShortDescription"]!!.jsonPrimitive.boolean)
        assertFalse("descriptionExamples" in sent)
        assertEquals(ExitCode.USAGE, cli.run("items", "ai-analysis-settings", "update", "--instructions", "x", "--examples-source", "SOMETHING").code)
        assertEquals(2, cli.requests.size)
    }
}
