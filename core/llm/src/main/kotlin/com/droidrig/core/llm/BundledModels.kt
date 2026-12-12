package com.droidrig.core.llm

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ProviderType

// Offline selection from models.dev (2026-12-12). Live results replace each available section.
internal fun bundledModels(type: ProviderType): List<CatalogModel> = when (type) {
    ProviderType.ANTIGRAVITY -> emptyList()
    ProviderType.GEMINI -> listOf(
        CatalogModel("gemini-4-neon", "Gemini 4 Neon", type, "2026-11-18"),
        CatalogModel("gemini-4-hydrogen", "Gemini 4 Hydrogen", type, "2026-11-12"),
        CatalogModel("gemini-4-carbon", "Gemini 4 Carbon", type, "2026-11-10"),
        CatalogModel("gemini-3.8-flash", "Gemini 3.8 Flash", type, "2026-09-02"),
        CatalogModel("gemini-flash-latest", "Gemini Flash Latest", type, "2026-09-02"),
        CatalogModel("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite", type, "2026-07-21"),
        CatalogModel("gemini-flash-lite-latest", "Gemini Flash-Lite Latest", type, "2026-07-21"),
        CatalogModel("gemini-3.1-pro-preview-customtools", "Gemini 3.1 Pro Preview Custom Tools", type, "2026-02-19"),
        CatalogModel("gemini-3.1-pro-preview", "Gemini 3.1 Pro Preview", type, "2026-02-19"),
        CatalogModel("gemini-3-flash-preview", "Gemini 3 Flash Preview", type, "2025-12-17"),
        CatalogModel("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite", type, "2025-07-22"),
    )
    ProviderType.CLAUDE, ProviderType.CUSTOM_ANTHROPIC -> listOf(
        CatalogModel("claude-fable-5-2", "Claude Fable 5.2", type, "2026-11-09"),
        CatalogModel("claude-haiku-5-5", "Claude Haiku 5.5", type, "2026-10-07"),
        CatalogModel("claude-sonnet-5-5", "Claude Sonnet 5.5", type, "2026-09-28"),
        CatalogModel("claude-opus-5-5", "Claude Opus 5.5", type, "2026-09-22"),
        CatalogModel("claude-fable-5-1", "Claude Fable 5.1", type, "2026-09-01"),
        CatalogModel("claude-opus-5", "Claude Opus 5", type, "2026-07-24"),
        CatalogModel("claude-sonnet-5", "Claude Sonnet 5", type, "2026-06-29"),
        CatalogModel("claude-sonnet-4-6", "Claude Sonnet 4.6", type, "2026-02-17"),
        CatalogModel("claude-opus-4-6", "Claude Opus 4.6", type, "2026-02-04"),
        CatalogModel("claude-haiku-4-5", "Claude Haiku 4.5 (latest)", type, "2025-10-15"),
        CatalogModel("claude-haiku-4-5-20251001", "Claude Haiku 4.5", type, "2025-10-15"),
    )
    ProviderType.OPENAI -> listOf(
        CatalogModel("gpt-6.3-astra", "GPT-6.3 Astra", type, "2026-12-11"),
        CatalogModel("gpt-6.2-sol", "GPT-6.2 Sol", type, "2026-11-17"),
        CatalogModel("gpt-6.2-astra", "GPT-6.2 Astra", type, "2026-11-17"),
        CatalogModel("gpt-6.1-terra", "GPT-6.1 Terra", type, "2026-10-26"),
        CatalogModel("gpt-6.1-sol", "GPT-6.1 Sol", type, "2026-09-29"),
        CatalogModel("gpt-6-luna", "GPT-6 Luna", type, "2026-09-22"),
        CatalogModel("gpt-6-sol", "GPT-6 Sol", type, "2026-09-22"),
        CatalogModel("gpt-5.4", "GPT-5.4", type, "2026-03-05"),
        CatalogModel("gpt-5.4-pro", "GPT-5.4 Pro", type, "2026-03-05"),
        CatalogModel("gpt-5.2", "GPT-5.2", type, "2025-12-11"),
        CatalogModel("gpt-5.2-pro", "GPT-5.2 Pro", type, "2025-12-11"),
    )
    ProviderType.DEEPSEEK -> listOf(
        CatalogModel("deepseek-flash", "DeepSeek V4.1 Flash 1017", type, "2026-10-17"),
        CatalogModel("deepseek-v4-pro", "DeepSeek V4 Pro", type, "2026-08-13"),
    )
    ProviderType.XAI -> listOf(
        CatalogModel("grok-4.7", "Grok 4.7", type, "2026-09-21"),
        CatalogModel("grok-4.6", "Grok 4.6", type, "2026-08-12"),
        CatalogModel("grok-4.5", "Grok 4.5", type, "2026-07-08"),
        CatalogModel("grok-4.3", "Grok 4.3", type, "2026-04-17"),
        CatalogModel("grok-4.20-0309-reasoning", "Grok 4.20 (Reasoning)", type, "2026-03-09"),
        CatalogModel("grok-4.20-0309-non-reasoning", "Grok 4.20 (Non-Reasoning)", type, "2026-03-09"),
    )
    ProviderType.OPENROUTER -> listOf(
        CatalogModel("anthropic/claude-sonnet-5.5", "Claude Sonnet 5.5", type),
        CatalogModel("anthropic/claude-sonnet-4.6", "Claude Sonnet 4.6", type),
        CatalogModel("openai/gpt-6.2-astra", "GPT-6.2 Astra", type),
        CatalogModel("meta/muse-ember-1.1:free", "Muse Ember 1.1 (free)", type, "2026-12-08"),
        CatalogModel("qwen/qwen4-35b-a3b", "Qwen4 35B-A3B", type, "2026-12-04"),
        CatalogModel("minimax/minimax-m4", "MiniMax-M4", type, "2026-12-03"),
        CatalogModel("google/gemini-4-neon", "Gemini 4 Neon", type, "2026-11-18"),
        CatalogModel("deepseek/deepseek-v4.1-flash", "DeepSeek V4.1 Flash", type, "2026-09-10"),
        CatalogModel("deepseek/deepseek-v4-pro", "DeepSeek V4 Pro", type, "2026-04-24"),
        CatalogModel("openai/gpt-5.4", "GPT-5.4", type, "2026-03-05"),
        CatalogModel("google/gemini-3.1-pro-preview", "Gemini 3.1 Pro Preview", type, "2026-02-19"),
        CatalogModel("openai/gpt-oss-120b", "GPT OSS 120B", type, "2025-08-05"),
    )
    ProviderType.OPENCODE -> listOf(
        CatalogModel("deepseek-v4.1-flash-ultra-fast", "DeepSeek V4.1 Flash Ultra Fast", type, "2026-12-07"),
        CatalogModel("flint-v1.1-free", "Flint 1.1 Free", type, "2026-12-02"),
        CatalogModel("amazon-ergo-1.0", "Amazon Ergo 1.0", type, "2026-12-01"),
        CatalogModel("seaglass-alpha-free", "Seaglass Alpha Free", type, "2026-11-26"),
        CatalogModel("tidepool-alpha-free", "Tidepool Alpha Free", type, "2026-11-18"),
        CatalogModel("hy4-flash-free", "Hy4 flash Free", type, "2026-11-16"),
        CatalogModel("iceman-free", "Iceman Free", type, "2026-11-06"),
        CatalogModel("deepseek-v4-pro", "DeepSeek V4 Pro", type, "2026-04-24"),
        CatalogModel("minimax-m2.7", "MiniMax-M2.7", type, "2026-03-18"),
        CatalogModel("minimax-m2.5", "MiniMax-M2.5", type, "2026-02-12"),
        CatalogModel("big-pickle", "Big Pickle", type, "2025-10-17"),
    )
    ProviderType.GROQ -> listOf(
        CatalogModel("qwen/qwen3.8-27b", "Qwen3.8 27B", type, "2026-08-14"),
        CatalogModel("openai/gpt-oss-20b", "GPT OSS 20B", type, "2025-08-05"),
        CatalogModel("openai/gpt-oss-120b", "GPT OSS 120B", type, "2025-08-05"),
    )
    ProviderType.MISTRAL -> listOf(
        CatalogModel("zai-glm-5-4", "GLM-5.4", type, "2026-11-23"),
        CatalogModel("deepseek-v4-1-flash-1017", "DeepSeek V4.1 Flash 1017", type, "2026-10-17"),
        CatalogModel("mistral-large-latest", "Mistral Large (latest)", type, "2026-10-05"),
        CatalogModel("mistral-large-4", "Mistral Large 4", type, "2026-10-05"),
        CatalogModel("zai-glm-5-3-flash", "GLM-5.3-Flash", type, "2026-08-26"),
        CatalogModel("zai-glm-5-3", "GLM-5.3", type, "2026-08-14"),
        CatalogModel("mistral-small-latest", "Mistral Small (latest)", type, "2026-03-16"),
        CatalogModel("ministral-8b-latest", "Ministral 3 8B (latest)", type, "2025-12-02"),
        CatalogModel("ministral-14b-latest", "Ministral 3 14B (latest)", type, "2025-12-02"),
        CatalogModel("ministral-3b-2512", "Ministral 3 3B", type, "2025-12-02"),
        CatalogModel("ministral-8b-2512", "Ministral 3 8B", type, "2025-12-02"),
    )
    ProviderType.QWEN -> listOf(
        CatalogModel("qwen4-35b-a3b", "Qwen4 35B-A3B", type, "2026-12-04"),
        CatalogModel("glm-5.4", "GLM-5.4", type, "2026-11-23"),
        CatalogModel("qwen4-max", "Qwen4 Max", type, "2026-11-16"),
        CatalogModel("kimi-k3.1-pro", "Kimi K3.1 Pro", type, "2026-10-23"),
        CatalogModel("kimi-k3.1-pro-prime", "Kimi K3.1 Pro Prime", type, "2026-10-23"),
        CatalogModel("qwen3.8-omni-flash", "Qwen3.8 Omni Flash", type, "2026-09-17"),
        CatalogModel("qwen3.8-flash", "Qwen3.8 Flash", type, "2026-08-26"),
        CatalogModel("qwen3.6-35b-a3b", "Qwen3.6 35B-A3B", type, "2026-04-17"),
        CatalogModel("qwen3.6-plus", "Qwen3.6 Plus", type, "2026-04-02"),
        CatalogModel("qwen3.5-omni-plus", "Qwen3.5 Omni Plus", type, "2026-03-30"),
        CatalogModel("qwen3.5-omni-flash", "Qwen3.5 Omni Flash", type, "2026-03-30"),
    )
    ProviderType.MOONSHOT -> listOf(
        CatalogModel("kimi-k3.1-pro-highspeed", "Kimi K3.1 Pro Highspeed", type, "2026-10-23"),
        CatalogModel("kimi-k3.1-pro", "Kimi K3.1 Pro", type, "2026-10-23"),
        CatalogModel("kimi-k3", "Kimi K3", type, "2026-07-16"),
    )
    ProviderType.ZAI -> listOf(
        CatalogModel("glm-5.4", "GLM-5.4", type, "2026-11-23"),
        CatalogModel("glm-5.3-flashx", "GLM-5.3-FlashX", type, "2026-09-18"),
        CatalogModel("glm-5.3-flash", "GLM-5.3-Flash", type, "2026-08-26"),
        CatalogModel("glm-5.3", "GLM-5.3", type, "2026-08-14"),
        CatalogModel("glm-5.2", "GLM-5.2", type, "2026-06-16"),
        CatalogModel("glm-5.1", "GLM-5.1", type, "2026-04-07"),
        CatalogModel("glm-5v-turbo", "GLM-5V-Turbo", type, "2026-04-02"),
        CatalogModel("glm-4.5-air", "GLM-4.5-Air", type, "2025-07-28"),
        CatalogModel("glm-4.5", "GLM-4.5", type, "2025-07-28"),
        CatalogModel("glm-4.5-flash", "GLM-4.5-Flash", type, "2025-07-28"),
        CatalogModel("glm-4-32b-0414-128k", "GLM-4-32B-0414-128K", type, "2025-04-14"),
    )
    ProviderType.MINIMAX -> listOf(
        CatalogModel("MiniMax-M4", "MiniMax-M4", type, "2026-12-03"),
        CatalogModel("MiniMax-M3.1-Flash", "MiniMax-M3.1-Flash", type, "2026-10-19"),
        CatalogModel("MiniMax-M3", "MiniMax-M3", type, "2026-06-01"),
    )
    ProviderType.OLLAMA -> listOf(
        CatalogModel("qwen4:latest", "Qwen4 (Local)", type, ""),
        CatalogModel("deepseek-r1:latest", "DeepSeek R1 (Local)", type, ""),
        CatalogModel("llama3.3:latest", "Llama 3.3 (Local)", type, ""),
        CatalogModel("gemma4:latest", "Gemma 4 (Local)", type, ""),
    )
    ProviderType.CUSTOM_OPENAI -> listOf(
        CatalogModel("gpt-6.3-astra", "GPT-6.3 Astra", type, "2026-12-11"),
        CatalogModel("deepseek-v4-pro", "DeepSeek V4 Pro", type, "2026-08-13"),
    )
}

// These API names are still accepted, but both are served by the current Flash model.
internal fun List<CatalogModel>.withSupportedAliases(): List<CatalogModel> {
    val flash = firstOrNull { it.providerType == ProviderType.DEEPSEEK && it.id == "deepseek-flash" }
        ?: return this
    return this + listOf("deepseek-v4-flash", "deepseek-v4-flash-vision-exp")
        .filterNot { id -> any { it.id == id } }
        .map { id -> flash.copy(id = id, name = "$id (alias of deepseek-flash)") }
}
