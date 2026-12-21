package com.controlresell.cli.output

import com.controlresell.cli.printable
import com.controlresell.sdk.generated.infrastructure.HttpResponse
import com.github.ajalt.clikt.core.BaseCliktCommand
import io.ktor.client.statement.bodyAsText
import com.controlresell.sdk.generated.models.Money
import kotlin.time.Instant

/** A key-value sheet, keys aligned; empty values are skipped. */
internal fun sheet(vararg rows: Pair<String, String?>): String {
    val shown = rows.filter { !it.second.isNullOrEmpty() }
    val width = shown.maxOfOrNull { it.first.length } ?: 0
    return shown.joinToString("\n") { (key, value) -> key.padEnd(width) + "  " + printable(value.orEmpty()) }
}

internal fun money(value: Money?): String? = value?.let { "${printable(it.amount)} ${printable(it.currency)}" }

internal fun date(value: Instant?): String? = value?.toString()

/** An ISO-8601 instant with its offset, or a usage error naming [option]. */
internal fun parseInstant(option: String, value: String): Instant =
    try { Instant.parse(value) }
    catch (_: IllegalArgumentException) { throw com.github.ajalt.clikt.core.UsageError("$option must be an ISO-8601 instant with its offset, such as 2026-10-01T00:00:00Z.") }

/** The `--from` / `--to` window of a list: both parsed, `--to` after `--from`, or a usage error. */
internal fun window(from: String?, to: String?): Pair<Instant?, Instant?> {
    val start = from?.let { parseInstant("--from", it) }
    val end = to?.let { parseInstant("--to", it) }
    if (start != null && end != null && end <= start) throw com.github.ajalt.clikt.core.UsageError("--to must be after --from.")
    return start to end
}

private val AMOUNT = Regex("""\d+(\.\d{1,2})?""")
private val CURRENCY = Regex("[A-Za-z]{3}")

/** The languages of the app: the ones an account, its notifications and an AI analysis are written in. */
internal val LANGUAGES = setOf("de", "en", "es", "fr", "it", "nl", "pl", "pt")

/** A usage error unless [language] is one of [LANGUAGES] (or not given). */
internal fun checkLanguage(language: String?) {
    if (language != null && language.lowercase() !in LANGUAGES) throw com.github.ajalt.clikt.core.UsageError("--language must be one of ${LANGUAGES.joinToString(", ")}.")
}

/** A [Money] from a decimal amount with at most 2 decimals and a three-letter currency, or a usage error naming [option]. */
internal fun parseMoney(option: String, value: String, currency: String = "EUR"): Money {
    if (!AMOUNT.matches(value)) throw com.github.ajalt.clikt.core.UsageError("$option must be a decimal number with at most 2 decimals, such as 12.50.")
    if (!CURRENCY.matches(currency)) throw com.github.ajalt.clikt.core.UsageError("--currency must be a three-letter code such as EUR.")
    return Money(amount = value, currency = currency.uppercase())
}

/** Prints a response: the API's JSON as is with `--json`, else what [render] makes of the decoded body. */
internal suspend fun <T : Any> BaseCliktCommand<*>.show(response: HttpResponse<T>, json: Boolean, render: (T) -> String) {
    if (json) echo(response.response.bodyAsText().trim()) else echo(render(response.body()))
}

/** A flag value for a sheet. */
internal fun yesNo(value: Boolean?): String? = value?.let { if (it) "yes" else "no" }
