import AuthenticationServices
import SwiftUI
import UIKit

@MainActor
final class CalendarAccountController: ObservableObject {
  enum Status: Equatable {
    case unavailable, guest, linked, expired, unlinkPending, storageUnavailable
  }

  @Published private(set) var status: Status = .unavailable
  @Published private(set) var busy = false
  @Published var notice: String?
  private var client: CalendarIdentity?
  private var task: Task<Void, Never>?

  var canLink: Bool { status == .guest && !busy }
  var canUnlink: Bool { (status == .linked || status == .expired || status == .unlinkPending) && !busy }

  /// Called by the active scene's actual presentation anchor. Merely showing the profile
  /// does not perform discovery or contact the issuer.
  func attach(window: UIWindow) {
    if client != nil { refresh(); return }
    #if DEBUG && targetEnvironment(simulator)
    if Self.isMockFixture {
      client = try? CalendarAccountFixture.make()
      refresh()
      return
    }
    #endif
    let registration = CalendarNativeBuildRegistration.read(Bundle.main.infoDictionary ?? [:],
                                                             bundleID: Bundle.main.bundleIdentifier)
    guard let registration else { return }
    client = CalendarIdentityActivation.make(registration: registration, anchor: window)
    refresh()
  }

  func refresh() {
    guard !busy, let client else { return }
    do {
      switch try client.state() {
      case .guest: status = .guest
      case .connected: status = .linked
      case .expired: status = .expired
      case .unlinkPending: status = .unlinkPending
      }
    } catch { status = .storageUnavailable }
  }

  /// User action only. No calendar or mailbox data is passed to the adapter.
  func link() {
    guard canLink, let client else { return }
    busy = true; notice = nil
    task = Task { [weak self] in
      defer { self?.endOperation() }
      do { _ = try await client.signIn() }
      catch {
        self?.notice = error is CancellationError || (error as? IdentityError) == .browserCancelled
          ? "Sign-in was cancelled. No linked account was confirmed."
          : "Calendar could not confirm account linking. No calendar data was sent."
      }
    }
  }

  /// Caller first shows a confirmation explaining local disconnect and attempted remote revocation.
  func unlink() {
    guard canUnlink, let client else { return }
    busy = true; notice = nil
    task = Task { [weak self] in
      defer { self?.endOperation() }
      do { try await client.unlink() }
      catch { self?.notice = "Remote revocation or local secure storage could not be confirmed. Retry disconnect when connected; your events were not changed." }
    }
  }

  func cancel() { task?.cancel() }

  private func endOperation() {
    busy = false; task = nil; refresh()
  }

  #if DEBUG && targetEnvironment(simulator)
  private static var isMockFixture: Bool {
    let values = ProcessInfo.processInfo.environment
    return values["GRAPSEE_CALENDAR_UI_FIXTURE"].flatMap(UUID.init(uuidString:)) != nil
      && values["GRAPSEE_CALENDAR_TEST_NATIVE_IDENTITY"] == "1"
  }
  #endif
}

/// Obtains the actual presenting UIWindow without selecting another scene,
/// synthesizing a window, inspecting unrelated UI or invoking authentication.
struct CalendarAccountWindowReader: UIViewRepresentable {
  var found: (UIWindow) -> Void
  func makeUIView(context: Context) -> AnchorView {
    let view = AnchorView()
    view.found = found
    return view
  }
  func updateUIView(_ uiView: AnchorView, context: Context) { uiView.found = found }
  final class AnchorView: UIView {
    var found: ((UIWindow) -> Void)?
    override func didMoveToWindow() {
      super.didMoveToWindow()
      guard let window else { return }
      DispatchQueue.main.async { [weak self, weak window] in
        if let window, self?.window === window { self?.found?(window) }
      }
    }
  }
}

