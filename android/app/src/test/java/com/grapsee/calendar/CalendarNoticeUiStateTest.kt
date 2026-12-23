package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarNoticeUiStateTest {
    @Test fun revokedOsPermissionDoesNotHideSavedOptIn() {
        val before=calendarNoticeUiState(true,true,true)
        assertTrue(before.preferenceChecked)
        assertTrue(before.deliveryActive)
        val revoked=calendarNoticeUiState(true,true,false)
        // The user can now toggle the existing opt-in OFF without asking Android again.
        assertTrue(revoked.preferenceChecked)
        assertFalse(revoked.deliveryActive)
        assertTrue(revoked.blockedByDevice)
        val optedOut=calendarNoticeUiState(false,true,false)
        assertFalse(optedOut.preferenceChecked)
        assertFalse(optedOut.blockedByDevice)
        val restored=calendarNoticeUiState(false,true,true)
        assertFalse(restored.deliveryActive)
    }

    @Test fun previewCannotShowActiveNotificationsEvenWithSeededPreferenceAndGrant() {
        for(optIn in listOf(false,true)) for(grant in listOf(false,true)) {
            assertEquals(CalendarNoticeUiState(false,false,false),calendarNoticeUiState(optIn,false,grant))
        }
    }

    @Test fun disabledPreferenceNeverClaimsDeviceBlocked() {
        for(grant in listOf(false,true)) {
            assertEquals(CalendarNoticeUiState(false,false,false),calendarNoticeUiState(false,true,grant))
        }
    }
}
