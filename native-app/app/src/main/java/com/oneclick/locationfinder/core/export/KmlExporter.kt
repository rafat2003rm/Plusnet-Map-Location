package com.oneclick.locationfinder.core.export

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import java.nio.charset.StandardCharsets
import java.util.Locale

data class KmlCustomer(
    val name: String,
    val phone: String,
    val customerCode: String,
    val floorFlat: String,
    val boxInfo: String,
    val accuracyMeters: Float?,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val secondaryName: String = "",
)

fun CustomerLocationEntity.toKmlCustomer(): KmlCustomer = KmlCustomer(
    name = primaryLabel,
    phone = phone,
    customerCode = customerCode,
    floorFlat = floorFlat,
    boxInfo = boxInfo,
    accuracyMeters = accuracyMeters,
    address = address,
    latitude = latitude,
    longitude = longitude,
    secondaryName = name,
)

object KmlExporter {

    fun buildKml(customers: List<KmlCustomer>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">")
        append("<Document>")
        append("<name>Plusweb Location Customers</name>")
        customers.forEach { customer ->
            append("<Placemark>")
            append("<name>${escapeXml(customer.name.ifBlank { "Unnamed location" })}</name>")
            append("<description>${escapeXml(description(customer))}</description>")
            append("<ExtendedData>")
            if (customer.secondaryName.isNotBlank()) {
                append(dataElement("Customer Name", customer.secondaryName))
            }
            append(dataElement("Phone", customer.phone))
            append(dataElement("PPPoE ID", customer.customerCode))
            append(dataElement("Floor / Flat", customer.floorFlat))
            append(dataElement("TJ Box / Splitter", customer.boxInfo))
            append(dataElement("Accuracy", accuracy(customer.accuracyMeters)))
            append(dataElement("Address", customer.address))
            append("</ExtendedData>")
            append("<Point><coordinates>")
            append(
                String.format(
                    Locale.US,
                    "%.8f,%.8f,0",
                    customer.longitude,
                    customer.latitude,
                ),
            )
            append("</coordinates></Point>")
            append("</Placemark>")
        }
        append("</Document>")
        append("</kml>")
    }

    fun buildKmlBytes(customers: List<KmlCustomer>): ByteArray =
        buildKml(customers).toByteArray(StandardCharsets.UTF_8)

    private fun description(customer: KmlCustomer): String = buildList {
        if (customer.secondaryName.isNotBlank()) add("Customer Name: ${customer.secondaryName}")
        add("Phone: ${customer.phone}")
        add("PPPoE ID: ${customer.customerCode}")
        add("Floor / Flat: ${customer.floorFlat}")
        add("TJ Box / Splitter: ${customer.boxInfo}")
        add("Accuracy: ${accuracy(customer.accuracyMeters)}")
        add("Address: ${customer.address}")
        add("Coordinates: ${customer.latitude}, ${customer.longitude}")
    }.joinToString("\n")

    private fun accuracy(value: Float?): String {
        if (value == null || !value.isFinite()) return ""
        return String.format(Locale.US, "%.1f m", value)
    }

    private fun dataElement(name: String, value: String): String =
        "<Data name=\"${escapeXml(name)}\"><value>${escapeXml(value)}</value></Data>"

    private fun escapeXml(value: String): String {
        val filtered = StringBuilder()
        var offset = 0
        while (offset < value.length) {
            val codePoint = value.codePointAt(offset)
            if (codePoint == '\t'.code || codePoint == '\n'.code || codePoint == '\r'.code ||
                codePoint in 0x20..0xD7FF || codePoint in 0xE000..0xFFFD ||
                codePoint in 0x10000..0x10FFFF
            ) {
                filtered.appendCodePoint(codePoint)
            }
            offset += Character.charCount(codePoint)
        }
        return filtered.toString()
            .replace("&", xmlEntity("amp;"))
            .replace("<", xmlEntity("lt;"))
            .replace(">", xmlEntity("gt;"))
            .replace("\"", xmlEntity("quot;"))
            .replace("'", xmlEntity("apos;"))
    }

    private fun xmlEntity(name: String): String = 38.toChar().toString() + name
}
