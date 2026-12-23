package com.grapsee.calendar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.time.ZoneId

internal val LocalCalendarDisplayZone = staticCompositionLocalOf { ZoneId.systemDefault() }

/** Device clock zone is read-only for UI rendering; does not rewrite saved entries. */
@Composable internal fun rememberCalendarDisplayZone():ZoneId{
    val context=LocalContext.current.applicationContext
    var zone by remember{mutableStateOf(ZoneId.systemDefault())}
    DisposableEffect(context){
        val receiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){zone=ZoneId.systemDefault()}
        }
        val filter=IntentFilter(Intent.ACTION_TIMEZONE_CHANGED)
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver,filter)
        zone=ZoneId.systemDefault()
        onDispose{context.unregisterReceiver(receiver)}
    }
    return zone
}
