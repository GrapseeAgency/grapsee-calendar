import Foundation

enum IdentityError: Error, Equatable {
  case unavailable, busy, configuration, response, browserCancelled, callback, claims, storage, revocation
}

struct IdentityRegistration {
  let issuer: URL
  let clientID: String
  let callback: URL
  let signOutCallback: URL
  let signingAlgorithm: String

  init(issuer: URL, clientID: String, callback: URL, signOutCallback: URL, signingAlgorithm: String = "RS256") throws {
    let safeClient = clientID.utf8.allSatisfy { (33...126).contains($0) && $0 != 58 }
    guard Self.secure(issuer), Self.secure(callback), Self.secure(signOutCallback),
          callback.host == signOutCallback.host, callback.path != signOutCallback.path,
          !callback.path.isEmpty, !signOutCallback.path.isEmpty,
          !clientID.isEmpty, clientID.utf8.count <= 192, safeClient,
          issuer.path.isEmpty, issuer.port == nil, !issuer.absoluteString.hasSuffix("/"), signingAlgorithm == "RS256"
    else { throw IdentityError.configuration }
    self.issuer = issuer
    self.clientID = clientID
    self.callback = callback
    self.signOutCallback = signOutCallback
    self.signingAlgorithm = signingAlgorithm
  }

  static func secure(_ url: URL) -> Bool {
    guard let c = URLComponents(url: url, resolvingAgainstBaseURL: false),
          c.scheme == "https", c.user == nil, c.password == nil, c.query == nil, c.fragment == nil,
          c.port == nil || c.port == 443, let host = c.host, host == host.lowercased()
    else { return false }
    let labels = host.split(separator: ".", omittingEmptySubsequences: false)
    guard labels.count >= 2, let tld = labels.last, tld.utf8.contains(where: { (97...122).contains($0) }),
          !["local", "localhost", "internal", "lan"].contains(String(tld)),
          labels.allSatisfy({ label in
            !label.isEmpty && !label.hasPrefix("-") && !label.hasSuffix("-")
              && label.utf8.count <= 63
              && label.utf8.allSatisfy({ (97...122).contains($0) || (48...57).contains($0) || $0 == 45 })
          })
    else { return false }
    return !c.percentEncodedPath.lowercased().contains("%2f") && !c.path.split(separator: "/").contains("..")
  }

  func trusted(_ endpoint: URL) -> Bool {
    Self.secure(endpoint) && endpoint.host == issuer.host && (endpoint.port ?? 443) == (issuer.port ?? 443)
  }

  var discovery: URL { issuer.appendingPathComponent(".well-known").appendingPathComponent("openid-configuration") }
  var jwks: URL { issuer.appendingPathComponent(".well-known").appendingPathComponent("jwks.json") }
  func oauthEndpoint(_ route: String) -> URL {
    issuer.appendingPathComponent("api").appendingPathComponent("auth").appendingPathComponent("oauth").appendingPathComponent(route)
  }
}

struct IdentityMetadata: Decodable {
  let issuer: String
  let authorization_endpoint: URL
  let token_endpoint: URL
  let jwks_uri: URL
  let revocation_endpoint: URL
  let end_session_endpoint: URL
  let authorization_response_iss_parameter_supported: Bool
  let grant_types_supported: [String]
  let response_types_supported: [String]
  let code_challenge_methods_supported: [String]
  let token_endpoint_auth_methods_supported: [String]
  let revocation_endpoint_auth_methods_supported: [String]
  let id_token_signing_alg_values_supported: [String]
  let scopes_supported: [String]

  func checked(for config: IdentityRegistration) throws -> Self {
    guard issuer == config.issuer.absoluteString,
          [authorization_endpoint, token_endpoint, revocation_endpoint, end_session_endpoint, jwks_uri].allSatisfy(config.trusted),
          jwks_uri.absoluteString == config.jwks.absoluteString,
          authorization_endpoint.absoluteString == config.oauthEndpoint("authorize").absoluteString,
          token_endpoint.absoluteString == config.oauthEndpoint("token").absoluteString,
          revocation_endpoint.absoluteString == config.oauthEndpoint("revoke").absoluteString,
          end_session_endpoint.absoluteString == config.oauthEndpoint("logout").absoluteString,
          authorization_response_iss_parameter_supported, grant_types_supported.contains("authorization_code"),
          response_types_supported.contains("code"), code_challenge_methods_supported.contains("S256"),
          token_endpoint_auth_methods_supported.contains("none"),
          revocation_endpoint_auth_methods_supported.contains("none"), scopes_supported.contains("openid"),
          asymmetricSigning.contains(config.signingAlgorithm)
    else { throw IdentityError.configuration }
    return self
  }

