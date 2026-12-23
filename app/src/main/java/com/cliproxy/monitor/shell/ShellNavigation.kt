package com.cliproxy.monitor.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Top-level navigation destinations for the CLIProxy Monitor shell.
 */
enum class AppDestination(val label: String) {
    Dashboard("Dashboard"),
    BurnRate("Burn Rate"),
    Configuration("Configuration"),
}

/**
 * Immutable UI state for the three-destination app navigation shell.
 */
data class ShellState(
    val currentDestination: AppDestination = AppDestination.Dashboard,
    val destinations: List<AppDestination> = AppDestination.entries,
)

/**
 * Pure-Kotlin state controller managing navigation between shell destinations.
 */
class ShellController(
    initialDestination: AppDestination = AppDestination.Dashboard,
) {
    private val _state = MutableStateFlow(ShellState(currentDestination = initialDestination))

    /** Observable navigation state for UI and unit tests. */
    val state: StateFlow<ShellState> = _state.asStateFlow()

    /** Switches the active shell destination if it differs from the current one. */
    fun selectDestination(destination: AppDestination) {
        _state.update { current ->
            if (current.currentDestination == destination) {
                current
            } else {
                current.copy(currentDestination = destination)
            }
        }
    }

    /**
     * Handles back navigation inside the shell.
     *
     * @return `true` if the shell navigated back to [AppDestination.Dashboard], or `false` if already there.
     */
    fun navigateBack(): Boolean {
        if (_state.value.currentDestination == AppDestination.Dashboard) {
            return false
        }
        selectDestination(AppDestination.Dashboard)
        return true
    }
}
