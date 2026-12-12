package com.riba2534.oilpaint3d

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Verify both rule sets and their actual manifest bindings. */
class StudioBackupTest {
    private fun root(path: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/$path")).documentElement

    private fun Element.only(tag: String): Element {
        val nodes = getElementsByTagName(tag)
        assertEquals(tag, 1, nodes.length)
        return nodes.item(0) as Element
    }

    private fun checkStudio(rule: Element) {
        assertEquals("sharedpref", rule.getAttribute("domain"))
        assertEquals("studio.xml", rule.getAttribute("path"))
    }

    @Test fun modernCloudExcludedAndTransferIncluded() {
        val app = root("AndroidManifest.xml").only("application")
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        val policy = root("res/xml/data_extraction_rules.xml")
        val cloud = policy.only("cloud-backup")
        val exclusions = cloud.getElementsByTagName("exclude")
        val paths = (0 until exclusions.length).map {
            val rule = exclusions.item(it) as Element
            assertEquals("sharedpref", rule.getAttribute("domain"))
            rule.getAttribute("path")
        }
        assertEquals(listOf("studio.xml", "studio.xml.bak"), paths.sorted())
        val transfer = policy.only("device-transfer")
        assertEquals(0, transfer.getElementsByTagName("exclude").length)
        checkStudio(transfer.only("include"))
    }

    @Test fun legacyTransferOnly() {
        val app = root("AndroidManifest.xml").only("application")
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        val policy = root("res/xml/backup_rules.xml")
        assertEquals(0, policy.getElementsByTagName("exclude").length)
        val transfer = policy.only("include")
        checkStudio(transfer)
        assertEquals("deviceToDeviceTransfer", transfer.getAttribute("requireFlags"))
    }
}
