package com.oneclick.locationfinder.core.export

import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity

fun buildPdfExportRow(record: CustomerLocationEntity, serial: Int): List<String> = listOf(
    serial.toString(),
    record.customerCode.ifBlank { "—" },
    record.name.ifBlank { "—" },
    record.phone.ifBlank { "—" },
    record.floorFlat.ifBlank { "—" },
    record.boxInfo.ifBlank { "—" },
    Format.coordinate(record.latitude),
    Format.coordinate(record.longitude),
    Format.accuracy(record.accuracyMeters, includeSign = false),
    record.address,
    record.notes,
    Format.csvDate(record.createdAt),
    Format.csvTime(record.createdAt),
)