  var asymmetricSigning: Set<String> {
    Set(id_token_signing_alg_values_supported).intersection(["RS256"])
  }
}

struct IdentityProof {
  let state: String
  let nonce: String
  let verifier: String
  let challenge: String
}

struct IdentityClaims {
  let issuer: String
  let subject: String
  let audience: [String]
  let authorizedParty: String?
  let nonce: String?
  let issued: Date
  let expires: Date
  let algorithm: String
}

struct CalendarIdentityLabel: Codable, Equatable {
  let issuer: String
  let clientID: String
  let subject: String
  let validUntil: Date
}

struct TokenResponse: Decodable {
  let access_token: String
  let token_type: String
  let id_token: String
  let scope: String?
  let expires_in: Int
  let refresh_token: String?
}

struct RevocableCalendarIdentity: Codable {
  let label: CalendarIdentityLabel
  let accessToken: String
  let idTokenHint: String
  let refreshToken: String?
  var pendingUnlink: Bool
}

enum CalendarIdentityState: Equatable {
  case guest
  case connected(CalendarIdentityLabel)
  case expired
  case unlinkPending
}

@MainActor protocol CalendarIdentityStore {
  func read() throws -> RevocableCalendarIdentity?
  func write(_ item: RevocableCalendarIdentity) throws
  func clear() throws
}

@MainActor protocol CalendarIdentityBrowser {
  func open(_ url: URL, expecting callback: URL) async throws -> URL
}

@MainActor protocol CalendarIdentityTransport {
  func get(_ url: URL) async throws -> Data
  func post(_ url: URL, fields: [String: String], expectsJSON: Bool) async throws -> Data
}

/// Authenticator must verify RS256 with issuer-provided key material before interpreting claims.
/// The transport supplies JWKS from the pinned, checked authority endpoint, never from token headers.
protocol CalendarIDTokenClaimsReader {
  func read(_ token: String, jwks: Data, accessToken: String) throws -> IdentityClaims
}

@MainActor final class CalendarIdentity {
  private let registration: IdentityRegistration
  private let browser: CalendarIdentityBrowser
  private let transport: CalendarIdentityTransport
  private let store: CalendarIdentityStore
  private let claimsReader: CalendarIDTokenClaimsReader
  private let proof: () throws -> IdentityProof
  private let now: () -> Date
  private var busy = false

  init(registration: IdentityRegistration, browser: CalendarIdentityBrowser, transport: CalendarIdentityTransport,
       store: CalendarIdentityStore, claimsReader: CalendarIDTokenClaimsReader,
       proof: @escaping () throws -> IdentityProof, now: @escaping () -> Date = Date.init) {
    self.registration = registration; self.browser = browser; self.transport = transport
    self.store = store; self.claimsReader = claimsReader; self.proof = proof; self.now = now
  }

  func state() throws -> CalendarIdentityState {
    guard let record = try record() else { return .guest }
    if record.pendingUnlink { return .unlinkPending }
    return record.label.validUntil <= now() ? .expired : .connected(record.label)
  }

  func signIn() async throws -> CalendarIdentityLabel {
    try begin()
    defer { busy = false }
    guard try record() == nil else { throw IdentityError.busy }
    let provider = try await metadata()
    let proof = try proof()
    let began = now()
    let url = try Self.query(provider.authorization_endpoint, [
      "client_id": registration.clientID, "redirect_uri": registration.callback.absoluteString,
      "response_type": "code", "scope": "openid", "state": proof.state, "nonce": proof.nonce,
      "code_challenge": proof.challenge, "code_challenge_method": "S256",
    ])
    let callback = try await browser.open(url, expecting: registration.callback)
    let parameters = try Self.callback(callback, expected: registration.callback, state: proof.state)
    guard let code = parameters["code"], (8...1024).contains(code.utf8.count),
          code.utf8.allSatisfy({ (65...90).contains($0) || (97...122).contains($0) || (48...57).contains($0) || [45, 46, 95, 126].contains($0) }),
          Set(parameters.keys) == ["code", "state", "iss"],
          parameters["iss"] == registration.issuer.absoluteString,
          now().timeIntervalSince(began) >= 0, now().timeIntervalSince(began) < 600
    else { throw IdentityError.callback }

    try Task.checkCancellation()
    let exchangeStarted = now()
    let data = try await transport.post(provider.token_endpoint, fields: [
      "grant_type": "authorization_code", "client_id": registration.clientID,
      "redirect_uri": registration.callback.absoluteString, "code": code, "code_verifier": proof.verifier,
    ], expectsJSON: true)
    let response = try Self.decode(TokenResponse.self, from: data)
    // The approved identity-only code flow must never retain a refresh token.
    // Reject malformed/over-scoped/unverified responses without sending or persisting their tokens.
    guard response.refresh_token == nil else { throw IdentityError.response }
    let jwks = try await transport.get(provider.jwks_uri)
    let label = try validate(response, provider: provider, nonce: proof.nonce, jwks: jwks, began: began, exchangeStarted: exchangeStarted)
    do {
      try Task.checkCancellation()
      let fresh = RevocableCalendarIdentity(label: label, accessToken: response.access_token,
        idTokenHint: response.id_token, refreshToken: nil, pendingUnlink: false)
      do { try store.write(fresh) } catch { throw IdentityError.storage }
      return label
    } catch {
      // Only an authenticated, transaction-bound identity grant may be explicitly revoked
      // on cancellation or secure-storage failure. The endpoint was checked in discovery.
      let cleanup = Task { @MainActor in
        try? await self.revoke(access: response.access_token, refresh: nil, at: provider.revocation_endpoint)
      }
      await cleanup.value
      throw error
    }
  }

