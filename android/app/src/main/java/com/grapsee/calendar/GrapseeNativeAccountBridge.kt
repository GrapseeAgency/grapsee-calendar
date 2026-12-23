package com.grapsee.calendar

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import net.openid.appauth.AppAuthConfiguration
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.CodeVerifierUtil
import net.openid.appauth.NoClientAuthentication
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenResponse
import net.openid.appauth.connectivity.ConnectionBuilder
import org.json.JSONObject

/** Only the short-lived account identity is exposed to a Compose screen. */
internal data class GrapseeAccountProfile(
    val displayName: String?, val email: String?, val expiryMillis: Long,
) {
    override fun toString():String = "GrapseeAccountProfile(redacted)"
}
internal enum class GrapseeUnlinkResult { RevokedAndRemoved, RemovedLocallyOnly, CouldNotConfirmLocalRemoval }

/**
 * Network actions are available only through the explicit linked-account workflow.
 * This bridge supplies no authority fallback, public client ID or callback itself.
 */
internal class GrapseeNativeAccountBridge(
    context: Context,
    private val deployment: CalendarIdentityDeployment,
    private val secureStore: GrapseeIdentitySessionStore,
    private val callbacks: CalendarRawCallbackGate,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val gate = Mutex()
    private val txn = CalendarIdentityTransaction()
    private val transport = DirectIdentityTransport(deployment.validated())
    private val auth = AuthorizationService(context.applicationContext,
        AppAuthConfiguration.Builder().setConnectionBuilder(transport).build())

    suspend fun currentProfile(): GrapseeAccountProfile? = withContext(Dispatchers.IO) {
        secureStore.load(clock())?.takeIf(::belongsToCurrentDeployment)
            ?.let { GrapseeAccountProfile(it.displayName,it.email,it.expiresAtEpochMillis) }
    }

    suspend fun hasPendingRemoval(): Boolean = withContext(Dispatchers.IO) { secureStore.hasPendingRemoval() }

    /** Call following an explicit Link action; host launches the returned external browser intent. */
    suspend fun startLink(): Intent = gate.withLock {
        cancelPending()
        check(!hasPendingRemoval() && currentProfile()==null && !hasPendingRemoval()){"Unlink the current account first."}
        val metadata = transport.discovery()
        val fresh = {
            // AppAuth's secure random URL alphabet also fits state and nonce.
            CodeVerifierUtil.generateRandomCodeVerifier()
        }
        val request = AuthorizationRequest.Builder(
            AuthorizationServiceConfiguration(Uri.parse(deployment.authorizationEndpoint),Uri.parse(deployment.tokenEndpoint)),
            deployment.clientId,ResponseTypeValues.CODE,Uri.parse(deployment.redirectUri)
        ).setScope("openid profile email").setState(fresh()).setNonce(fresh()).setCodeVerifier(fresh()).build()
        check(request.codeVerifierChallengeMethod=="S256")
        val pending = txn.begin(deployment,metadata,fresh(),requireNotNull(request.state),requireNotNull(request.nonce),
            requireNotNull(request.codeVerifierChallenge),seconds())
        try {
            require(callbacks.reserve(pending))
            withContext(Dispatchers.Main.immediate) { auth.getAuthorizationRequestIntent(request) }
        } catch(failure: Exception) {
            cancelPending()
            throw failure
        }
    }

    /** No callback is trusted merely because another Android activity returns an Intent. */
    suspend fun finishLink(data:Intent?): GrapseeAccountProfile? = gate.withLock {
        val pending=txn.current() ?: return@withLock null
        try {
            if(data==null || !callbacks.didForward(pending.requestId) ||
                seconds() !in pending.createdAtEpochSeconds until pending.deadlineEpochSeconds)
                return@withLock null
            val response=AuthorizationResponse.fromIntent(data) ?: return@withLock null
            val sent=response.request
            val verifier=sent.codeVerifier ?: return@withLock null
            if(response.state != pending.state || sent.state != pending.state || sent.nonce != pending.nonce ||
                sent.clientId != pending.clientId || sent.redirectUri.toString() != pending.redirectUri ||
                sent.configuration.authorizationEndpoint.toString()!=deployment.authorizationEndpoint ||
                sent.configuration.tokenEndpoint.toString()!=deployment.tokenEndpoint ||
                sent.responseType != ResponseTypeValues.CODE || sent.scope?.split(' ')?.toSet()!=IDENTITY_SCOPES ||
                sent.codeVerifierChallengeMethod != "S256" || sent.codeVerifierChallenge != pending.codeChallenge ||
                CodeVerifierUtil.deriveCodeVerifierChallenge(verifier) != pending.codeChallenge ||
                !callbacks.matchesForwardedCode(pending.requestId,response.authorizationCode)) return@withLock null

            val token=exchange(response)
            val bearer=token.accessToken?.takeIf{it.length in 1..16_384 && it.all { c->c.code in 33..126 }}
                ?: return@withLock null
            if(!"Bearer".equals(token.tokenType,ignoreCase=true) || token.refreshToken!=null ||
                (token.scope?.split(' ')?.toSet()?.let{it!=IDENTITY_SCOPES}==true))return@withLock null
            val expiryMs=token.accessTokenExpirationTime?.takeIf{it>clock()} ?: return@withLock null
            val jwt=token.idToken?.takeIf{it.length in 1..24_576} ?: return@withLock null
            val claims=withContext(Dispatchers.IO) {
                verifyCalendarIdToken(jwt,transport.readJwks(),deployment.idTokenSigningAlgorithm,bearer)
            }
            val checkedAt=seconds()
            if(claims.issuer!=pending.issuer || claims.nonce!=pending.nonce ||
                claims.audience!=setOf(pending.clientId) ||
                (claims.authorizedParty!=null && claims.authorizedParty!=pending.clientId) ||
                claims.subject.isBlank() || claims.subject.length>255 || claims.subject.any{it.code !in 33..126} ||
                checkedAt !in pending.createdAtEpochSeconds until pending.deadlineEpochSeconds ||
                claims.issuedAt !in (pending.createdAtEpochSeconds-60).coerceAtLeast(0)..(checkedAt+60) ||
                claims.expiresAt<=checkedAt || claims.expiresAt<=claims.issuedAt) return@withLock null
            val info=transport.userInfo(bearer)
            val principal=txn.finish(deployment,CalendarVerifiedIdentityResult(
                requestId=pending.requestId,callbackState=requireNotNull(response.state),
                nonce=claims.nonce,codeChallenge=requireNotNull(sent.codeVerifierChallenge),
                signatureAlgorithm=claims.algorithm,issuer=claims.issuer,redirectUri=sent.redirectUri.toString(),
                clientId=sent.clientId,subject=claims.subject,userInfoSubject=info.getString("sub"),
                audience=claims.audience,authorizedParty=claims.authorizedParty,
                issuedAtEpochSeconds=claims.issuedAt,expiresAtEpochSeconds=claims.expiresAt
            ),seconds()) ?: return@withLock null
            // Display fields are not identity keys. Ignore unverified or harmful presentation data.
            val name=info.optString("name").trim().takeIf{it.length in 1..160 && it.none(Char::isISOControl)}
            val mail=if(info.optBoolean("email_verified",false))info.optString("email").trim()
                .takeIf{it.length in 3..254 && it.count{c->c=='@'}==1 && it.none{c->c.isISOControl()||c.isWhitespace()}}
                else null
            val signedExpiry=principal.expiresAtEpochSeconds.coerceAtMost(Long.MAX_VALUE/1000)*1000
            val session=GrapseeIdentitySession(issuer=principal.issuer,clientId=principal.clientId,
                sub=principal.subject,displayName=name,email=mail,accessToken=bearer,
                expiresAtEpochMillis=minOf(expiryMs,signedExpiry))
            if (!withContext(Dispatchers.IO){secureStore.save(session,clock())})return@withLock null
            GrapseeAccountProfile(session.displayName,session.email,session.expiresAtEpochMillis)
        } catch(cancelled:CancellationException) {
            throw cancelled
        } catch(_:Exception) {
            // Errors are intentionally generic; callbacks, codes and bearer credentials are never logged.
            null
        } finally {
            callbacks.clear(pending.requestId)
            txn.cancel()
        }
    }

    fun cancelPending(){
        txn.current()?.let { callbacks.clear(it.requestId) }
        txn.cancel()
    }
    fun dispose(){cancelPending();auth.dispose()}

    /** Explicit unlink revokes when possible and clears local identity even offline.
     * This is app unlink, not a promise to clear independent GrapMail browser cookies.
     */
    suspend fun unlink(): GrapseeUnlinkResult = gate.withLock {
        cancelPending()
        withContext(Dispatchers.IO) {
            val prior=secureStore.load(clock())?.takeIf(::belongsToCurrentDeployment)
            if(!secureStore.clear())return@withContext GrapseeUnlinkResult.CouldNotConfirmLocalRemoval
            if(prior==null)return@withContext GrapseeUnlinkResult.RemovedLocallyOnly
            if(transport.revoke(prior.accessToken))GrapseeUnlinkResult.RevokedAndRemoved
            else GrapseeUnlinkResult.RemovedLocallyOnly
        }
    }

    private suspend fun exchange(response:AuthorizationResponse):TokenResponse =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { callback ->
                auth.performTokenRequest(response.createTokenExchangeRequest(),NoClientAuthentication.INSTANCE){token,_->
                    if(callback.isActive){
                        if(token!=null)callback.resume(token)
                        else callback.resumeWithException(IOException("Identity exchange did not complete."))
                    }
                }
            }
        }
    private fun belongsToCurrentDeployment(session:GrapseeIdentitySession):Boolean =
        session.issuer==deployment.issuer && session.clientId==deployment.clientId

    private fun seconds():Long=clock()/1000
}

