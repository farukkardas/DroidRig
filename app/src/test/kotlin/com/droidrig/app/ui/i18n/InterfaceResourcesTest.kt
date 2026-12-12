package com.droidrig.app.ui.i18n

import com.droidrig.core.model.AppLanguage
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class InterfaceResourcesTest {
    @Test
    fun everySelectableLanguageHasTheSameKeysAndFormatArguments() {
        val base = readStrings("values")
        assertTrue(base.isNotEmpty())
        for (language in AppLanguage.entries) {
            if (language == AppLanguage.SYSTEM || language == AppLanguage.ENGLISH) continue
            val translated = readStrings("values-" + language.tag.replace("-", "-r"))
            assertEquals(language.tag, base.keys, translated.keys)
            base.forEach { (key, args) ->
                assertEquals("$key in " + language.tag, args, translated[key])
            }
        }
    }

    private fun readStrings(folder: String): Map<String, List<String>> {
        val file = File("src/main/res/$folder/interface.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val placeholder = Regex("""%(?:[0-9]+\x24)?[a-zA-Z]""")
        return (0 until nodes.length).associate { index ->
            val element = nodes.item(index) as Element
            val key = element.getAttribute("name")
            assertTrue("$key in $folder", element.textContent.isNotBlank())
            key to placeholder.findAll(element.textContent).map { it.value }.sorted().toList()
        }
    }
}
