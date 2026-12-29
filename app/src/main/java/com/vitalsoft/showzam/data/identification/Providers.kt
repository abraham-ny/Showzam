package com.vitalsoft.showzam.data.identification

import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.network.Gateway
import com.vitalsoft.showzam.core.network.http
import com.vitalsoft.showzam.core.network.send
import okhttp3.Request

/** Primary: Wyzie POST /identify, which takes up to 20 lines at once. */
class WyzieIdentifyProvider(private val gateway: Gateway) : DialogueIdentificationProvider {
    override val id = Wyzie.IDENTIFY

    override suspend fun identify(lines: List<String>): ProviderResult {
        val reply = gateway.identify(lines) ?: return ProviderResult.Failure(FailureKind.CONFIGURATION)
        return Wyzie.parseIdentify(reply.status, reply.body)
    }
}

/** Fallback: Wyzie GET /quote, one line per request, on the longest three lines. */
class WyzieQuoteProvider(private val gateway: Gateway) : DialogueIdentificationProvider {
    override val id = Wyzie.QUOTE

    override suspend fun identify(lines: List<String>): ProviderResult {
        val results = lines.sortedByDescending { it.length }.take(3).map { line ->
            val reply = gateway.quote(line) ?: return ProviderResult.Failure(FailureKind.CONFIGURATION)
            Wyzie.parseQuote(reply.status, reply.body)
        }
        val hits = results.filterIsInstance<ProviderResult.Success>().map { it.candidates }
        if (hits.isNotEmpty()) return ProviderResult.Success(Wyzie.combineQuotes(hits))
        return results.firstOrNull { (it as ProviderResult.Failure).kind != FailureKind.NO_MATCH }
            ?: ProviderResult.Failure(FailureKind.NO_MATCH)
    }
}

/** Fallback: reads Yarn's public search page for the two longest lines. Identifies titles only. */
class YarnProvider : DialogueIdentificationProvider {
    override val id = Yarn.ID

    override suspend fun identify(lines: List<String>): ProviderResult {
        val results = lines.sortedByDescending { it.length }.take(2).map { line ->
            // Identifies itself honestly; if the site refuses, the breaker backs off.
            val request = Request.Builder().url(Yarn.searchUrl(line))
                .header("User-Agent", "Showzam/${BuildConfig.VERSION_NAME} (Android)").build()
            val reply = http.send(request)
            Yarn.parse(reply.status, reply.body, line)
        }
        val hits = results.filterIsInstance<ProviderResult.Success>().map { it.candidates }
        if (hits.isNotEmpty()) return ProviderResult.Success(Wyzie.combineQuotes(hits))
        return results.firstOrNull { (it as ProviderResult.Failure).kind != FailureKind.NO_MATCH }
            ?: ProviderResult.Failure(FailureKind.NO_MATCH)
    }
}
