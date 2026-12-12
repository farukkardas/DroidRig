package com.droidrig.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.droidrig.app.R
import com.droidrig.core.model.ProviderType

// A gateway may serve several model families. Keep its logo on the section header.
private val publisherLogos = mapOf(
    "aion-labs" to R.drawable.ic_brand_aionlabs,
    "amazon" to R.drawable.ic_brand_aws,
    "anthropic" to R.drawable.ic_brand_claude,
    "baidu" to R.drawable.ic_brand_baidu,
    "bytedance-seed" to R.drawable.ic_brand_bytedance,
    "cohere" to R.drawable.ic_brand_cohere,
    "deepseek" to R.drawable.ic_brand_deepseek,
    "fireworks" to R.drawable.ic_brand_fireworks,
    "google" to R.drawable.ic_brand_gemini,
    "ibm-granite" to R.drawable.ic_brand_ibm,
    "liquid" to R.drawable.ic_brand_liquid,
    "meta" to R.drawable.ic_brand_meta,
    "meta-llama" to R.drawable.ic_brand_meta,
    "minimax" to R.drawable.ic_brand_minimax,
    "mistralai" to R.drawable.ic_brand_mistral,
    "moonshotai" to R.drawable.ic_brand_kimi,
    "nvidia" to R.drawable.ic_brand_nvidia,
    "openai" to R.drawable.ic_brand_openai,
    "openrouter" to R.drawable.ic_brand_openrouter,
    "perceptron" to R.drawable.ic_brand_perceptron,
    "qwen" to R.drawable.ic_brand_qwen,
    "reflection" to R.drawable.ic_brand_reflection,
    "rekaai" to R.drawable.ic_brand_reka,
    "relace" to R.drawable.ic_brand_relace,
    "sakana" to R.drawable.ic_brand_sakana,
    "stepfun" to R.drawable.ic_brand_stepfun,
    "tencent" to R.drawable.ic_brand_tencent,
    "upstage" to R.drawable.ic_brand_upstage,
    "x-ai" to R.drawable.ic_brand_grok,
    "xiaomi" to R.drawable.ic_brand_xiaomimimo,
    "z-ai" to R.drawable.ic_brand_zai,
)

@DrawableRes
internal fun resolveModelBrand(providerType: ProviderType, modelId: String = ""): Int {
    val id = modelId.lowercase().removePrefix("~")
    val model = id.substringAfterLast('/')
    if (model.startsWith("gemma")) return R.drawable.ic_brand_gemma
    publisherLogos[id.substringBefore('/', "")]?.let { return it }
    return when {
        model.startsWith("claude") -> R.drawable.ic_brand_claude
        model.startsWith("deepseek") -> R.drawable.ic_brand_deepseek
        model.startsWith("gemini") -> R.drawable.ic_brand_gemini
        model.startsWith("grok") -> R.drawable.ic_brand_grok
        model.startsWith("qwen") -> R.drawable.ic_brand_qwen
        model.startsWith("kimi") -> R.drawable.ic_brand_kimi
        model.startsWith("glm") || model.startsWith("zai-glm") -> R.drawable.ic_brand_zai
        model.startsWith("mistral") || model.startsWith("codestral") -> R.drawable.ic_brand_mistral
        model.startsWith("minimax") -> R.drawable.ic_brand_minimax
        model.startsWith("llama") || model.startsWith("muse-") -> R.drawable.ic_brand_meta
        model.startsWith("nemotron") -> R.drawable.ic_brand_nvidia
        model.startsWith("mimo-") -> R.drawable.ic_brand_xiaomimimo
        model.startsWith("gpt") || model.startsWith("o1") || model.startsWith("o3") ||
            model.startsWith("o4") -> R.drawable.ic_brand_openai
        else -> providerLogo(providerType)
    }
}

@DrawableRes
private fun providerLogo(type: ProviderType): Int = when (type) {
    ProviderType.ANTIGRAVITY -> R.drawable.ic_brand_antigravity
    ProviderType.GEMINI -> R.drawable.ic_brand_gemini
    ProviderType.CLAUDE -> R.drawable.ic_brand_claude
    ProviderType.OPENAI, ProviderType.CUSTOM_OPENAI -> R.drawable.ic_brand_openai
    ProviderType.CUSTOM_ANTHROPIC -> R.drawable.ic_brand_anthropic
    ProviderType.DEEPSEEK -> R.drawable.ic_brand_deepseek
    ProviderType.XAI -> R.drawable.ic_brand_xai
    ProviderType.OPENROUTER -> R.drawable.ic_brand_openrouter
    ProviderType.OPENCODE -> R.drawable.ic_brand_opencode
    ProviderType.GROQ -> R.drawable.ic_brand_groq
    ProviderType.MISTRAL -> R.drawable.ic_brand_mistral
    ProviderType.QWEN -> R.drawable.ic_brand_qwen
    ProviderType.MOONSHOT -> R.drawable.ic_brand_moonshot
    ProviderType.ZAI -> R.drawable.ic_brand_zai
    ProviderType.MINIMAX -> R.drawable.ic_brand_minimax
    ProviderType.OLLAMA -> R.drawable.ic_brand_ollama
}

@Composable
internal fun ProviderBrandIcon(
    @DrawableRes brand: Int,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Icon(
        painter = painterResource(brand),
        contentDescription = null,
        modifier = modifier.size(size),
        tint = if (brand == R.drawable.ic_brand_antigravity) Color.Unspecified else tint,
    )
}
