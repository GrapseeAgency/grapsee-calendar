package com.grapsee.calendar

internal data class CalendarNoticeUiState(
    val preferenceChecked:Boolean,
    val deliveryActive:Boolean,
    val blockedByDevice:Boolean,
)

/**
 * The switch is the app's saved preference, not the operating system's grant.
 * Otherwise revoking the grant hides the saved opt-in and makes opting out
 * impossible. Preview remains off regardless of any seeded preference.
 */
internal fun calendarNoticeUiState(
    localEnabled:Boolean, allowDelivery:Boolean, permissionGranted:Boolean,
):CalendarNoticeUiState {
    val preference=allowDelivery && localEnabled
    return CalendarNoticeUiState(
        preferenceChecked=preference,
        deliveryActive=preference && permissionGranted,
        blockedByDevice=preference && !permissionGranted,
    )
}
