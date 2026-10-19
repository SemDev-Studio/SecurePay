package com.touchbase.agent.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Payment(
    val id: String = "",
    val accountId: String = "",
    val amount: Int = 0,
    val method: String = "",
    val reference: String? = null,
    val recordedBy: String = "",
    val createdAt: Long = 0L
)

@Serializable
data class RecordPaymentRequest(
    val accountId: String,
    val amount: Int,
    val method: String,
    val reference: String? = null,
    /** Exactly-once key generated per payment form; retries credit once. */
    val idempotencyKey: String? = null,
    /** True only after the agent confirms a near-identical payment is a separate one. */
    val confirmDuplicate: Boolean = false
)

@Serializable
data class RecordPaymentResponse(
    val payment: Payment,
    val account: Account
)
