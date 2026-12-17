package com.oneclick.locationfinder.feature.customers

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.strings.AppStrings

enum class CustomerDetailRowType {
    CUSTOMER_CODE,
    CUSTOMER_NAME,
    PHONE,
    FLOOR_FLAT,
    BOX_INFO,
}

data class CustomerDetailRow(
    val label: String,
    val value: String,
    val type: CustomerDetailRowType,
)

fun buildCustomerDetailRows(
    customer: CustomerLocationEntity,
    strings: AppStrings,
): List<CustomerDetailRow> = buildList {
    if (customer.customerCode.isNotBlank()) {
        add(
            CustomerDetailRow(
                label = strings.customerCodeLabel,
                value = customer.customerCode.trim(),
                type = CustomerDetailRowType.CUSTOMER_CODE,
            ),
        )
    }
    if (customer.name.isNotBlank()) {
        add(
            CustomerDetailRow(
                label = strings.customerNameLabel,
                value = customer.name.trim(),
                type = CustomerDetailRowType.CUSTOMER_NAME,
            ),
        )
    }
    if (customer.phone.isNotBlank()) {
        add(
            CustomerDetailRow(
                label = strings.phoneLabel,
                value = customer.phone.trim(),
                type = CustomerDetailRowType.PHONE,
            ),
        )
    }
    if (customer.floorFlat.isNotBlank()) {
        add(
            CustomerDetailRow(
                label = strings.floorFlatOptional,
                value = customer.floorFlat.trim(),
                type = CustomerDetailRowType.FLOOR_FLAT,
            ),
        )
    }
    if (customer.boxInfo.isNotBlank()) {
        add(
            CustomerDetailRow(
                label = strings.boxInfoOptional,
                value = customer.boxInfo.trim(),
                type = CustomerDetailRowType.BOX_INFO,
            ),
        )
    }
}
