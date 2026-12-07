package com.blustroke.app.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Guards the extraction: user-facing text must live in the resource files.
 */
class LocalizationTest {
    private val moduleRoot = findModuleRoot()

    @Test
    fun `every locale has the default locale's keys`() {
        val defaultKeys = stringKeys(resFile("values"))
        for (locale in TRANSLATED_LOCALES) {
            assertEquals(
                defaultKeys,
                stringKeys(resFile(locale)),
                "the $locale locale does not match the default key set",
            )
        }
    }

    @Test
    fun `placeholders survive translation`() {
        val defaults = stringPlaceholders(resFile("values"))
        for (locale in TRANSLATED_LOCALES) {
            val translated = stringPlaceholders(resFile(locale))
            for ((key, placeholders) in defaults) {
                assertEquals(
                    placeholders,
                    translated[key],
                    "$locale changes the placeholders of \"$key\"",
                )
            }
        }
    }

    @Test
    fun `no user-facing literal is hard-coded in the UI`() {
        val findings = mutableListOf<String>()
        sourceFiles().forEach { file ->
            val text = file.readText()
            for (match in LITERAL_PATTERNS) {
                for (literal in match.findAll(text)) {
                    val value = literal.groupValues[1]
                    if (value.any(Char::isLetter)) {
                        findings.add("${file.relativeTo(moduleRoot)}: \"$value\"")
                    }
                }
            }
        }
        if (findings.isNotEmpty()) {
            fail(
                "user-facing text must come from R.string, not a literal:\n" +
                    findings.joinToString("\n"),
            )
        }
    }

    private fun stringKeys(file: File): Set<String> = STRING_NAME.findAll(file.readText()).map { it.groupValues[1] }.toSet()

    private fun stringPlaceholders(file: File): Map<String, List<String>> =
        STRING_TAG
            .findAll(file.readText())
            .associate { match ->
                match.groupValues[1] to
                    PLACEHOLDER
                        .findAll(match.groupValues[2])
                        .map { it.value }
                        .toList()
                        .sorted()
            }

    private fun resFile(locale: String): File =
        File(moduleRoot, "src/main/res/$locale/strings.xml").also {
            check(it.isFile) { "missing ${it.path}" }
        }

    private fun sourceFiles(): List<File> =
        File(moduleRoot, "src/main/java/com/blustroke/app")
            .walkTopDown()
            .filter {
                it.extension == "kt"
            }.toList()

    private fun findModuleRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        error("cannot locate the app module from ${File("").absolutePath}")
    }

    private companion object {
        val TRANSLATED_LOCALES = listOf("values-ru", "values-zh-rCN")
        val STRING_TAG = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        val STRING_NAME = Regex("""<string name="([^"]+)"""")
        val PLACEHOLDER = Regex("""%\d+\$[a-zA-Z]""")
        val LITERAL_PATTERNS =
            listOf(
                Regex("""\bText\s*\(\s*(?:text\s*=\s*)?"([^"\\$]*)""""),
                Regex("""contentDescription\s*=\s*"([^"\\$]*)""""),
            )
    }
}
