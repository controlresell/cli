package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AccountsMoreCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val promotion = """{"accountId":"a_1","active":false,"auto":true,"autoAllowed":true,"pending":false,"canBuy":true,"history":[{"source":"AUTO","status":"ENDED","requestedAt":"2026-09-01T10:00:00Z","paidPrice":{"amount":"3.00","currency":"EUR"}}]}"""

    @Test fun `accounts delete sends the name it was given after a yes`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Delete, "/api/public/v1/accounts/a_1", status = 204, body = "")
        val result = cli.run("accounts", "delete", "a_1", "--name", "My shop", stdin = "y")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Deleted account a_1.")
        assertContains(result.stderr, "cannot be undone")
        assertEquals("My shop", cli.requests.single().url.parameters["name"])
    }

    @Test fun `accounts delete does nothing on a no or without --name, and a mismatch exits with 7`() = runTest {
        val no = signedIn()
        no.on(HttpMethod.Delete, "/api/public/v1/accounts/a_1", status = 204, body = "")
        assertEquals(ExitCode.FAILURE, no.run("accounts", "delete", "a_1", "--name", "x", stdin = "n").code)
        assertEquals(ExitCode.USAGE, no.run("accounts", "delete", "a_1").code)
        assertEquals(ExitCode.USAGE, no.run("accounts", "delete", "a_1", "--name", " ", "--yes").code)
        assertTrue(no.requests.isEmpty())
        val mismatch = signedIn()
        mismatch.on(HttpMethod.Delete, "/api/public/v1/accounts/a_1", status = 422, body = CliHarness.error("account_name_mismatch", "Wrong name"))
        val result = mismatch.run("accounts", "delete", "a_1", "--name", "Other", "--yes")
        assertEquals(ExitCode.REFUSED, result.code)
        assertContains(result.stderr, "account_name_mismatch")
    }

    @Test fun `accounts unlock and lift-restriction call their routes, and a refusal exits with 7`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Delete, "/api/public/v1/accounts/a_1/lock", status = 204, body = "")
        cli.on(HttpMethod.Delete, "/api/public/v1/accounts/a_1/restriction", status = 409, body = CliHarness.error("account_not_restricted", "Not restricted"))
        val unlocked = cli.run("accounts", "unlock", "a_1")
        assertEquals(0, unlocked.code, unlocked.stderr)
        assertContains(unlocked.stdout, "Unlocked account a_1.")
        val lifted = cli.run("accounts", "lift-restriction", "a_1")
        assertEquals(ExitCode.REFUSED, lifted.code)
        assertContains(lifted.stderr, "account_not_restricted")
        assertEquals(listOf("/api/public/v1/accounts/a_1/lock", "/api/public/v1/accounts/a_1/restriction"), cli.requests.map { it.url.encodedPath })
    }

    @Test fun `accounts closet-promotion prints a sheet with its history, or the JSON as is`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/accounts/a_1/closet-promotion", body = promotion)
        val result = cli.run("accounts", "closet-promotion", "a_1")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "Automatic")
        assertContains(result.stdout, "History")
        assertContains(result.stdout, "3.00 EUR")
        assertEquals("$promotion\n", cli.run("accounts", "closet-promotion", "a_1", "--json").stdout)
    }

    @Test fun `accounts closet-promotion-auto sends enabled, and a refusal exits with 7`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Put, "/api/public/v1/accounts/a_1/closet-promotion/auto", body = promotion)
        assertEquals(0, cli.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "true", "--yes").code)
        assertTrue(cli.requests.single().sentJson()["enabled"]!!.jsonPrimitive.boolean)
        assertEquals(ExitCode.USAGE, cli.run("accounts", "closet-promotion-auto", "a_1").code)
        assertEquals(ExitCode.USAGE, cli.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "maybe").code)
        val off = signedIn()
        off.on(HttpMethod.Put, "/api/public/v1/accounts/a_1/closet-promotion/auto", body = promotion)
        assertEquals(0, off.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "false").code)
        assertFalse(off.requests.single().sentJson()["enabled"]!!.jsonPrimitive.boolean)
        val asked = signedIn()
        assertEquals(ExitCode.USAGE, asked.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "true").code)
        assertEquals(ExitCode.FAILURE, asked.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "true", stdin = "n").code)
        assertTrue(asked.requests.isEmpty())
        val refused = signedIn()
        refused.on(HttpMethod.Put, "/api/public/v1/accounts/a_1/closet-promotion/auto", status = 409, body = CliHarness.error("closet_promotion_auto_requires_business", "Business plan"))
        assertEquals(ExitCode.REFUSED, refused.run("accounts", "closet-promotion-auto", "a_1", "--enabled", "true", "--yes").code)
    }
}
