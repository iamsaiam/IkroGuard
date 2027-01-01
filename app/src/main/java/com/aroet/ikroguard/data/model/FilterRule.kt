package com.aroet.ikroguard.data.model

data class FilterRule(
    val domain: String,
    val isBlacklist: Boolean = true, // true = block, false = whitelist (allow)
    val enabled: Boolean = true
)
