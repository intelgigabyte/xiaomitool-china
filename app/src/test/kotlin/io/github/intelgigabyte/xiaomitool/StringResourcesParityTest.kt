package io.github.intelgigabyte.xiaomitool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Ensures bilingual EN/VI string resource parity across all UI modules.
 */
class StringResourcesParityTest {

    private fun parseStringResources(xmlFile: File): Map<String, String> {
        assertTrue("Missing strings.xml at ${xmlFile.absolutePath}", xmlFile.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttribute("name")
            val translatable = el.getAttribute("translatable")
            if (translatable == "false") continue
            map[name] = el.textContent.trim()
        }
        return map
    }

    private fun verifyModuleParity(moduleDir: File) {
        val enFile = File(moduleDir, "src/main/res/values/strings.xml")
        val viFile = File(moduleDir, "src/main/res/values-vi/strings.xml")

        val enStrings = parseStringResources(enFile)
        val viStrings = parseStringResources(viFile)

        val missingInVi = enStrings.keys - viStrings.keys
        val extraInVi = viStrings.keys - enStrings.keys

        assertTrue("Keys missing in ${viFile.path}: $missingInVi", missingInVi.isEmpty())
        assertTrue("Extra keys in ${viFile.path} not in default English: $extraInVi", extraInVi.isEmpty())
        assertEquals(enStrings.keys, viStrings.keys)

        enStrings.forEach { (k, v) ->
            assertFalse("Blank English string for key '$k' in ${enFile.path}", v.isBlank())
        }
        viStrings.forEach { (k, v) ->
            assertFalse("Blank Vietnamese string for key '$k' in ${viFile.path}", v.isBlank())
        }
    }

    @Test
    fun appAndFeatureSetupStringsHaveFullEnViParity() {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val repoRoot = if (File(cwd, "settings.gradle.kts").exists()) cwd else cwd.parentFile

        verifyModuleParity(File(repoRoot, "app"))
        verifyModuleParity(File(repoRoot, "feature/setup"))
        verifyModuleParity(File(repoRoot, "core/adb"))
    }
}