  /// Disconnect Calendar locally immediately; confirm remote revocation before deleting pending credentials.
  /// An offline failure remains pending and can be retried. No application calendar data is touched.
  func unlink() async throws {
    try begin()
    defer { busy = false }
    guard var existing = try record() else { return }
    if !existing.pendingUnlink {
      existing.pendingUnlink = true
      try store.write(existing)
    }
    do {
      let provider = try await metadata()
      try await revoke(existing, at: provider.revocation_endpoint)
      try store.clear()
    } catch { throw IdentityError.revocation }
  }

  /// Explicit global provider logout is distinct from unlink. The caller must explain its scope.
  /// The local app still disconnects/revokes if the provider flow fails or is dismissed.
  func signOutOfProviderAndUnlink() async throws {
    try begin()
    defer { busy = false }
    guard var existing = try record() else { return }
    if !existing.pendingUnlink {
      existing.pendingUnlink = true
      try store.write(existing)
    }
    let provider: IdentityMetadata
    do { provider = try await metadata() } catch { throw IdentityError.revocation }
    let state = try proof().state
    var logoutError: Error?
    do {
      let url = try Self.query(provider.end_session_endpoint, [
        "id_token_hint": existing.idTokenHint, "client_id": registration.clientID,
        "post_logout_redirect_uri": registration.signOutCallback.absoluteString, "state": state,
      ])
      let returned = try await browser.open(url, expecting: registration.signOutCallback)
      _ = try Self.callback(returned, expected: registration.signOutCallback, state: state)
    } catch { logoutError = error }
    do {
      try await revoke(existing, at: provider.revocation_endpoint)
      try store.clear()
    } catch { throw IdentityError.revocation }
    if let logoutError { throw logoutError }
  }

  private func validate(_ response: TokenResponse, provider: IdentityMetadata, nonce: String, jwks: Data, began: Date, exchangeStarted: Date) throws -> CalendarIdentityLabel {
    let granted = Set((response.scope ?? "openid").split(separator: " ").map(String.init))
    guard response.token_type.lowercased() == "bearer", !response.access_token.isEmpty,
          response.access_token.utf8.count <= 8192, response.access_token.utf8.allSatisfy({ (33...126).contains($0) }),
          (1...86400).contains(response.expires_in), !response.id_token.isEmpty,
          response.id_token.utf8.count <= 32768, granted == ["openid"]
    else { throw IdentityError.response }
    // TLS alone does not satisfy this app's identity acceptance policy: authenticate the
    // exact compact JWS and access-token binding before validating any identity claims.
    let claims = try claimsReader.read(response.id_token, jwks: jwks, accessToken: response.access_token)
    let current = now()
    let bearerExpiry = exchangeStarted.addingTimeInterval(TimeInterval(response.expires_in))
    guard current >= began, current.timeIntervalSince(began) < 600, bearerExpiry > current,
          claims.issuer == registration.issuer.absoluteString,
          claims.audience == [registration.clientID],
          claims.authorizedParty == nil || claims.authorizedParty == registration.clientID,
          claims.nonce == nonce, !claims.subject.isEmpty, claims.subject.utf8.count <= 255, claims.subject.utf8.allSatisfy({ (33...126).contains($0) }),
          claims.expires > current, claims.issued <= current.addingTimeInterval(60),
          claims.issued >= began.addingTimeInterval(-60), claims.expires > claims.issued,
          claims.algorithm == registration.signingAlgorithm, provider.asymmetricSigning.contains(claims.algorithm)
    else { throw IdentityError.claims }
    return CalendarIdentityLabel(issuer: claims.issuer, clientID: registration.clientID,
                                 subject: claims.subject, validUntil: min(claims.expires, bearerExpiry))
  }

