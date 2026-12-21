package com.example.cfrivals

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PracticeBackupTest {
    private fun root(path: String): Element =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(File("src/main", path)).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    // Without an include, Android can back up newly added profile stores by default.
    private fun assertOnlyAppearance(section: Element) {
        val rule = section.children().single()
        assertEquals("include", rule.tagName)
        assertEquals("sharedpref", rule.getAttribute("domain"))
        assertEquals("display_preferences.xml", rule.getAttribute("path"))
    }

    @Test fun manifestUsesBothPolicies() {
        val app = root("AndroidManifest.xml").children().single { it.tagName == "application" }
        val ns = "http://schemas.android.com/apk/res/android"
        assertEquals("true", app.getAttributeNS(ns, "allowBackup"))
        assertEquals("@xml/backup_rules", app.getAttributeNS(ns, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(ns, "dataExtractionRules"))
    }

    @Test fun legacyBackupOnlyIncludesAppearance() {
        val policy = root("res/xml/backup_rules.xml")
        assertEquals("full-backup-content", policy.tagName)
        assertOnlyAppearance(policy)
    }

    @Test fun cloudAndDeviceTransferBothRequireAnExplicitPolicy() {
        val policy = root("res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", policy.tagName)
        val modes = policy.children()
        assertEquals(listOf("cloud-backup", "device-transfer"), modes.map { it.tagName }.sorted())
        modes.forEach(::assertOnlyAppearance)
    }
}
