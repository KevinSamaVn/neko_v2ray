package com.v2ray.ang.dto

import androidx.annotation.StringRes
import com.v2ray.ang.R

/**
 * Result of subscription update operation
 */
data class SubscriptionUpdateResult(
    val configCount: Int = 0,      // Total configs updated
    val successCount: Int = 0,     // Subscriptions updated successfully
    val failureCount: Int = 0,     // Subscriptions failed to update
    val skipCount: Int = 0,        // Subscriptions skipped (disabled)
    val failure: SubscriptionFailure? = null,
    /** Only when just that was asked for. */
    val mark: String? = null
) {
    /**
     * Combine two results by adding their counts
     */
    operator fun plus(other: SubscriptionUpdateResult): SubscriptionUpdateResult {
        return SubscriptionUpdateResult(
            configCount = this.configCount + other.configCount,
            successCount = this.successCount + other.successCount,
            failureCount = this.failureCount + other.failureCount,
            skipCount = this.skipCount + other.skipCount,
            failure = this.failure ?: other.failure
        )
    }
}

/** Why a subscription brought no servers. [code] is the answer of the website, 0 when that was not the reason. */
data class SubscriptionFailure(val kind: Kind, val code: Int = 0) {
    enum class Kind(@param:StringRes val text: Int) {
        REFUSED(R.string.subscription_failed_refused),
        UNREACHABLE(R.string.subscription_failed_unreachable),
        NO_SERVERS(R.string.subscription_failed_no_servers),
    }
}

/** What an import brought; the first two are the counts of servers and subscriptions. */
data class ImportResult(val configs: Int, val subscriptions: Int, val update: SubscriptionUpdateResult = SubscriptionUpdateResult())
