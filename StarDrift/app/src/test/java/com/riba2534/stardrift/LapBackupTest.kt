package com.riba2534.stardrift

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class LapBackupTest {
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    private val xpath = XPathFactory.newInstance().newXPath()

    @Test fun cloudExcludesTheLapAndItsTemporaryCopyWhileTransferKeepsTheLap() {
        val rules = parser.parse(File("src/main/res/xml/data_extraction_rules.xml"))
        val root = "/data-extraction-rules"
        for (name in listOf("lap_records.xml", "lap_records.xml.bak")) {
            val rule = "$root/cloud-backup/exclude[@domain='sharedpref' and @path='$name']"
            assertEquals(name, "1", xpath.evaluate("count($rule)", rules))
        }
        val transfer = "$root/device-transfer/include[@domain='sharedpref' and @path='lap_records.xml']"
        assertEquals("1", xpath.evaluate("count($transfer)", rules))
        assertEquals("0", xpath.evaluate("count($root/device-transfer/exclude)", rules))
    }

    @Test fun legacyRulesRequireDeviceTransfer() {
        val rules = parser.parse(File("src/main/res/xml/backup_rules.xml"))
        val include = "/full-backup-content/include[@domain='sharedpref' and @path='lap_records.xml']"
        assertEquals("deviceToDeviceTransfer", xpath.evaluate("$include/@requireFlags", rules))
        assertEquals("1", xpath.evaluate("count(/full-backup-content/*)", rules))
    }
}