  private func record() throws -> RevocableCalendarIdentity? {
    let item = try store.read()
    if let item, item.label.issuer != registration.issuer.absoluteString || item.label.clientID != registration.clientID {
      throw IdentityError.configuration // never send an old provider's token to a new provider
    }
    return item
  }

  private func begin() throws {
    guard !busy, !Task.isCancelled else { throw IdentityError.busy }
    busy = true
  }

  private func metadata() async throws -> IdentityMetadata {
    let data = try await transport.get(registration.discovery)
    return try Self.decode(IdentityMetadata.self, from: data).checked(for: registration)
  }

  private func revoke(_ item: RevocableCalendarIdentity, at endpoint: URL) async throws {
    try await revoke(access: item.accessToken, refresh: item.refreshToken, at: endpoint)
  }

  private func revoke(access: String, refresh: String?, at endpoint: URL) async throws {
    if let refresh, !refresh.isEmpty {
      _ = try await transport.post(endpoint, fields: [
        "client_id": registration.clientID, "token": refresh, "token_type_hint": "refresh_token",
      ], expectsJSON: false)
    }
    _ = try await transport.post(endpoint, fields: [
      "client_id": registration.clientID, "token": access, "token_type_hint": "access_token",
    ], expectsJSON: false)
  }

  static func query(_ base: URL, _ fields: [String: String]) throws -> URL {
    guard var components = URLComponents(url: base, resolvingAgainstBaseURL: false), components.query == nil
    else { throw IdentityError.configuration }
    components.percentEncodedQuery = form(fields)
    guard let url = components.url else { throw IdentityError.configuration }
    return url
  }

  static func form(_ fields: [String: String]) -> String {
    let unreserved = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~")
    func escape(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: unreserved) ?? "" }
    return fields.keys.sorted().map { escape($0) + "=" + escape(fields[$0] ?? "") }.joined(separator: "&")
  }

  static func callback(_ actual: URL, expected: URL, state: String) throws -> [String: String] {
    guard actual.absoluteString.utf8.count <= 8192,
          var actualParts = URLComponents(url: actual, resolvingAgainstBaseURL: false),
          actualParts.fragment == nil,
          let items = actualParts.queryItems, !items.isEmpty
    else { throw IdentityError.callback }
    actualParts.query = nil
    guard actualParts.url?.absoluteString == expected.absoluteString else { throw IdentityError.callback }
    var values: [String: String] = [:]
    for item in items {
      guard let value = item.value, !item.name.isEmpty, values[item.name] == nil else { throw IdentityError.callback }
      values[item.name] = value
    }
    guard !state.isEmpty, values["state"] == state, values["error"] == nil else { throw IdentityError.callback }
    return values
  }

  private static func decode<T: Decodable>(_ type: T.Type, from bytes: Data) throws -> T {
    guard !bytes.isEmpty, bytes.count <= 65_536, let parsed = try? JSONDecoder().decode(type, from: bytes)
    else { throw IdentityError.response }
    return parsed
  }
}

// Immutable build configuration only. No user-supplied URLs, runtime overrides,
// discovered client ID or placeholder values are accepted by the Calendar app.
enum CalendarNativeBuildRegistration {
  static func read(_ settings: [String: Any], bundleID: String?) -> IdentityRegistration? {
    guard bundleID == "com.grapsee.calendar",
          settings["GrapseeIdentityEnabled"] as? Bool == true,
          settings["GrapseeIdentityAssociationVerified"] as? Bool == true,
          let issuerString = settings["GrapseeIdentityIssuer"] as? String,
          let issuer = URL(string: issuerString), issuer.absoluteString == issuerString,
          let host = issuer.host, host == "grapsee.com" || host.hasSuffix(".grapsee.com"),
          let clientID = settings["GrapseeIdentityClientID"] as? String, !clientID.isEmpty,
          settings["GrapseeIdentityCallback"] as? String == "https://grapsee.com/native/calendar/ios/callback",
          settings["GrapseeIdentityLogoutCallback"] as? String == "https://grapsee.com/native/calendar/ios/logout",
          let callback = URL(string: "https://grapsee.com/native/calendar/ios/callback"),
          let logout = URL(string: "https://grapsee.com/native/calendar/ios/logout"),
          let algorithm = settings["GrapseeIdentitySigningAlgorithm"] as? String, algorithm == "RS256"
    else { return nil }
    return try? IdentityRegistration(issuer: issuer, clientID: clientID, callback: callback,
                                     signOutCallback: logout, signingAlgorithm: algorithm)
  }
}
