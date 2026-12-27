package io.github.wristtunes.ui.navigation

/**
 * Pure, testable back/forward navigation history tracker for Wear OS swipe navigation.
 *
 * Tracks the active back stack using each `NavBackStackEntry`'s unique [id] alongside its
 * concrete [route] string (including encoded arguments) so that:
 * - Swiping back (popping) records dismissed screens onto [forwardStack].
 * - Swiping forward (right-to-left) pops the top route from [forwardStack] and pushes it
 *   without discarding the remaining deeper forward history.
 * - Picking a different branch clears [forwardStack], while re-opening the exact next
 *   route in [forwardStack] preserves deeper forward screens (e.g. Player).
 * - Transient auth/onboarding routes and explicit picker-commit pops are excluded.
 */
class ForwardHistoryTracker(
    private val excludedRoutes: Set<String> = DEFAULT_EXCLUDED_ROUTES
) {
    data class Entry(
        val id: String,
        val route: String
    )

    private val backStack = mutableListOf<Entry>()
    private val forwardStack = mutableListOf<String>()

    private var pendingForwardRoute: String? = null
    private var suppressNextPopCapture: Boolean = false

    val nextForwardRoute: String?
        get() = forwardStack.lastOrNull()

    val canGoForward: Boolean
        get() = forwardStack.isNotEmpty()

    val forwardDepth: Int
        get() = forwardStack.size

    fun forwardSnapshot(): List<String> = forwardStack.toList()

    /**
     * Requests popping the next route to navigate forward.
     * Caller must invoke `navController.navigate(route) { launchSingleTop = true }`.
     */
    fun consumeNextForwardRoute(): String? {
        val route = forwardStack.removeLastOrNull() ?: return null
        pendingForwardRoute = route
        return route
    }

    /**
     * Prevents the very next back-stack pop from being pushed onto [forwardStack]
     * (used when a picker screen auto-closes after committing a selection).
     */
    fun suppressNextPop() {
        suppressNextPopCapture = true
    }

    /**
     * Clears forward history (used on logout, auth reset, or full stack replacement).
     */
    fun clearForward() {
        forwardStack.clear()
        pendingForwardRoute = null
        suppressNextPopCapture = false
    }

    /**
     * Resets all tracked state.
     */
    fun reset() {
        backStack.clear()
        clearForward()
    }

    /**
     * Records a destination change observed from `NavController.OnDestinationChangedListener`.
     *
     * @param entryId Unique `NavBackStackEntry.id`.
     * @param concreteRoute Concrete route string (with substituted encoded arguments).
     * @param previousEntryId `NavController.previousBackStackEntry?.id`, or `null` at the root.
     */
    fun onDestinationChanged(
        entryId: String,
        concreteRoute: String,
        previousEntryId: String?
    ) {
        if (concreteRoute.isBlank()) return

        // Duplicate notification for the current top entry.
        if (backStack.lastOrNull()?.id == entryId) {
            return
        }

        // Root replacement (e.g. popUpTo(HOME) { inclusive = true }).
        if (previousEntryId == null) {
            val existingIndex = backStack.indexOfFirst { it.id == entryId }
            if (existingIndex >= 0) {
                capturePoppedRange(fromExclusive = existingIndex)
                backStack.subList(existingIndex + 1, backStack.size).clear()
            } else {
                backStack.clear()
                backStack.add(Entry(id = entryId, route = concreteRoute))
                clearForward()
            }
            return
        }

        val existingIndex = backStack.indexOfFirst { it.id == entryId }
        if (existingIndex >= 0) {
            capturePoppedRange(fromExclusive = existingIndex)
            backStack.subList(existingIndex + 1, backStack.size).clear()
            return
        }

        // If `previousEntryId` is deeper than the current top (non-inclusive popUpTo + push),
        // align our tracked back stack to `previousEntryId` before appending the new entry.
        val prevIndex = backStack.indexOfFirst { it.id == previousEntryId }
        val replacedIntermediate = prevIndex >= 0 && prevIndex < backStack.lastIndex
        if (replacedIntermediate) {
            backStack.subList(prevIndex + 1, backStack.size).clear()
        }

        backStack.add(Entry(id = entryId, route = concreteRoute))

        val pending = pendingForwardRoute
        pendingForwardRoute = null
        suppressNextPopCapture = false

        when {
            replacedIntermediate -> forwardStack.clear()
            pending != null && pending == concreteRoute -> Unit
            forwardStack.lastOrNull() == concreteRoute -> {
                // User manually re-entered the exact route they just swiped back from;
                // preserve any deeper screens (e.g. Player) so forward swipe stays intact.
                forwardStack.removeAt(forwardStack.lastIndex)
            }
            else -> forwardStack.clear()
        }
    }

    private fun capturePoppedRange(fromExclusive: Int) {
        val suppress = suppressNextPopCapture
        suppressNextPopCapture = false
        pendingForwardRoute = null
        if (suppress) return

        // Push popped entries in reverse-stack order (Wait: walk from index+1 to top so
        // if 2 entries were popped together, index+1 sits directly on top of forwardStack).
        for (i in backStack.lastIndex downTo fromExclusive + 1) {
            val poppedRoute = backStack[i].route
            if (poppedRoute !in excludedRoutes) {
                forwardStack.add(poppedRoute)
            }
        }
    }

    companion object {
        val DEFAULT_EXCLUDED_ROUTES = setOf(
            "auth",
            "manual_auth",
            "servers"
        )
    }
}
