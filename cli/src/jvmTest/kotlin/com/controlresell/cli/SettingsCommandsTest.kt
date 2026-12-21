package com.controlresell.cli

import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SettingsCommandsTest {
    private fun signedIn() = CliHarness().apply { signIn() }
    private val goals = """{"monthlyRevenue":{"amount":"2500.00","currency":"EUR"},"dailyPublications":20,"updatedAt":"2026-10-01T10:00:00Z"}"""
    private val notifications = """{"switches":{"SOLD_ITEM":true,"NEW_MESSAGE":false},"dailyRecapHour":0,"accountIds":null}"""

    @Test fun `goals get prints the goals, and says when one is not set`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/goals", body = goals)
        val result = cli.run("goals", "get")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "2500.00 EUR")
        assertContains(result.stdout, "20")
        cli.on(HttpMethod.Get, "/api/public/v1/goals", body = "{}")
        assertContains(cli.run("goals", "get").stdout, "not set")
    }

    @Test fun `goals update sends only the goals given and checks their bounds`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Patch, "/api/public/v1/goals", body = goals)
        assertEquals(0, cli.run("goals", "update", "--monthly-revenue", "2500").code)
        val sent = cli.requests.single().sentJson()
        assertEquals("2500", sent["monthlyRevenue"]!!.jsonObject["amount"]!!.jsonPrimitive.content)
        assertEquals("EUR", sent["monthlyRevenue"]!!.jsonObject["currency"]!!.jsonPrimitive.content)
        assertFalse("dailyPublications" in sent)
        assertEquals(0, cli.run("goals", "update", "--daily-publications", "30").code)
        assertEquals(30L, cli.requests.last().sentJson()["dailyPublications"]!!.jsonPrimitive.long)
        assertEquals(ExitCode.USAGE, cli.run("goals", "update").code)
        assertEquals(ExitCode.USAGE, cli.run("goals", "update", "--daily-publications", "501").code)
        assertEquals(ExitCode.USAGE, cli.run("goals", "update", "--monthly-revenue", "0").code)
        assertEquals(ExitCode.USAGE, cli.run("goals", "update", "--monthly-revenue", "abc").code)
        assertEquals(2, cli.requests.size)
    }

    @Test fun `me update sends the fields given, and whoami shows the language`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Patch, "/api/public/v1/me", body = """{"id":42,"username":"vintage-shop","currency":"EUR","language":"fr"}""")
        val result = cli.run("me", "update", "--username", "vintage-shop", "--language", "FR")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "vintage-shop")
        assertContains(result.stdout, "fr")
        val sent = cli.requests.single().sentJson()
        assertEquals("vintage-shop", sent["username"]!!.jsonPrimitive.content)
        assertEquals("fr", sent["language"]!!.jsonPrimitive.content)
        assertEquals(ExitCode.USAGE, cli.run("me", "update").code)
        assertEquals(ExitCode.USAGE, cli.run("me", "update", "--username", "ab").code)
        assertEquals(ExitCode.USAGE, cli.run("me", "update", "--username", "café-shop").code)
        assertEquals(ExitCode.USAGE, cli.run("me", "update", "--language", "xx").code)
        assertEquals(1, cli.requests.size)
        cli.on(HttpMethod.Get, "/api/public/v1/me", body = """{"id":42,"username":"vintage-shop","currency":"EUR","language":"fr"}""")
        assertContains(cli.run("whoami").stdout, "Language")
    }

    @Test fun `notifications settings get prints the switches and the accounts`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Get, "/api/public/v1/notifications/settings", body = notifications)
        val result = cli.run("notifications", "settings", "get")
        assertEquals(0, result.code, result.stderr)
        assertContains(result.stdout, "NEW_MESSAGE")
        assertContains(result.stdout, "off")
        assertContains(result.stdout, "all")
    }

    @Test fun `notifications settings update sends a merge patch`() = runTest {
        val cli = signedIn()
        cli.on(HttpMethod.Patch, "/api/public/v1/notifications/settings", body = notifications)
        val result = cli.run("notifications", "settings", "update", "--switch", "SOLD_ITEM=false", "--switch", "NEW_MESSAGE=true", "--daily-recap-hour", "21", "--account", "a_1")
        assertEquals(0, result.code, result.stderr)
        val sent = cli.requests.single().sentJson()
        assertEquals(false, sent["switches"]!!.jsonObject["SOLD_ITEM"]!!.jsonPrimitive.boolean)
        assertEquals(true, sent["switches"]!!.jsonObject["NEW_MESSAGE"]!!.jsonPrimitive.boolean)
        assertEquals(21L, sent["dailyRecapHour"]!!.jsonPrimitive.long)
        assertEquals(listOf("a_1"), sent["accountIds"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(0, cli.run("notifications", "settings", "update", "--no-accounts").code)
        assertEquals(0, cli.requests.last().sentJson()["accountIds"]!!.jsonArray.size)
        assertFalse("switches" in cli.requests.last().sentJson())
    }

    @Test fun `notifications settings update refuses a typo before anything is sent`() = runTest {
        val cli = signedIn()
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--switch", "SOLD_ITEM").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--switch", "SOLD_ITEM=maybe").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--switch", "SOLD_ITEM=true", "--switch", "SOLD_ITEM=false").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--switch", "=true").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--daily-recap-hour", "18").code)
        assertEquals(ExitCode.USAGE, cli.run("notifications", "settings", "update", "--no-accounts", "--account", "a_1").code)
        assertTrue(cli.requests.isEmpty())
    }
}
