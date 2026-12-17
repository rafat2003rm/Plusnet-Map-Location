package com.oneclick.locationfinder.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory

class KmlExporterTest {

    private val customer = KmlCustomer(
        name = "Rahim & Sons <ISP>",
        phone = "+88017123456",
        customerCode = "rafat_net",
        floorFlat = "2nd Floor, Left Window",
        boxInfo = "TJ-14, Port 3",
        accuracyMeters = 4.5f,
        address = "Mirpur <center>, Dhaka",
        latitude = 23.810332,
        longitude = 90.412518,
        secondaryName = "Rahim Traders",
    )

    @Test
    fun `kml is valid xml with one placemark per customer`() {
        val xml = KmlExporter.buildKml(listOf(customer, customer.copy(name = "Second customer")))
        val document = parse(xml)
        assertEquals("http://www.opengis.net/kml/2.2", document.documentElement.namespaceURI)
        assertEquals(2, document.getElementsByTagName("Placemark").length)
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
    }

    @Test
    fun `coordinates use longitude latitude altitude order`() {
        val document = parse(KmlExporter.buildKml(listOf(customer)))
        val coordinates = document.getElementsByTagName("coordinates").item(0).textContent
        assertEquals("90.41251800,23.81033200,0", coordinates)
    }

    @Test
    fun `required identity and accuracy fields are included`() {
        val document = parse(KmlExporter.buildKml(listOf(customer)))
        val data = document.getElementsByTagName("Data")
        val values = (0 until data.length).associate { index ->
            val element = data.item(index) as Element
            element.getAttribute("name") to element.getElementsByTagName("value").item(0).textContent
        }
        assertEquals("Rahim Traders", values["Customer Name"])
        assertEquals("+88017123456", values["Phone"])
        assertEquals("rafat_net", values["PPPoE ID"])
        assertEquals("2nd Floor, Left Window", values["Floor / Flat"])
        assertEquals("TJ-14, Port 3", values["TJ Box / Splitter"])
        assertEquals("4.5 m", values["Accuracy"])
        assertEquals("Mirpur <center>, Dhaka", values["Address"])
    }

    @Test
    fun `xml special characters are escaped and restored by parser`() {
        val document = parse(KmlExporter.buildKml(listOf(customer)))
        val placemarkName = document.getElementsByTagName("Placemark").item(0)
            .childNodes
            .let { nodes ->
                (0 until nodes.length)
                    .map { nodes.item(it) }
                    .filterIsInstance<Element>()
                    .first { it.tagName == "name" }
                    .textContent
            }
        assertEquals("Rahim & Sons <ISP>", placemarkName)
        assertTrue(KmlExporter.buildKml(listOf(customer)).contains("&"))
        assertTrue(KmlExporter.buildKml(listOf(customer)).contains("<"))
    }

    @Test
    fun `bangla text survives unchanged`() {
        val bangla = customer.copy(name = "রহিম ট্রেডার্স")
        val document = parse(KmlExporter.buildKml(listOf(bangla)))
        assertTrue(document.documentElement.textContent.contains("রহিম ট্রেডার্স"))
    }

    @Test
    fun `blank name still produces a valid named placemark`() {
        val document = parse(KmlExporter.buildKml(listOf(customer.copy(name = ""))))
        val placemarks = document.getElementsByTagName("Placemark")
        assertEquals(1, placemarks.length)
        assertTrue(placemarks.item(0).textContent.contains("Unnamed location"))
    }

    @Test
    fun `empty list produces a valid document without placemarks`() {
        val document = parse(KmlExporter.buildKml(emptyList()))
        assertEquals(0, document.getElementsByTagName("Placemark").length)
        assertEquals("Plusweb Location Customers", document.getElementsByTagName("name").item(0).textContent)
    }

    @Test
    fun `bytes are utf8 without a bom`() {
        val bytes = KmlExporter.buildKmlBytes(listOf(customer.copy(name = "বাংলা")))
        assertFalse(bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
        assertTrue(String(bytes, StandardCharsets.UTF_8).contains("বাংলা"))
    }

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(xml.byteInputStream())
}
