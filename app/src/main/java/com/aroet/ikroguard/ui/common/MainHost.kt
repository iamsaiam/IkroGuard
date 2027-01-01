package com.aroet.ikroguard.ui.common

/** What the screens (fragments) may ask the hosting MainActivity to do. */
interface MainHost {

    /**
     * Runs [onAuthorized] right away when app lock is off (or the user verified a moment ago),
     * otherwise asks for fingerprint / face / screen lock first.
     */
    fun requireAuth(onDenied: (() -> Unit)? = null, onAuthorized: () -> Unit)

    /** Turns protection on or off, handling permissions and authentication. */
    fun toggleProtection()

    /** Selects a bottom-navigation tab (use the R.id.nav_* ids). */
    fun switchToTab(itemId: Int)
}

fun androidx.fragment.app.Fragment.host(): MainHost = requireActivity() as MainHost