#if DEBUG && targetEnvironment(simulator)
// Test-only in-memory adapters. The reserved .test URLs are never resolved,
// no system browser is opened and no Keychain is read or written.
@MainActor private enum CalendarAccountFixture {
  static func make() throws -> CalendarIdentity {
    let config = try IdentityRegistration(issuer: URL(string: "https://id.example.test")!, clientID: "fixture-calendar",
      callback: URL(string: "https://app.example.test/login")!, signOutCallback: URL(string: "https://app.example.test/logout")!)
    return CalendarIdentity(registration: config, browser: Browser(), transport: Transport(), store: Store(),
                            claimsReader: Claims(), proof: {
      IdentityProof(state: "fixture-state", nonce: "fixture-nonce", verifier: "fixture-verifier", challenge: "fixture-challenge")
    }, now: { Date(timeIntervalSince1970: 1_700_000_000) })
  }

  @MainActor private final class Browser: CalendarIdentityBrowser {
    func open(_ url: URL, expecting callback: URL) async throws -> URL {
      guard var parts = URLComponents(url: callback, resolvingAgainstBaseURL: false) else { throw IdentityError.callback }
      parts.queryItems = [URLQueryItem(name: "code", value: "fixture-code"), URLQueryItem(name: "state", value: "fixture-state"), URLQueryItem(name: "iss", value: "https://id.example.test")]
      guard let result = parts.url else { throw IdentityError.callback }
      return result
    }
  }

  @MainActor private final class Transport: CalendarIdentityTransport {
    func get(_ url: URL) async throws -> Data {
      if url.path == "/.well-known/jwks.json" { return Data("fixture-jwks".utf8) }
      return Data("""
      {"issuer":"https://id.example.test","authorization_endpoint":"https://id.example.test/api/auth/oauth/authorize",
       "token_endpoint":"https://id.example.test/api/auth/oauth/token","jwks_uri":"https://id.example.test/.well-known/jwks.json","revocation_endpoint":"https://id.example.test/api/auth/oauth/revoke",
       "end_session_endpoint":"https://id.example.test/api/auth/oauth/logout","authorization_response_iss_parameter_supported":true,"grant_types_supported":["authorization_code"],"response_types_supported":["code"],
       "code_challenge_methods_supported":["S256"],"token_endpoint_auth_methods_supported":["none"],
       "revocation_endpoint_auth_methods_supported":["none"],"id_token_signing_alg_values_supported":["RS256"],
       "scopes_supported":["openid"]}
      """.utf8)
    }
    func post(_ url: URL, fields: [String: String], expectsJSON: Bool) async throws -> Data {
      guard url.host == "id.example.test" else { throw IdentityError.configuration }
      if url.path == "/api/auth/oauth/token" {
        guard fields["client_id"] == "fixture-calendar", fields["code_verifier"] == "fixture-verifier" else { throw IdentityError.response }
        return Data(#"{"access_token":"fictional-access","id_token":"fictional-id","token_type":"Bearer","expires_in":1200,"scope":"openid"}"#.utf8)
      }
      guard url.path == "/api/auth/oauth/revoke", fields["token"] == "fictional-access" else { throw IdentityError.revocation }
      return Data()
    }
  }

  @MainActor private final class Store: CalendarIdentityStore {
    var value: RevocableCalendarIdentity?
    func read() throws -> RevocableCalendarIdentity? { value }
    func write(_ item: RevocableCalendarIdentity) throws { value = item }
    func clear() throws { value = nil }
  }
  private struct Claims: CalendarIDTokenClaimsReader {
    func read(_ token: String, jwks: Data, accessToken: String) throws -> IdentityClaims {
      guard token == "fictional-id", jwks == Data("fixture-jwks".utf8),
            accessToken == "fictional-access" else { throw IdentityError.claims }
      let now = Date(timeIntervalSince1970: 1_700_000_000)
      return IdentityClaims(issuer: "https://id.example.test", subject: "fictional-subject", audience: ["fixture-calendar"],
        authorizedParty: nil, nonce: "fixture-nonce", issued: now, expires: now.addingTimeInterval(1200), algorithm: "RS256")
    }
  }
}
#endif
