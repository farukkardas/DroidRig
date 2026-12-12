package com.droidrig.core.auth

import com.droidrig.core.model.CatalogModel
import com.droidrig.core.model.ProviderType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionModelListTest {
    @Test
    fun `standard account response excludes hidden and non-conversational models`() {
        val models = """[{"id":"gpt-7"}, {"id":"gpt-7"}, {"id":"gpt-7-realtime"},
            {"id":"gpt-7-mini","visibility":"hide"}, {"id":"text-embedding-3"}, null]"""
        val api = Json.parseToJsonElement("""{"data":$models}""").jsonObject
        assertEquals(listOf("gpt-7"), SubscriptionModelList.CHATGPT.parse(api).map { it.id })
        val curated = Json.parseToJsonElement("""{"models":[],"data":$models}""").jsonObject
        assertEquals(emptyList<CatalogModel>(), SubscriptionModelList.CHATGPT.parse(curated))
    }

    @Test
    fun `ChatGPT accepts only visible account model slugs`() {
        val root = Json.parseToJsonElement(
            """{"models":[
                {"slug":"gpt-6-luna","visibility":"hide"},
                {"slug":"gpt-5.4-mini","display_name":"Mini","visibility":"list"},
                {"slug":"unlisted"}, null
            ]}"""
        ).jsonObject
        assertEquals(
            listOf(CatalogModel("gpt-5.4-mini", "Mini", ProviderType.OPENAI)),
            SubscriptionModelList.CHATGPT.parse(root),
        )
    }

    @Test
    fun `Claude reads the model ID from the account response`() {
        val root = Json.parseToJsonElement(
            """{"data":[{"id":"claude-haiku-5-5","display_name":"Haiku"},{"id":""}]}"""
        ).jsonObject
        assertEquals(
            listOf(CatalogModel("claude-haiku-5-5", "Haiku", ProviderType.CLAUDE)),
            SubscriptionModelList.CLAUDE.parse(root),
        )
    }
}
