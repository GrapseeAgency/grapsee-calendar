import Foundation
import XCTest
@testable import CalendarIdentity

final class CalendarIdentityTests: XCTestCase {
  func testImmutableBuildRegistrationDefaultsDisabledAndRejectsWrongCallback() {
    let expected: [String: Any] = [
      "GrapseeIdentityEnabled": true, "GrapseeIdentityAssociationVerified": true,
      "GrapseeIdentityIssuer": "https://fictional.grapsee.com", "GrapseeIdentityClientID": "fictional-client",
      "GrapseeIdentityCallback": "https://grapsee.com/native/calendar/ios/callback",
      "GrapseeIdentityLogoutCallback": "https://grapsee.com/native/calendar/ios/logout",
      "GrapseeIdentitySigningAlgorithm": "RS256",
    ]
    XCTAssertNil(CalendarNativeBuildRegistration.read([:], bundleID: "com.grapsee.calendar"))
    XCTAssertNotNil(CalendarNativeBuildRegistration.read(expected, bundleID: "com.grapsee.calendar"))
    XCTAssertNil(CalendarNativeBuildRegistration.read(expected, bundleID: "other.app"))
    var changed = expected; changed["GrapseeIdentityAssociationVerified"] = false
    XCTAssertNil(CalendarNativeBuildRegistration.read(changed, bundleID: "com.grapsee.calendar"))
    changed = expected; changed["GrapseeIdentityCallback"] = "https://grapsee.com/other"
    XCTAssertNil(CalendarNativeBuildRegistration.read(changed, bundleID: "com.grapsee.calendar"))
    changed = expected; changed["GrapseeIdentityIssuer"] = "https://grapsee.com.other.test"
    XCTAssertNil(CalendarNativeBuildRegistration.read(changed, bundleID: "com.grapsee.calendar"))
  }

  @MainActor
  func testIdentityOnlyCodeFlowThenRevocationDoesNotCallBrowser() async throws {
    let test = try Fixture()
    XCTAssertEqual(try test.identity.state(), .guest)
    let label = try await test.identity.signIn()
    XCTAssertEqual(label.subject, "synthetic-subject")
    XCTAssertEqual(test.transport.fetched, [test.config.discovery, test.config.jwks])
    XCTAssertEqual(try test.identity.state(), .connected(label))
    let parameters = try XCTUnwrap(URLComponents(url: try XCTUnwrap(test.browser.opened.first),
                                                resolvingAgainstBaseURL: false)?.queryItems)
    XCTAssertEqual(parameters.first(where: { $0.name == "scope" })?.value, "openid")
    XCTAssertEqual(parameters.first(where: { $0.name == "code_challenge_method" })?.value, "S256")
    XCTAssertEqual(parameters.first(where: { $0.name == "state" })?.value, "fixture-state")
    XCTAssertEqual(parameters.first(where: { $0.name == "nonce" })?.value, "fixture-nonce")
    XCTAssertNil(parameters.first(where: { ["client_secret", "access_token", "code_verifier"].contains($0.name) }))
    XCTAssertEqual(test.transport.posts.first?.fields["code_verifier"], "fixture-verifier")
    XCTAssertEqual(test.transport.posts.first?.fields["redirect_uri"], test.config.callback.absoluteString)
    XCTAssertNil(test.transport.posts.first?.fields["client_secret"])
    try await test.identity.unlink()
    XCTAssertEqual(test.browser.opened.count, 1)
    XCTAssertEqual(test.transport.posts.last?.fields["token_type_hint"], "access_token")
    XCTAssertEqual(try test.identity.state(), .guest)
  }

  @MainActor
  func testMalformedOrUntrustedCallbackNeverExchangesCode() async throws {
    let attacks = [
      "https://app.example.test/callback?code=fixture-code&state=fixture-state",
      "https://app.example.test/callback?code=fixture-code&state=fixture-state&iss=https%3A%2F%2Fid.example.test&extra=ignored",
      "https://app.example.test/callback?code=fixture-code&state=fixture-state&iss=https%3A%2F%2Fwrong.example.test",
      "https://app.example.test/callback?code=abc&state=fixture-state&iss=https%3A%2F%2Fid.example.test",
      "https://app.example.test/callback?code=abc&state=wrong",
      "https://app.example.test/callback?code=abc&state=fixture-state&state=fixture-state",
      "https://app.example.test/callback?code=abc&state=fixture-state#unexpected",
      "https://app.example.test/callback/excess?code=abc&state=fixture-state",
      "https://different.example.test/callback?code=abc&state=fixture-state",
      "https://app.example.test/callback?code=abc&state=fixture-state&id_token=not-used",
      "https://app.example.test/callback?code=abc&state=fixture-state&iss=https%3A%2F%2Fwrong.example.test",
      "https://app.example.test/callback?error=access_denied&state=fixture-state",
    ]
    for value in attacks {
      let test = try Fixture()
      test.browser.override = URL(string: value)
      do { _ = try await test.identity.signIn(); XCTFail("Untrusted callback accepted") }
      catch { XCTAssertEqual(error as? IdentityError, .callback) }
      XCTAssertTrue(test.transport.posts.isEmpty)
      XCTAssertEqual(try test.identity.state(), .guest)
    }
  }

