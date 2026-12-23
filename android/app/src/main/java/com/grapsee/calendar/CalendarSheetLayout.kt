package com.grapsee.calendar

internal data class CalendarSheetLayout(val scrollWholeSheet:Boolean,val contentHeightDp:Float)

/** Keep the accepted reference geometry when ordinary space is available.
 *  Shallow screens and large accessibility fonts need a scrollable card,
 *  not clipped fixed actions. The inner layout always has finite bounds. */
internal fun calendarSheetLayout(availableHeightDp:Float,fontScale:Float):CalendarSheetLayout {
    val height=availableHeightDp.coerceAtLeast(0f)
    val scale=fontScale.coerceAtLeast(1f)
    val compact=height/scale < 360f
    return CalendarSheetLayout(compact,if(compact)maxOf(height,480f*scale) else height)
}
