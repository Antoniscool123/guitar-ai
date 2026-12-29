package com.aiguitarcoach.ui.navigation

/**
 * App-ruter. Hoveddestinationerne bor i [MainNavDestination] (låst fil) —
 * her tilføjes KUN den ekstra Settings-route, så enum'en ikke duplikeres.
 */
object AppDestination {
    const val SETTINGS = "settings"

    /** Alle gyldige ruter til navigationens start-/mellem-håndtering. */
    val allRoutes: List<String> =
        MainNavDestination.entries.map { it.route } + SETTINGS

    fun isMainRoute(route: String?): Boolean =
        MainNavDestination.entries.any { it.route == route }

    fun mainFromRoute(route: String?): MainNavDestination =
        MainNavDestination.entries.firstOrNull { it.route == route }
            ?: MainNavDestination.COACH

    fun isSettings(route: String?): Boolean = route == SETTINGS
}
