package com.example.saferide.domain

import java.security.MessageDigest

/**
 * Generates deterministic one-way pseudonymous references so backend aggregation can count
 * independent contributors and distinct rides without storing user emails, display names,
 * phone numbers, or local ride IDs in public hazard documents.
 */
object ContributorPseudonymGenerator {

    private const val CONTRIBUTOR_DOMAIN = "saferide-contributor-v1"
    private const val RIDE_DOMAIN = "saferide-ride-v1"

    fun pseudonymousContributorRef(uid: String): String {
        require(uid.isNotBlank()) { "Authenticated UID is required for contributor pseudonym." }
        return sha256Hex("$CONTRIBUTOR_DOMAIN:$uid").take(32)
    }

    fun pseudonymousRideRef(uid: String, rawRideId: String): String {
        require(uid.isNotBlank() && rawRideId.isNotBlank()) {
            "Authenticated UID and ride ID are required for ride pseudonym."
        }
        return sha256Hex("$RIDE_DOMAIN:$uid:$rawRideId").take(32)
    }

    fun deterministicFeedbackId(
        uid: String,
        communityHazardId: String,
        feedbackTypeName: String,
        bucketWindowKey: Long
    ): String {
        return "fb_${sha256Hex("fb:$uid:$communityHazardId:$feedbackTypeName:$bucketWindowKey").take(24)}"
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val hex = (b.toInt() and 0xFF).toString(16).padStart(2, '0')
                append(hex)
            }
        }
    }
}