  @MainActor
  func testDiscoveryRejectsWrongIssuerForeignEndpointAndMissingPublicRevocation() async throws {
    let changes = [
      (#""authorization_response_iss_parameter_supported":true"#, #""authorization_response_iss_parameter_supported":false"#, false),
      (#""grant_types_supported":["authorization_code"]"#, #""grant_types_supported":["refresh_token"]"#, false),
      ("https://id.example.test", "https://other.example.test", true),
      ("https://id.example.test/api/auth/oauth/token", "https://other.example.test/api/auth/oauth/token", false),
      ("https://id.example.test/api/auth/oauth/revoke", "https://id.example.test/unrelated", false),
      ("https://id.example.test/.well-known/jwks.json", "https://other.example.test/.well-known/jwks.json", false),
      ("https://id.example.test/.well-known/jwks.json", "https://id.example.test/wrong-jwks.json", false),
      (#""revocation_endpoint_auth_methods_supported":["none"]"#, #""revocation_endpoint_auth_methods_supported":["client_secret_basic"]"#, false),
    ]
    for (old, new, replaceIssuerOnly) in changes {
      let test = try Fixture()
      if replaceIssuerOnly {
        test.transport.discovery = test.transport.discovery.replacingOccurrences(of: "\"issuer\":\"" + old, with: "\"issuer\":\"" + new)
      } else {
        test.transport.discovery = test.transport.discovery.replacingOccurrences(of: old, with: new)
      }
      do { _ = try await test.identity.signIn(); XCTFail("Invalid discovery accepted") }
      catch { XCTAssertEqual(error as? IdentityError, .configuration) }
      XCTAssertTrue(test.browser.opened.isEmpty)
      XCTAssertTrue(test.transport.posts.isEmpty)
    }
  }

  @MainActor
  func testWrongClaimsOrScopesAreNotStoredOrForwarded() async throws {
    for reason in ["iss", "aud", "azp", "nonce", "expired", "future", "alg", "scope"] {
      let test = try Fixture()
      test.tokens.failure = reason
      if reason == "scope" { test.transport.scope = "openid email" }
      do { _ = try await test.identity.signIn(); XCTFail("Invalid claims accepted") }
      catch { XCTAssertEqual(error as? IdentityError, reason == "scope" ? .response : .claims) }
      XCTAssertEqual(try test.identity.state(), .guest)
      XCTAssertEqual(test.transport.posts.count, 1) // no unverified-token forwarding
    }
  }

  @MainActor
  func testAccessTokenExpiryBoundsLocalSession() async throws {
    let test = try Fixture()
    test.transport.expiresIn = 90
    let label = try await test.identity.signIn()
    XCTAssertEqual(label.validUntil, Date(timeIntervalSince1970: 1_700_000_090))
    for invalid in [0, -1, 86401] {
      let fixture = try Fixture()
      fixture.transport.expiresIn = invalid
      do { _ = try await fixture.identity.signIn(); XCTFail("Invalid bearer expiry accepted") }
      catch { XCTAssertEqual(error as? IdentityError, .response) }
      XCTAssertEqual(try fixture.identity.state(), .guest)
    }
  }

  @MainActor
  func testUnexpectedRefreshTokenIsRejectedWithoutPersistenceOrFurtherRequests() async throws {
    let test = try Fixture()
    test.transport.refreshToken = "fictional-unexpected-refresh"
    do { _ = try await test.identity.signIn(); XCTFail("Unexpected refresh token accepted") }
    catch { XCTAssertEqual(error as? IdentityError, .response) }
    XCTAssertEqual(try test.identity.state(), .guest)
    XCTAssertEqual(test.transport.posts.count, 1)
    XCTAssertEqual(test.transport.fetched, [test.config.discovery])
  }

  @MainActor
  func testOfflineUnlinkImmediatelyStopsConnectedStateAndSupportsRetry() async throws {
    let test = try Fixture()
    _ = try await test.identity.signIn()
    test.transport.failRevoke = true
    do { try await test.identity.unlink(); XCTFail("Expected pending revoke") }
    catch { XCTAssertEqual(error as? IdentityError, .revocation) }
    XCTAssertEqual(try test.identity.state(), .unlinkPending)
    test.transport.failRevoke = false
    try await test.identity.unlink()
    XCTAssertEqual(test.browser.opened.count, 1)
    XCTAssertEqual(try test.identity.state(), .guest)
  }

  @MainActor
  func testProviderLogoutUsesSeparateClaimedCallbackAndUnlinksAfterUserCancels() async throws {
    let test = try Fixture()
    _ = try await test.identity.signIn()
    test.browser.cancel = true
    do { try await test.identity.signOutOfProviderAndUnlink(); XCTFail("Expected unconfirmed provider logout") }
    catch { XCTAssertEqual(error as? IdentityError, .browserCancelled) }
    let logout = try XCTUnwrap(test.browser.opened.last)
    XCTAssertEqual(logout.path, "/api/auth/oauth/logout")
    XCTAssertEqual(test.browser.callbacks.last, test.config.signOutCallback)
    XCTAssertEqual(test.transport.posts.last?.path, "/api/auth/oauth/revoke")
    XCTAssertEqual(try test.identity.state(), .guest)
  }

  @MainActor
  func testLockedStorageNeverReportsConnected() async throws {
    let test = try Fixture()
    test.store.failWrite = true
    do { _ = try await test.identity.signIn(); XCTFail("Persistence failure was ignored") }
    catch { XCTAssertEqual(error as? IdentityError, .storage) }
    XCTAssertEqual(try test.identity.state(), .guest)
    XCTAssertEqual(test.transport.posts.last?.path, "/api/auth/oauth/revoke")
  }

  @MainActor
  func testConfigurationRejectsNonHTTPSAndLocalPrivateAuthoritiesAndFormEscapesPlus() async throws {
    let callbacks = try [
      "https://app.example.test/callback", "https://app.example.test/sign-out",
    ].map { try XCTUnwrap(URL(string: $0)) }
    for issuer in ["http://id.example.test", "https://127.0.0.1", "https://id.local", "https://localhost", "https://user@id.example.test"] {
      XCTAssertThrowsError(try IdentityRegistration(issuer: XCTUnwrap(URL(string: issuer)), clientID: "test-client",
        callback: callbacks[0], signOutCallback: callbacks[1]))
    }
    XCTAssertEqual(CalendarIdentity.form(["a": "x+y &z"]), "a=x%2By%20%26z")
  }
}

// ACTUAL NETWORK IS NEVER USED: all .test URLs are fictional transport/browser adapter input.
@MainActor private struct Fixture {
  let config: IdentityRegistration
  let identity: CalendarIdentity
  let browser = Browser()
  let transport = Transport()
  let store = Store()
  let tokens = ClaimsReader()
  init() throws {
    config = try IdentityRegistration(issuer: XCTUnwrap(URL(string: "https://id.example.test")), clientID: "test-client",
      callback: XCTUnwrap(URL(string: "https://app.example.test/callback")),
      signOutCallback: XCTUnwrap(URL(string: "https://app.example.test/sign-out")))
    identity = CalendarIdentity(registration: config, browser: browser, transport: transport,
      store: store, claimsReader: tokens, proof: {
        IdentityProof(state: "fixture-state", nonce: "fixture-nonce", verifier: "fixture-verifier", challenge: "fixture-challenge")
      }, now: { Date(timeIntervalSince1970: 1_700_000_000) })
  }
}

@MainActor private final class Browser: CalendarIdentityBrowser {
  var opened = [URL]()
  var callbacks = [URL]()
  var override: URL?
  var cancel = false
  func open(_ url: URL, expecting callback: URL) async throws -> URL {
    opened.append(url); callbacks.append(callback)
    if cancel { throw IdentityError.browserCancelled }
    if let override { return override }
    return try XCTUnwrap(URL(string: callback.absoluteString + "?code=fixture-code&state=fixture-state&iss=https%3A%2F%2Fid.example.test"))
  }
}

@MainActor private final class Transport: CalendarIdentityTransport {
  var scope = "openid"
  var failRevoke = false
  var posts: [(path: String, fields: [String: String])] = []
  var discovery = """
  {"issuer":"https://id.example.test",
   "authorization_endpoint":"https://id.example.test/api/auth/oauth/authorize",
   "token_endpoint":"https://id.example.test/api/auth/oauth/token","jwks_uri":"https://id.example.test/.well-known/jwks.json",
   "revocation_endpoint":"https://id.example.test/api/auth/oauth/revoke",
   "end_session_endpoint":"https://id.example.test/api/auth/oauth/logout",
   "authorization_response_iss_parameter_supported":true,"grant_types_supported":["authorization_code"],"response_types_supported":["code"],"code_challenge_methods_supported":["S256"],
   "token_endpoint_auth_methods_supported":["none"],"revocation_endpoint_auth_methods_supported":["none"],
   "id_token_signing_alg_values_supported":["RS256"],"scopes_supported":["openid"]}
  """
  var fetched = [URL]()
  var refreshToken: String?
  var expiresIn = 1200
  func get(_ url: URL) async throws -> Data {
    fetched.append(url)
    if url.path == "/.well-known/jwks.json" { return Data("fixture-jwks".utf8) }
    return Data(discovery.utf8)
  }
  func post(_ url: URL, fields: [String: String], expectsJSON: Bool) async throws -> Data {
    posts.append((url.path, fields))
    if url.path == "/api/auth/oauth/token" {
      var fields: [String: Any] = ["expires_in": expiresIn, "id_token": "fictional-id", "access_token": "fictional-access", "token_type": "Bearer", "scope": scope]
      if let refreshToken { fields["refresh_token"] = refreshToken }
      return try JSONSerialization.data(withJSONObject: fields)
    }
    if failRevoke { throw IdentityError.unavailable }
    return Data()
  }
}

@MainActor private final class Store: CalendarIdentityStore {
  var value: RevocableCalendarIdentity?
  var failWrite = false
  func read() throws -> RevocableCalendarIdentity? { value }
  func write(_ item: RevocableCalendarIdentity) throws {
    if failWrite { throw IdentityError.storage }; value = item
  }
  func clear() throws { value = nil }
}

private final class ClaimsReader: CalendarIDTokenClaimsReader {
  var failure = ""
  func read(_ token: String, jwks: Data, accessToken: String) throws -> IdentityClaims {
    guard jwks == Data("fixture-jwks".utf8), accessToken == "fictional-access", token == "fictional-id" else {
      throw IdentityError.claims
    }
    let t = Date(timeIntervalSince1970: 1_700_000_000)
    return IdentityClaims(issuer: failure == "iss" ? "https://other.example.test" : "https://id.example.test",
      subject: "synthetic-subject", audience: failure == "aud" ? ["test-client", "extra-client"] : ["test-client"],
      authorizedParty: failure == "azp" ? "other-client" : nil, nonce: failure == "nonce" ? "wrong" : "fixture-nonce",
      issued: t.addingTimeInterval(failure == "future" ? 120 : -20),
      expires: t.addingTimeInterval(failure == "expired" ? -2 : 1200),
      algorithm: failure == "alg" ? "none" : "RS256")
  }
}

#if canImport(Security) && canImport(CryptoKit)
/// Fictional public-only fixture. Generated in memory locally; the private signing key
/// was discarded. No production credentials, endpoints or network are involved.
extension CalendarIdentityTests {
  func testAppleSecurityRS256PositiveWrongSignatureAndWrongTokenBinding() throws {
    let verifier = AppleRS256ClaimsReader()
    let jwks = Data(#"{"keys":[{"kty":"RSA","kid":"synthetic-key","use":"sig","alg":"RS256","n":"3egWYkdSO0RUZdYsn62LEvG85vCnr6cfTJdbeq4EHA_F1FxqoTD7CjNi6zU0trvcWVaalq0nFhWzsdZ_6Gna0G2MH4DN4-mtZqqNa_j1ttnBMzHEBN9i44_OcnxD4YVWD9a3de3kgcHxRwQgdT4iRhPISqDDbXRUoUpDc2R0xfeX_24oyYz95cYChfS1kfIybjYoH3D3RVvVpTjlSSSL3WUPeFJuXP96t3pmp2e28ETnrwz4yVO__SGjHkY7GJSMrGiT04l4RhstM8P3uSm-4M870v9ExG5bHn7P2vTkz0QjSni9oAPcfkzKfYcynjpbnYEqtYrZijbYM-id3XwGvw","e":"AQAB"}]}"#.utf8)
    let token = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6InN5bnRoZXRpYy1rZXkifQ.eyJpc3MiOiJodHRwczovL2lzc3Vlci5leGFtcGxlLnRlc3QiLCJzdWIiOiJzeW50aGV0aWMtc3ViamVjdCIsImF1ZCI6InN5bnRoZXRpYy1jYWxlbmRhciIsIm5vbmNlIjoic3ludGhldGljLW5vbmNlIiwiaWF0IjoxNzAwMDAwMDAwLCJleHAiOjE3MDAwMDEyMDAsImF0X2hhc2giOiJheThmZ3JxM3dZcjQwakloTWkwdEd3In0.DGQY3Dz0JY7oDZxbsdjVfVDUysyJ3d670MLhH_u_Q_eMNIkVfZUszOIMd0aegPx5nyF4HXOiiDa-AVjiS2KBnMuhp6pnrECcPDxn_k-gYf-32fjoowpr-6RwLKEqJTLOyMEQQ8Cq-iGFkz2_aBPXH8NGR8jEQzms4kpfAqJNXUr4-PIqk_bkKuUJ6-nHElJrwM2rBWOW7FrBUHjb8pHxR1WLXGw72WiJLbxlS6sbKpeWZ341avacDJ6bNK_8WpQfKBrlA_Ux9L1NYwR54rWJB4iVkl9ga_WxA-ABUzL_nPvlWmdHegF2RyKXlOVNZRCN2nkTPBqDrf3EU6pDQ88L6A"
    let wrongSignature = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6InN5bnRoZXRpYy1rZXkifQ.eyJpc3MiOiJodHRwczovL2lzc3Vlci5leGFtcGxlLnRlc3QiLCJzdWIiOiJzeW50aGV0aWMtc3ViamVjdCIsImF1ZCI6InN5bnRoZXRpYy1jYWxlbmRhciIsIm5vbmNlIjoic3ludGhldGljLW5vbmNlIiwiaWF0IjoxNzAwMDAwMDAwLCJleHAiOjE3MDAwMDEyMDAsImF0X2hhc2giOiJheThmZ3JxM3dZcjQwakloTWkwdEd3In0.DWQY3Dz0JY7oDZxbsdjVfVDUysyJ3d670MLhH_u_Q_eMNIkVfZUszOIMd0aegPx5nyF4HXOiiDa-AVjiS2KBnMuhp6pnrECcPDxn_k-gYf-32fjoowpr-6RwLKEqJTLOyMEQQ8Cq-iGFkz2_aBPXH8NGR8jEQzms4kpfAqJNXUr4-PIqk_bkKuUJ6-nHElJrwM2rBWOW7FrBUHjb8pHxR1WLXGw72WiJLbxlS6sbKpeWZ341avacDJ6bNK_8WpQfKBrlA_Ux9L1NYwR54rWJB4iVkl9ga_WxA-ABUzL_nPvlWmdHegF2RyKXlOVNZRCN2nkTPBqDrf3EU6pDQ88L6A"
    let result = try verifier.read(token, jwks: jwks, accessToken: "synthetic-access-only")
    XCTAssertEqual(result.subject, "synthetic-subject")
    XCTAssertEqual(result.audience, ["synthetic-calendar"])
    XCTAssertEqual(result.algorithm, "RS256")
    XCTAssertThrowsError(try verifier.read(wrongSignature, jwks: jwks, accessToken: "synthetic-access-only"))
    XCTAssertThrowsError(try verifier.read(token, jwks: jwks, accessToken: "different-fictional-access"))
    XCTAssertThrowsError(try verifier.read(token, jwks: Data("{}".utf8), accessToken: "synthetic-access-only"))
    let root = try XCTUnwrap(JSONSerialization.jsonObject(with: jwks) as? [String: Any])
    let keys = try XCTUnwrap(root["keys"] as? [[String: Any]])
    let original = try XCTUnwrap(keys.first)
    let verifyOnly = original.merging(["key_ops": ["verify"]]) { _, new in new }
    let accepted = try JSONSerialization.data(withJSONObject: ["keys": [verifyOnly]])
    XCTAssertNoThrow(try verifier.read(token, jwks: accepted, accessToken: "synthetic-access-only"))
    let variants: [[String: Any]] = [
      ["kid": "not-the-synthetic-key"], ["use": "enc"], ["alg": "none"],
      ["key_ops": ["sign"]], ["key_ops": ["verify", "encrypt"]], ["n": "AA"], ["e": "Aw"],
    ]
    for changes in variants {
      let bad = original.merging(changes) { _, new in new }
      let data = try JSONSerialization.data(withJSONObject: ["keys": [bad]])
      XCTAssertThrowsError(try verifier.read(token, jwks: data, accessToken: "synthetic-access-only"))
    }
    let duplicate = try JSONSerialization.data(withJSONObject: ["keys": [original, original]])
    XCTAssertThrowsError(try verifier.read(token, jwks: duplicate, accessToken: "synthetic-access-only"))
  }
}
#endif