/** Only pinned HTTPS URLs from activation config, platform TLS, no redirects, bounded response bodies. */
private class DirectIdentityTransport(private val config:CalendarIdentityDeployment):ConnectionBuilder {
    override fun openConnection(uri:Uri):HttpsURLConnection {
        val value=uri.toString()
        require(config.permitsDirectEndpointResponse(value,value,false))
        val connection=(URI(value).toURL().openConnection() as? HttpsURLConnection)
            ?: throw IOException("Secure issuer connection is required.")
        connection.instanceFollowRedirects=false
        connection.useCaches=false
        connection.connectTimeout=12_000
        connection.readTimeout=12_000
        return connection
    }

    suspend fun discovery():CalendarIdentityDiscovery=withContext(Dispatchers.IO) {
        val j=readJson(config.discoveryUrl,32_768)
        fun set(name:String):Set<String> {
            val values=j.getJSONArray(name)
            require(values.length() in 1..128)
            return (0 until values.length()).map(values::getString).toSet()
        }
        CalendarIdentityDiscovery(
            issuer=j.getString("issuer"),authorizationEndpoint=j.getString("authorization_endpoint"),
            tokenEndpoint=j.getString("token_endpoint"),userInfoEndpoint=j.getString("userinfo_endpoint"),
            revocationEndpoint=j.getString("revocation_endpoint"),jwksUri=j.getString("jwks_uri"),
            idTokenSigningAlgorithms=set("id_token_signing_alg_values_supported"),
            codeChallengeMethods=set("code_challenge_methods_supported"),grantTypes=set("grant_types_supported"),
            responseTypes=set("response_types_supported"),tokenEndpointAuthMethods=set("token_endpoint_auth_methods_supported"),
            scopes=set("scopes_supported")
        ).also(config::requireDiscovery).also {
            require("none" in set("revocation_endpoint_auth_methods_supported"))
        }
    }

