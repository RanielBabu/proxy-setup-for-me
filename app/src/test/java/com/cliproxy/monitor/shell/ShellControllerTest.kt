package com.cliproxy.monitor.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellControllerTest {

    @Test
    fun `initial state starts on Dashboard with both destinations`() {
        val controller = ShellController()

        val state = controller.state.value
        assertEquals(AppDestination.Dashboard, state.currentDestination)
        assertEquals(
            listOf(AppDestination.Dashboard, AppDestination.Connection),
            state.destinations,
        )
    }

    @Test
    fun `selectDestination switches to Connection and back to Dashboard`() {
        val controller = ShellController()

        controller.selectDestination(AppDestination.Connection)
        assertEquals(AppDestination.Connection, controller.state.value.currentDestination)

        controller.selectDestination(AppDestination.Dashboard)
        assertEquals(AppDestination.Dashboard, controller.state.value.currentDestination)
    }

    @Test
    fun `selectDestination with active destination keeps state unchanged`() {
        val controller = ShellController(initialDestination = AppDestination.Connection)
        val initialState = controller.state.value

        controller.selectDestination(AppDestination.Connection)

        assertEquals(initialState, controller.state.value)
    }

    @Test
    fun `navigateBack returns to Dashboard from Connection and returns false on Dashboard`() {
        val controller = ShellController()

        assertFalse(controller.navigateBack())
        assertEquals(AppDestination.Dashboard, controller.state.value.currentDestination)

        controller.selectDestination(AppDestination.Connection)
        assertTrue(controller.navigateBack())
        assertEquals(AppDestination.Dashboard, controller.state.value.currentDestination)
    }
}
