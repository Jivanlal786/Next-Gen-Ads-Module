package com.pridefulapps.ads.core

/**
 * Tells the app's own screens from those of other SDKs (payment, login, ad networks), which must not get an
 * app open ad on top. A class is the app's own when it shares the start of a known package.
 */
internal class OwnScreens(knownPackages: List<String>) {

    private val roots = knownPackages.filter { it.isNotBlank() }.map(::rootOf).toSet()

    fun isOwn(className: String): Boolean = roots.any { className == it || className.startsWith("$it.") }

    /** "com.shop.app.ui" gives "com.shop", and "in.co.shop.app" gives "in.co.shop". */
    private fun rootOf(packageName: String): String {
        val parts = packageName.split('.')
        val count = if (parts.getOrNull(1) in SECOND_LEVEL_DOMAINS) 3 else 2
        return parts.take(count).joinToString(".")
    }

    private companion object {
        val SECOND_LEVEL_DOMAINS = setOf("co", "com", "org", "net", "gov", "ac", "edu")
    }
}
