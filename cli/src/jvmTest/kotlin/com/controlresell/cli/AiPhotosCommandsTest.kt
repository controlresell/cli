package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AiPhotosCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val photo = """{"id":"p_1","itemId":7,"sourceFileId":"f_1","type":"CUTOUT","credits":2,"status":"DELIVERED","aiGenerated":true,"conditionChecked":true,"createdAt":"2026-10-21T10:00:00Z","photo":{"id":"f_2","url":"https://s3.test/ai.jpg","createdAt":"2026-10-21T10:01:00Z"}}"""

    @Test fun `list needs the item, sends it and paginates`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/ai-photos", body = """{"data":[$photo],"nextCursor":"c2"}""")
        assertEquals(ExitCode.USAGE, cli.run("ai-photos", "list").code)
        val result = cli.run("ai-photos", "list", "--item", "7", "--limit", "1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "p_1")
        assertContains(result.stdout, "CUTOUT")
        assertContains(result.stderr, "--cursor c2")
        assertEquals("7", cli.requests.single().url.parameters["itemId"])
    }

    @Test fun `get prints a sheet, and a missing photo exits with 4`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/ai-photos/p_1", body = photo)
        cli.on(HttpMethod.Get, "/api/public/v1/ai-photos/p_2", status = 404, body = CliHarness.error("ai_photo_not_found", "No such photo"))
        val ok = cli.run("ai-photos", "get", "p_1")
        assertEquals(0, ok.code, ok.stderr)
        assertContains(ok.stdout, "DELIVERED")
        assertContains(ok.stdout, "https://s3.test/ai.jpg")
        assertEquals(4, cli.run("ai-photos", "get", "p_2").code)
    }

    @Test fun `create sends the request with an idempotency key`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos", status = 202, body = photo.replace("DELIVERED", "SENT"))
        val result = cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT", "--instructions", "White background", "--idempotency-key", "k-1", "--yes")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "SENT")
        val request = cli.requests.single()
        assertEquals("k-1", request.headers["Idempotency-Key"])
        val sent = request.sentJson()
        assertEquals(7L, sent["itemId"]!!.jsonPrimitive.long)
        assertEquals("f_1", sent["sourceFileId"]!!.jsonPrimitive.content)
        assertEquals("White background", sent["instructions"]!!.jsonPrimitive.content)
        assertFalse("backgroundId" in sent)
        assertEquals(ExitCode.USAGE, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--yes").code)
    }

    @Test fun `create asks before debiting credits and sends nothing without a yes`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT").code)
        assertEquals(ExitCode.FAILURE, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT", stdin = "n").code)
        assertTrue(cli.requests.isEmpty())
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos", status = 202, body = photo)
        assertEquals(0, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT", stdin = "y").code)
        assertEquals(1, cli.requests.size)
    }

    @Test fun `a lack of credits exits with 5 and a missing consent with 7`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos", status = 402, body = CliHarness.error("ai_photos_not_enough_credits", "Not enough credits"))
        assertEquals(5, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT", "--yes").code)
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos", status = 409, body = CliHarness.error("ai_photos_consent_required", "Consent"))
        assertEquals(ExitCode.REFUSED, cli.run("ai-photos", "create", "--item", "7", "--source-file", "f_1", "--type", "CUTOUT", "--yes").code)
    }

    @Test fun `keep and discard post to their routes with an idempotency key`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos/p_1/keep", body = photo)
        cli.on(HttpMethod.Post, "/api/public/v1/ai-photos/p_1/discard", body = photo)
        assertEquals(0, cli.run("ai-photos", "keep", "p_1").code)
        assertEquals(0, cli.run("ai-photos", "discard", "p_1", "--idempotency-key", "k-2").code)
        assertTrue(cli.requests[0].headers["Idempotency-Key"]!!.isNotBlank())
        assertEquals("k-2", cli.requests[1].headers["Idempotency-Key"])
    }

    @Test fun `offer prints the types with their price and the consent`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/ai-photos/offer", body = """{"types":[{"type":"CUTOUT","credits":2,"aiGenerated":true,"worn":false,"available":true}],"consentGiven":false}""")
        val result = cli.run("ai-photos", "offer")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "CUTOUT")
        assertContains(result.stdout, "accepted: no")
    }

    @Test fun `republication-backgrounds lists the backgrounds`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/ai-photos/republication-backgrounds", body = """{"data":[{"id":"bg_1","name":"Wooden floor","imageUrl":"https://s3.test/bg.jpg","category":"floor"}],"nextCursor":null}""")
        val result = cli.run("ai-photos", "republication-backgrounds", "--all")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Wooden floor")
        assertContains(result.stdout, "https://s3.test/bg.jpg")
    }
}
