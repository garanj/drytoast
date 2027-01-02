package com.garan.drytoast

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Static localization guard verifying 1:1 key parity, format-specifier parity,
 * string-array parity, locales_config consistency, and strict character budgets
 * on compact UI controls across all supported locales.
 */
class LocalizationParityGuardTest {

    private val expectedResDirs = listOf(
        "values-de",
        "values-es",
        "values-fr",
        "values-hi",
        "values-it",
        "values-ja",
        "values-nl",
        "values-pl",
        "values-pt-rBR",
        "values-sv",
    )

    private val expectedLocaleConfigNames = setOf(
        "en",
        "de",
        "es",
        "fr",
        "hi",
        "it",
        "ja",
        "nl",
        "pl",
        "pt-BR",
        "sv",
    )

    // Tight single-line UI controls that must stay concise in every language.
    private val compactKeyMaxLength = mapOf(
        "toggle_allow" to 7,
        "toggle_guard" to 7,
        "toggle_block" to 7,
        "toggle_default" to 8,
        "theme_mode_dark" to 8,
        "theme_mode_light" to 8,
        "theme_mode_system" to 8,
        "profile_default_rule_fallthrough" to 12,
        "profile_default_rule_allow_all" to 8,
        "profile_default_rule_guard_all" to 8,
        "profile_default_rule_block_all" to 8,
        "challenge_keypad_clear" to 4,
        "challenge_keypad_backspace" to 4,
        "badge_guarded" to 12,
        "badge_action" to 10,
        "profile_edit_action_schedule" to 12,
        "profile_edit_action_location" to 12,
        "profile_edit_action_nfc" to 10,
        "profile_edit_action_triggers" to 14,
    )

    private val formatSpecRegex = Regex("%(?:\\d+\\$)?[\\-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z%]")

    private fun resDir(): File {
        val fromApp = File("src/main/res")
        return if (fromApp.exists()) fromApp else File("app/src/main/res")
    }

    private data class ParsedResources(
        val strings: Map<String, String>,
        val nonTranslatableKeys: Set<String>,
        val arrays: Map<String, List<String>>,
    )

    private fun parseStringsXml(file: File): ParsedResources {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = LinkedHashMap<String, String>()
        val nonTranslatable = LinkedHashSet<String>()
        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val el = stringNodes.item(i) as Element
            val name = el.getAttribute("name")
            if (el.getAttribute("translatable") == "false") {
                nonTranslatable += name
            } else {
                strings[name] = el.textContent
            }
        }
        val arrays = LinkedHashMap<String, List<String>>()
        val arrayNodes = doc.getElementsByTagName("string-array")
        for (i in 0 until arrayNodes.length) {
            val el = arrayNodes.item(i) as Element
            val name = el.getAttribute("name")
            val items = mutableListOf<String>()
            val itemNodes = el.getElementsByTagName("item")
            for (j in 0 until itemNodes.length) {
                items += itemNodes.item(j).textContent
            }
            arrays[name] = items
        }
        return ParsedResources(strings, nonTranslatable, arrays)
    }

    private fun extractFormatSpecs(value: String): List<String> =
        formatSpecRegex.findAll(value).map { it.value }.sorted().toList()

    @Test
    fun localesConfig_matchesSupportedResourceDirectories() {
        val configFile = File(resDir(), "xml/locales_config.xml")
        assertThat(configFile.exists()).isTrue()

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(configFile)
        val localeNodes = doc.getElementsByTagName("locale")
        val declared = (0 until localeNodes.length).map { i ->
            (localeNodes.item(i) as Element).getAttribute("android:name")
        }.toSet()

        assertThat(declared).isEqualTo(expectedLocaleConfigNames)
    }

    @Test
    fun allLocalizedStrings_haveExactKeyPlaceholderArrayParityAndLengthBudgets() {
        val baseFile = File(resDir(), "values/strings.xml")
        val base = parseStringsXml(baseFile)
        assertThat(base.strings).isNotEmpty()
        assertThat(base.arrays["typed_intention_phrases"]).hasSize(30)

        val violations = mutableListOf<String>()

        for (dirName in expectedResDirs) {
            val file = File(resDir(), "$dirName/strings.xml")
            if (!file.exists()) {
                violations += "$dirName: missing strings.xml"
                continue
            }
            val loc = parseStringsXml(file)

            val missingKeys = base.strings.keys - loc.strings.keys
            if (missingKeys.isNotEmpty()) {
                violations += "$dirName: missing keys $missingKeys"
            }

            val extraKeys = loc.strings.keys - base.strings.keys
            if (extraKeys.isNotEmpty()) {
                violations += "$dirName: extra or non-translatable keys $extraKeys"
            }

            val leakedNonTranslatable = loc.nonTranslatableKeys intersect base.nonTranslatableKeys
            if (leakedNonTranslatable.isNotEmpty()) {
                violations += "$dirName: should not redeclare translatable=false keys $leakedNonTranslatable"
            }

            for ((key, baseValue) in base.strings) {
                val locValue = loc.strings[key] ?: continue
                if (locValue.isBlank()) {
                    violations += "$dirName/$key: blank translation"
                }
                val baseSpecs = extractFormatSpecs(baseValue)
                val locSpecs = extractFormatSpecs(locValue)
                if (baseSpecs != locSpecs) {
                    violations += "$dirName/$key: format specs $locSpecs != expected $baseSpecs"
                }
                val maxLen = compactKeyMaxLength[key]
                if (maxLen != null && locValue.length > maxLen) {
                    violations += "$dirName/$key: '$locValue' (${locValue.length} chars > $maxLen max)"
                }
            }

            // String-array parity (typed_intention_phrases)
            for ((arrayName, baseItems) in base.arrays) {
                val locItems = loc.arrays[arrayName]
                if (locItems == null) {
                    violations += "$dirName: missing string-array '$arrayName'"
                    continue
                }
                if (locItems.size != baseItems.size) {
                    violations += "$dirName/$arrayName: size ${locItems.size} != ${baseItems.size}"
                    continue
                }
                for (idx in baseItems.indices) {
                    if (locItems[idx].isBlank()) {
                        violations += "$dirName/$arrayName[$idx]: blank item"
                    }
                    val baseSpecs = extractFormatSpecs(baseItems[idx])
                    val locSpecs = extractFormatSpecs(locItems[idx])
                    if (baseSpecs != locSpecs) {
                        violations += "$dirName/$arrayName[$idx]: specs $locSpecs != $baseSpecs"
                    }
                }
            }
        }

        assertThat(violations).isEmpty()
    }
}
