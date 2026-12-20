package com.healthplus.kit

import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

/**
 * API conventions §3: one body for every workflow decision (approve or reject a submission, a review, a request),
 * sent as `PUT /things/{id}/decision`. It replaces the old `/decide`, `/approve` and `/reject` forms and their
 * `approved` / `approve` / `complete` flags.
 */
enum class Decision { APPROVED, REJECTED }

data class DecisionRequest(
    @field:NotNull val decision: Decision? = null,
    @field:Size(max = 500) val reason: String? = null,
) {
    val approved: Boolean get() = decision == Decision.APPROVED
}

/** The same decision for many at once: `PUT /things/decisions`. */
data class BulkDecisionRequest(
    @field:Size(min = 1, max = 200) val ids: List<Long> = emptyList(),
    @field:NotNull val decision: Decision? = null,
    @field:Size(max = 500) val reason: String? = null,
) {
    val approved: Boolean get() = decision == Decision.APPROVED
}
