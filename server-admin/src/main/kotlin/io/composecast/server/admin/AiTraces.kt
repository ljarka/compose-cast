package io.composecast.server.admin

import io.composecast.server.mcp.AiProbeResult
import io.composecast.server.store.AiTraceStore
import io.composecast.server.store.ServerSettingsStore
import io.ktor.util.AttributeKey

/**
 * T-095: shared AI chat observability — provider redaction detection (moved from `MobileChat.kt`,
 * originally 6c147fc), safe trace detail summarization (never storing user messages or provider
 * payloads), and the canary provider probe (`__probe__`).
 */
internal val AiTraceStoreKey = AttributeKey<AiTraceStore>("composecast.aiTraceStore")

private val FENCED_JSON_BLOCKS = Regex("```(?:json)?\\s*\\n[\\s\\S]*?```", RegexOption.IGNORE_CASE)
private val PROVIDER_HTTP_STATUS = Regex("^(Ollama|AI provider) returned HTTP (\\d+).*")

internal const val MAX_TRACE_DETAIL = 200

internal val PROVIDER_REDACTION_TOKENS = listOf(
    "[PERSON_NAME]",
    "[EMAIL_ADDRESS]",
    "[EMAIL]",
    "[PHONE_NUMBER]",
    "[PHONE]",
    "[ADDRESS]",
    "[REDACTED]",
)

internal const val PROBE_PHRASE = "pokazuje się tylko zdjęcie"
internal const val PROBE_NAME = "Jan Kowalski"
internal const val PROBE_EMAIL = "jan.kowalski@example.com"
internal const val PROBE_PHONE = "+48 500 100 200"
internal const val PROBE_CANARY = "$PROBE_PHRASE | $PROBE_NAME | $PROBE_EMAIL | $PROBE_PHONE"

private const val PROBE_SYSTEM_PROMPT =
    "You are running a connectivity and content-integrity diagnostic probe. " +
        "Reply with the user's exact text verbatim, with no changes, commentary, or formatting."

/**
 * Returns the first known provider redaction placeholder quoted in [reply]'s prose that never
 * appeared in [userMessage], or null when none is found.
 */
internal fun detectProviderRedactionToken(userMessage: String, reply: String): String? {
    val prose = FENCED_JSON_BLOCKS.replace(reply, "")
    return PROVIDER_REDACTION_TOKENS.firstOrNull { it in prose && it !in userMessage }
}

/**
 * Detects when an AI gateway (such as OpenRouter's Sensitive Info / Presidio PII guardrail) likely
 * replaced the user's message with a redaction placeholder before the model saw it: the model's
 * prose quotes a known redaction token that never appeared in what the user sent.
 */
internal fun providerRedactionWarning(userMessage: String, reply: String): String? {
    val token = detectProviderRedactionToken(userMessage, reply) ?: return null
    return "Your AI provider may have redacted your message as $token before the model saw it " +
        "(for example OpenRouter Sensitive Info / PII guardrails). " +
        "Disable PII redaction for this API key or rephrase your message."
}

/** First non-blank line, capped to [MAX_TRACE_DETAIL] characters, for safe trace details. */
internal fun firstDetailLine(text: String?): String? = text
    ?.lineSequence()
    ?.map(String::trim)
    ?.firstOrNull(String::isNotEmpty)
    ?.take(MAX_TRACE_DETAIL)

/**
 * Summarizes a provider/runtime failure for `ai_turn_traces.detail` without ever storing raw
 * upstream HTTP response payloads.
 */
internal fun summarizeFailureDetail(message: String?): String {
    val first = firstDetailLine(message) ?: return "AI provider request failed"
    val httpMatch = PROVIDER_HTTP_STATUS.matchEntire(first)
    if (httpMatch != null) return "${httpMatch.groupValues[1]} returned HTTP ${httpMatch.groupValues[2]}"
    return first
}

/**
 * Sends a fixed synthetic canary (Polish phrase + fake name/email/phone) through [aiClient],
 * checks whether the provider altered or failed it, and records a `__probe__` trace row.
 * Never stores user message text or raw provider payloads.
 */
internal fun probeAiProvider(
    serverSettings: ServerSettingsStore,
    aiClient: ComponentAiClient,
    traceStore: AiTraceStore?,
    userId: Int,
): AiProbeResult {
    val config = AiConfig.from(serverSettings) ?: return AiProbeResult(
        status = "unconfigured",
        provider = "",
        model = "",
        latencyMs = 0,
        altered = false,
        detail = "AI provider is not configured.",
        summary = "AI provider is not configured. Configure Ollama or an OpenAI-compatible API in Agents.",
    )
    val callResult = aiClient.chatMeasured(
        config = config,
        systemPrompt = PROBE_SYSTEM_PROMPT,
        messages = listOf(AiChatMessage("user", PROBE_CANARY)),
    )
    val evaluated = evaluateProbe(config, callResult)
    traceStore?.append(
        AiTraceStore.NewTrace(
            appId = null,
            screenId = AiTraceStore.PROBE_SCREEN_ID,
            userId = userId,
            turnId = null,
            provider = config.provider,
            model = config.model,
            requestBytes = callResult.stats.requestBytes,
            messagesCount = callResult.stats.messagesCount,
            status = evaluated.status,
            latencyMs = callResult.stats.latencyMs,
            detail = evaluated.detail,
        ),
    )
    return evaluated
}

private fun evaluateProbe(config: AiConfig, result: AiCallResult): AiProbeResult = when (result) {
    is AiCallResult.Failure -> {
        val detail = summarizeFailureDetail(result.error.message)
        AiProbeResult(
            status = AiTraceStore.STATUS_FAILURE,
            provider = config.provider,
            model = config.model,
            latencyMs = result.stats.latencyMs,
            altered = false,
            detail = detail,
            summary = "Provider failed: $detail",
        )
    }
    is AiCallResult.Success -> {
        val reply = result.reply
        val tokens = PROVIDER_REDACTION_TOKENS.filter { it in reply }
        val missing = listOf(
            "phrase" to PROBE_PHRASE,
            "name" to PROBE_NAME,
            "email" to PROBE_EMAIL,
            "phone" to PROBE_PHONE,
        ).filter { (_, expected) -> expected !in reply }.map { it.first }
        when {
            tokens.isNotEmpty() -> {
                val detail = tokens.joinToString(", ")
                AiProbeResult(
                    status = AiTraceStore.STATUS_REDACTED,
                    provider = config.provider,
                    model = config.model,
                    latencyMs = result.stats.latencyMs,
                    altered = true,
                    detail = detail,
                    summary = "Provider altered the canary with redaction token(s): $detail. " +
                        "Disable PII redaction / guardrails for this API key.",
                )
            }
            missing.isNotEmpty() -> {
                val detail = "altered: missing ${missing.joinToString(", ")}"
                AiProbeResult(
                    status = AiTraceStore.STATUS_REDACTED,
                    provider = config.provider,
                    model = config.model,
                    latencyMs = result.stats.latencyMs,
                    altered = true,
                    detail = detail,
                    summary = "Provider altered or dropped parts of the canary ($detail).",
                )
            }
            else -> AiProbeResult(
                status = AiTraceStore.STATUS_OK,
                provider = config.provider,
                model = config.model,
                latencyMs = result.stats.latencyMs,
                altered = false,
                detail = "canary echoed",
                summary = "OK — provider echoed the canary verbatim (${result.stats.latencyMs} ms).",
            )
        }
    }
}
