package com.example.model

enum class AiProviderPreset(
    val displayName: String,
    val defaultEndpoint: String,
    val defaultModel: String,
    val authHeaderName: String
) {
    OPENAI_COMPATIBLE(
        displayName = "OpenAI-Compatible",
        defaultEndpoint = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4o-mini",
        authHeaderName = "Authorization"
    ),
    GEMINI_OPENAI_COMPAT(
        displayName = "Gemini (OpenAI-compat)",
        defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        defaultModel = "gemini-2.5-flash",
        authHeaderName = "Authorization"
    ),
    CUSTOM_BACKEND(
        displayName = "Custom HTTPS Endpoint",
        defaultEndpoint = "",
        defaultModel = "",
        authHeaderName = "Authorization"
    )
}

data class AiProviderConfig(
    val providerPreset: AiProviderPreset = AiProviderPreset.OPENAI_COMPATIBLE,
    val endpointUrl: String = AiProviderPreset.OPENAI_COMPATIBLE.defaultEndpoint,
    val primaryModel: String = AiProviderPreset.OPENAI_COMPATIBLE.defaultModel,
    val fallbackModelsCsv: String = "",
    val hasStoredApiKey: Boolean = false,
    val requireConsentBeforeSend: Boolean = true,
    val timeoutSeconds: Int = 30
) {
    val orderedModels: List<String>
        get() = buildList {
            if (primaryModel.isNotBlank()) add(primaryModel.trim())
            fallbackModelsCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() && it !in this }
                .forEach { add(it) }
        }
}

sealed class AiConnectionState {
    data object NotConfigured : AiConnectionState()
    data object Testing : AiConnectionState()
    data class Connected(val modelUsed: String, val latencyMs: Long) : AiConnectionState()
    data class Failed(val reason: String) : AiConnectionState()
}

data class AiCompletionResponse(
    val text: String,
    val modelUsed: String,
    val fallbackAttempted: Boolean,
    val attemptedModels: List<String>,
    val latencyMs: Long
)
