package com.pridefulapps.ads.config

private val AD_UNIT_ID = Regex("""ca-app-pub-\d{16}/\d{10}""")

/** Zeros copied from an example would otherwise replace a real ID and show no ads. */
private val PLACEHOLDER_ID = Regex("""ca-app-pub-(0{16}/\d{10}|\d{16}/0{10})""")

/** The ID without spaces, "" when it is empty on purpose, or null when it can't be an ad unit ID. */
internal fun cleanAdUnitId(value: String): String? =
    value.trim().takeIf { it.isEmpty() || (AD_UNIT_ID.matches(it) && !PLACEHOLDER_ID.matches(it)) }
