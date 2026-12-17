package com.oneclick.locationfinder.core.database

data class CustomerDisplayState(
    val isPending: Boolean,
    val primaryLabel: String,
    val secondaryLabel: String?,
)

fun CustomerLocationEntity.toDisplayState(): CustomerDisplayState {
    val code = customerCode.trim()
    val customerName = name.trim()
    val pending = isDraft || (code.isBlank() && customerName.isBlank())
    return CustomerDisplayState(
        isPending = pending,
        primaryLabel = if (code.isNotBlank()) code else customerName,
        secondaryLabel = if (code.isNotBlank() && customerName.isNotBlank()) customerName else null,
    )
}
