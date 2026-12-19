package io.droyagent.app.freefall.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyDefaultsTest {
    @Test
    fun driveAndRiskyActionsRequireExplicitOptIn() {
        val settings = PersistedSettings()
        assertFalse(settings.driveConsent)
        assertTrue(settings.confirmRisky)
    }
}
