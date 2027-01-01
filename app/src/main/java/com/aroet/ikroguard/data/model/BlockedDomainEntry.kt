package com.aroet.ikroguard.data.model

/** Category of a blocked DNS lookup. */
object BlockCategory {
    const val ADULT = 1
    const val AD = 2
    const val CUSTOM = 3
}

data class BlockedDomainEntry(
    val domain: String,
    val timestampMillis: Long,
    val category: Int = BlockCategory.ADULT
)
