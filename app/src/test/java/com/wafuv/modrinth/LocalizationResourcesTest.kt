package com.wafuv.modrinth

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Keeps the translations in step with the English resources. */
class LocalizationResourcesTest {
    private val resources = File("src/main/res")
    private val placeholder = Regex("%(?:(\\d+)\\$)?([a-zA-Z])")

    private val locales = listOf(
        "ru", "uk", "pl", "cs", "de", "fr", "es", "it", "pt-rBR", "tr", "ja", "ko", "zh-rCN", "zh-rTW",
    )
    private val quantities = mapOf(
        "ru" to setOf("one", "few", "many", "other"),
        "uk" to setOf("one", "few", "many", "other"),
        "pl" to setOf("one", "few", "many", "other"),
        "cs" to setOf("one", "few", "many", "other"),
        "de" to setOf("one", "other"),
        "fr" to setOf("one", "many", "other"),
        "es" to setOf("one", "many", "other"),
        "it" to setOf("one", "many", "other"),
        "pt" to setOf("one", "many", "other"),
        "tr" to setOf("one", "other"),
        "ja" to setOf("other"),
        "ko" to setOf("other"),
        "zh" to setOf("other"),
    )

    private class Table(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun read(directory: String): Table {
        val file = File(resources, "$directory/strings.xml")
        assertTrue("Missing $file", file.isFile)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = linkedMapOf<String, String>()
        val plurals = linkedMapOf<String, Map<String, String>>()
        val children = document.documentElement.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index) as? Element ?: continue
            if (node.getAttribute("translatable") == "false") continue
            when (node.tagName) {
                "string" -> strings[node.getAttribute("name")] = node.textContent
                "plurals" -> {
                    val items = node.getElementsByTagName("item")
                    val forms = linkedMapOf<String, String>()
                    for (position in 0 until items.length) {
                        val item = items.item(position) as Element
                        forms[item.getAttribute("quantity")] = item.textContent
                    }
                    plurals[node.getAttribute("name")] = forms
                }
            }
        }
        return Table(strings, plurals)
    }

    private fun arguments(text: String): List<Pair<String, String>> =
        placeholder.findAll(text.replace("%%", "")).map { it.groupValues[1] to it.groupValues[2] }.toList()
            .sortedWith(compareBy({ it.first }, { it.second }))

    @Test
    fun everyLanguageHasTheSameStringsAsEnglish() {
        val english = read("values")
        for (locale in locales) {
            val table = read("values-$locale")
            assertEquals("Keys differ in $locale", english.strings.keys, table.strings.keys)
            for ((name, text) in table.strings) {
                assertTrue("$locale/$name is empty", text.isNotBlank())
            }
        }
    }

    @Test
    fun placeholdersMatchEnglishInEveryLanguage() {
        val english = read("values")
        for (locale in locales) {
            val table = read("values-$locale")
            for ((name, text) in english.strings) {
                assertEquals("Arguments of $name differ in $locale", arguments(text), arguments(table.strings.getValue(name)))
            }
        }
    }

    @Test
    fun pluralsUseTheFormsOfEachLanguage() {
        val english = read("values")
        for (locale in locales) {
            val table = read("values-$locale")
            assertEquals("Plurals differ in $locale", english.plurals.keys, table.plurals.keys)
            val expected = quantities.getValue(locale.substringBefore('-'))
            for ((name, forms) in table.plurals) {
                assertEquals("Quantities of $name differ in $locale", expected, forms.keys)
                val reference = arguments(english.plurals.getValue(name).getValue("other"))
                for ((quantity, text) in forms) {
                    assertEquals("Argument of $name/$quantity differs in $locale", reference, arguments(text))
                }
            }
        }
    }
}
