package com.grapsee.calendar

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.openid.appauth.RedirectUriReceiverActivity

private val runtimeDeployment by lazy {
    configuredCalendarIdentity(BuildConfig.CALENDAR_NATIVE_IDENTITY_ENABLED, BuildConfig.CALENDAR_NATIVE_IDENTITY_CLIENT_ID)
}

internal val calendarRawCallbackGate = CalendarRawCallbackGate()

private fun verifiedCalendarAssociation(context: Context): Boolean {
    if (runtimeDeployment == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return runCatching {
        val domain = context.getSystemService(DomainVerificationManager::class.java)
            .getDomainVerificationUserState(context.packageName)
        domain?.isLinkHandlingAllowed == true &&
            domain.hostToStateMap[CALENDAR_ANDROID_CALLBACK_HOST] == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
    }.getOrDefault(false)
}

/** Exported HTTPS association boundary. The AppAuth receiver itself is private. */
class CalendarIdentityCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val raw = intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString
            if (raw != null && verifiedCalendarAssociation(this) &&
                calendarRawCallbackGate.forward(raw, System.currentTimeMillis() / 1000L)) {
                // Forward validated data only; caller-supplied extras and flags are never forwarded.
                startActivity(Intent(this, RedirectUriReceiverActivity::class.java).setData(Uri.parse(raw)))
            }
        } catch (_: Exception) {
            // No personal data, state or URLs in logs.
        } finally {
            finish()
        }
    }
}

internal data class CalendarNativeAccountUi(
    val available: Boolean = false,
    val profile: GrapseeAccountProfile? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val localRemovalPending: Boolean = false,
)

internal class CalendarNativeAccountOwner(private val app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val configured = runtimeDeployment
    private val sessionStore by lazy { GrapseeIdentitySessionStore(app) }
    private val service = lazy {
        configured?.let { GrapseeNativeAccountBridge(app, it, sessionStore, callbacks = calendarRawCallbackGate) }
    }
    private val bridge by service
    private var awaitingBrowser = false
    private var stateVersion = 0L
    private var expiry: Job? = null
    var ui by mutableStateOf(CalendarNativeAccountUi())
        private set

    /** This is a local-only status read. In particular opening Account is not a network action. */
    fun panelOpened() {
        if (configured == null || ui.busy) return
        val requestedVersion = stateVersion
        scope.launch {
            try {
                val local = bridge?.currentProfile()
                val pending = bridge?.hasPendingRemoval() == true
                if (!ui.busy && stateVersion == requestedVersion) publish(local, localRemovalPending = pending)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!ui.busy && stateVersion == requestedVersion) publish(null, "Couldn’t read the saved account link.", localRemovalPending = true)
            }
        }
    }

    /** Only the explicit button in Account & Settings calls this. */
    fun link(launchBrowser: (Intent) -> Unit) {
        if (ui.busy || ui.profile != null || ui.localRemovalPending || configured == null) return
        if (!verifiedCalendarAssociation(app)) {
            ui = CalendarNativeAccountUi(message = "Account linking needs a verified app link. Calendar still works offline.")
            return
        }
        stateVersion++
        ui = ui.copy(busy = true, message = null)
        scope.launch {
            try {
                val service = requireNotNull(bridge)
                val request = service.startLink()
                awaitingBrowser = true
                launchBrowser(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                awaitingBrowser = false
                bridge?.cancelPending()
                publish(null, "Couldn’t start account linking. Your Calendar is unchanged.",
                    localRemovalPending = bridge?.hasPendingRemoval() == true)
            }
        }
    }

    fun browserResult(data: Intent?) {
        if (!awaitingBrowser) return
        awaitingBrowser = false
        scope.launch {
            val service = bridge ?: return@launch
            if (data == null || !verifiedCalendarAssociation(app)) {
                service.cancelPending()
                publish(null, "Account linking wasn’t completed. You can keep using Calendar offline.")
            } else {
                val linked = service.finishLink(data)
                publish(linked, if (linked == null) "Account linking wasn’t completed. Calendar is unchanged." else null,
                    localRemovalPending = service.hasPendingRemoval())
            }
        }
    }

    /** Only the confirmed user action calls unlink; no revocation on startup, expiry, or navigation. */
    fun unlink() {
        if (ui.busy || (ui.profile == null && !ui.localRemovalPending) || configured == null) return
        stateVersion++
        ui = ui.copy(busy = true, message = null)
        scope.launch {
            val service = requireNotNull(bridge)
            try {
                when (service.unlink()) {
                    GrapseeUnlinkResult.RevokedAndRemoved -> publish(null, "Account removed from Calendar.")
                    GrapseeUnlinkResult.RemovedLocallyOnly ->
                        publish(null, "Account removed on this device. Grapsee couldn’t confirm online revocation.")
                    GrapseeUnlinkResult.CouldNotConfirmLocalRemoval ->
                        publish(null, "Couldn’t confirm account removal. Please try again.", localRemovalPending = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                publish(null, "Couldn’t finish account removal. Please try again.", localRemovalPending = true)
            }
        }
    }

    private fun publish(profile: GrapseeAccountProfile?, message: String? = null, localRemovalPending: Boolean = false) {
        val active = profile?.takeUnless { localRemovalPending }?.takeIf { it.expiryMillis > System.currentTimeMillis() }
        ui = CalendarNativeAccountUi(verifiedCalendarAssociation(app), active, message = message, localRemovalPending = localRemovalPending)
        expiry?.cancel()
        expiry = active?.let {
            scope.launch {
                while (it.expiryMillis > System.currentTimeMillis()) {
                    delay((it.expiryMillis - System.currentTimeMillis()).coerceIn(1, 20_000))
                }
                if (!ui.busy && ui.profile == it) {
                    publish(null, "Account link expired. Calendar still works offline.")
                }
            }
        }
    }

    override fun onCleared() {
        scope.cancel()
        if (service.isInitialized()) bridge?.dispose()
    }
}
