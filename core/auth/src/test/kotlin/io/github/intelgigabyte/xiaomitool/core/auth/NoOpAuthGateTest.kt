package io.github.intelgigabyte.xiaomitool.core.auth

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoOpAuthGateTest {
    @Test
    fun noOpAuthGate_alwaysPermitsEntry() = runTest {
        val repo = NoOpAuthRepository()
        val gate = NoOpAuthGate(repo)
        val state = gate.authState.first()

        assertFalse(gate.isRequired)
        assertEquals(AuthState.Bypassed, state)
        assertTrue(gate.canEnterMainApp(state))
        assertTrue(gate.canEnterMainApp(AuthState.Unauthenticated))
    }
}