    fun readJwks():String=read(config.jwksUri,65_536)
    suspend fun userInfo(access:String):JSONObject=withContext(Dispatchers.IO){
        readJson(config.userInfoEndpoint,24_576,access)
    }

    fun revoke(access:String):Boolean=runCatching {
        val c=openConnection(Uri.parse(config.revocationEndpoint))
        try {
            val body=(listOf("token" to access,"token_type_hint" to "access_token","client_id" to config.clientId)
                .joinToString("&") { (k,v)->k+"="+URLEncoder.encode(v,UTF_8.name()) }).toByteArray(UTF_8)
            c.requestMethod="POST"
            c.doOutput=true
            c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use{it.write(body)}
            c.responseCode in 200..299 && config.permitsDirectEndpointResponse(config.revocationEndpoint,c.url.toString(),false)
        } finally { c.disconnect() }
    }.getOrDefault(false)

    private fun readJson(url:String,limit:Int,access:String?=null)=JSONObject(read(url,limit,access))
    private fun read(url:String,limit:Int,access:String?=null):String {
        val c=openConnection(Uri.parse(url))
        try {
            c.setRequestProperty("Accept","application/json")
            if(access!=null)c.setRequestProperty("Authorization","Bearer "+access)
            if(c.responseCode != 200 || !config.permitsDirectEndpointResponse(url,c.url.toString(),false))
                throw IOException("Identity endpoint did not return the required response.")
            val out=ByteArrayOutputStream()
            c.inputStream.use { reader->
                val buffer=ByteArray(4096)
                while(true){
                    val n=reader.read(buffer)
                    if(n<0)break
                    if(out.size()+n>limit)throw IOException("Identity response exceeded its allowed size.")
                    out.write(buffer,0,n)
                }
            }
            return out.toString(UTF_8.name())
        } finally { c.disconnect() }
    }
}
