#if os(iOS)
import AuthenticationServices
import CryptoKit
import Foundation
import Security

/// Later owner-reviewed activation must explicitly provide a verified registration and active window.
/// On iOS <17.4 or without the explicit owner-approved build registration this returns nil.
@MainActor enum CalendarIdentityActivation {
  static func make(registration: IdentityRegistration?, anchor: ASPresentationAnchor) -> CalendarIdentity? {
    if #available(iOS 17.4, *), let registration {
      return CalendarIdentity(registration: registration, browser: AppleCalendarIdentityBrowser(anchor: anchor),
        transport: DirectTLSCalendarIdentityTransport(registration), store: CalendarIdentityKeychain(),
        claimsReader: AppleRS256ClaimsReader(), proof: AppleCalendarIdentityProof.make)
    }
    return nil
  }
}

enum AppleCalendarIdentityProof {
  static func make() throws -> IdentityProof {
    let state = try random()
    let nonce = try random()
    let verifier = try random()
    let challenge = base64URL(Data(SHA256.hash(data: Data(verifier.utf8))))
    return IdentityProof(state: state, nonce: nonce, verifier: verifier, challenge: challenge)
  }
  private static func random() throws -> String {
    var bytes = [UInt8](repeating: 0, count: 32)
    let status = bytes.withUnsafeMutableBytes { buffer in
      SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
    }
    guard status == errSecSuccess else { throw IdentityError.unavailable }
    return base64URL(Data(bytes))
  }
  private static func base64URL(_ bytes: Data) -> String {
    bytes.base64EncodedString().replacingOccurrences(of: "=", with: "")
      .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
  }
}

@available(iOS 17.4, *)
@MainActor final class AppleCalendarIdentityBrowser: NSObject, CalendarIdentityBrowser, ASWebAuthenticationPresentationContextProviding {
  private let anchor: ASPresentationAnchor
  private var session: ASWebAuthenticationSession?
  private var completion: CheckedContinuation<URL, Error>?
  private var activeAttempt: UUID?

  init(anchor: ASPresentationAnchor) { self.anchor = anchor }
  func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor { anchor }

  func open(_ url: URL, expecting callback: URL) async throws -> URL {
    guard completion == nil, let host = callback.host, !Task.isCancelled else { throw IdentityError.busy }
    let attempt = UUID()
    return try await withTaskCancellationHandler(operation: {
      try await withCheckedThrowingContinuation { pending in
        if Task.isCancelled { pending.resume(throwing: IdentityError.browserCancelled); return }
        completion = pending
        activeAttempt = attempt
        let outgoing = ASWebAuthenticationSession(url: url, callback: .https(host: host, path: callback.path)) { [weak self] received, _ in
          Task { @MainActor in
            if let received { self?.finish(.success(received), attempt: attempt) }
            else { self?.finish(.failure(IdentityError.browserCancelled), attempt: attempt) }
          }
        }
        outgoing.presentationContextProvider = self
        // Login and explicit provider logout must use the same system browser session.
        outgoing.prefersEphemeralWebBrowserSession = false
        session = outgoing
        if !outgoing.start() { finish(.failure(IdentityError.unavailable), attempt: attempt) }
      }
    }, onCancel: { [weak self] in
      Task { @MainActor in
        guard let self, self.activeAttempt == attempt else { return }
        self.session?.cancel()
        self.finish(.failure(IdentityError.browserCancelled), attempt: attempt)
      }
    })
  }

  private func finish(_ result: Result<URL, Error>, attempt: UUID) {
    guard activeAttempt == attempt, let pending = completion else { return }
    activeAttempt = nil
    completion = nil
    session = nil
    pending.resume(with: result)
  }
}

private final class NoIdentityRedirects: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
  func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                  newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
    completionHandler(nil)
  }
}

@MainActor final class DirectTLSCalendarIdentityTransport: CalendarIdentityTransport {
  private let registration: IdentityRegistration
  private let session: URLSession
  init(_ registration: IdentityRegistration) {
    self.registration = registration
    let configuration = URLSessionConfiguration.ephemeral
    configuration.httpShouldSetCookies = false
    configuration.httpCookieStorage = nil
    configuration.urlCache = nil
    configuration.urlCredentialStorage = nil
    configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
    configuration.timeoutIntervalForRequest = 15
    configuration.timeoutIntervalForResource = 20
    session = URLSession(configuration: configuration, delegate: NoIdentityRedirects(), delegateQueue: nil)
  }

  func get(_ url: URL) async throws -> Data {
    try await send(url, fields: nil, expectsJSON: true)
  }

  func post(_ url: URL, fields: [String: String], expectsJSON: Bool) async throws -> Data {
    try await send(url, fields: fields, expectsJSON: expectsJSON)
  }

  private func send(_ url: URL, fields: [String: String]?, expectsJSON: Bool) async throws -> Data {
    guard registration.trusted(url), !Task.isCancelled else { throw IdentityError.configuration }
    var request = URLRequest(url: url)
    request.setValue("application/json", forHTTPHeaderField: "Accept")
    if let fields {
      request.httpMethod = "POST"
      request.httpBody = Data(CalendarIdentity.form(fields).utf8)
      request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
    }
    // Default TLS/system trust only. Redirects are denied by the delegate.
    let (bytes, response) = try await session.bytes(for: request)
    guard let http = response as? HTTPURLResponse, http.url == url, http.statusCode == 200,
          !expectsJSON || http.mimeType?.lowercased() == "application/json",
          http.expectedContentLength <= 65_536 else { throw IdentityError.response }
    var data = Data()
    for try await byte in bytes {
      guard data.count < 65_536 else { throw IdentityError.response }
      data.append(byte)
    }
    return data
  }
}

@MainActor final class CalendarIdentityKeychain: CalendarIdentityStore {
  private let key: [String: Any] = [
    kSecClass as String: kSecClassGenericPassword,
    kSecAttrService as String: "com.grapsee.calendar.identity",
    kSecAttrAccount as String: "native-identity",
    kSecAttrSynchronizable as String: false,
  ]

  func read() throws -> RevocableCalendarIdentity? {
    var lookup = key
    lookup[kSecReturnData as String] = true
    lookup[kSecMatchLimit as String] = kSecMatchLimitOne
    var result: CFTypeRef?
    let status = SecItemCopyMatching(lookup as CFDictionary, &result)
    if status == errSecItemNotFound { return nil }
    guard status == errSecSuccess, let data = result as? Data, data.count <= 65_536,
          let record = try? JSONDecoder().decode(RevocableCalendarIdentity.self, from: data)
    else { throw IdentityError.storage }
    return record
  }

  func write(_ item: RevocableCalendarIdentity) throws {
    let data = try JSONEncoder().encode(item)
    guard data.count <= 65_536 else { throw IdentityError.storage }
    let changes: [String: Any] = [kSecValueData as String: data,
                                 kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
    let update = SecItemUpdate(key as CFDictionary, changes as CFDictionary)
    if update == errSecSuccess { return }
    guard update == errSecItemNotFound else { throw IdentityError.storage }
    let insert = key.merging(changes) { _, new in new }
    guard SecItemAdd(insert as CFDictionary, nil) == errSecSuccess else { throw IdentityError.storage }
  }

  func clear() throws {
    let status = SecItemDelete(key as CFDictionary)
    guard status == errSecSuccess || status == errSecItemNotFound else { throw IdentityError.storage }
  }
}

#endif

#if canImport(Security) && canImport(CryptoKit)
import Foundation
import Security
import CryptoKit

/// Security.framework verifies the exact RS256 JWS. Issuer JWKS is supplied by the
/// pinned clock-independent discovery route; no token-supplied URL/key is accepted.
struct AppleRS256ClaimsReader: CalendarIDTokenClaimsReader {
  func read(_ token: String, jwks: Data, accessToken: String) throws -> IdentityClaims {
    guard token.utf8.count <= 32768, !accessToken.isEmpty, accessToken.utf8.count <= 8192,
          !jwks.isEmpty, jwks.count <= 65536 else { throw IdentityError.claims }
    let segments = token.split(separator: ".", omittingEmptySubsequences: false).map(String.init)
    guard segments.count == 3,
          let headerBytes = Self.base64URL(segments[0], limit: 4096),
          let signature = Self.base64URL(segments[2], limit: 512),
          let header = try? JSONSerialization.jsonObject(with: headerBytes) as? [String: Any],
          header["alg"] as? String == "RS256", let kid = header["kid"] as? String, Self.validKid(kid),
          header["typ"] == nil || header["typ"] as? String == "JWT",
          ["jku", "jwk", "x5u", "x5c", "x5t", "x5t#S256", "crit", "b64"].allSatisfy({ header[$0] == nil }),
          let root = try? JSONSerialization.jsonObject(with: jwks) as? [String: Any],
          let keys = root["keys"] as? [[String: Any]], !keys.isEmpty, keys.count <= 32
    else { throw IdentityError.claims }
    // Count every declared kid before checking attributes; duplicate key IDs fail closed.
    let matches = keys.filter { $0["kid"] as? String == kid }
    guard matches.count == 1, let selected = matches.first,
          selected["kty"] as? String == "RSA", selected["alg"] as? String == "RS256",
          selected["use"] as? String == "sig",
          selected["key_ops"] == nil || selected["key_ops"] as? [String] == ["verify"],
          ["d", "p", "q", "dp", "dq", "qi", "oth", "jku", "x5u", "x5c"].allSatisfy({ selected[$0] == nil }),
          let modulusText = selected["n"] as? String, let exponentText = selected["e"] as? String,
          let modulus = Self.base64URL(modulusText, limit: 512), let exponent = Self.base64URL(exponentText, limit: 4),
          [256, 384, 512].contains(modulus.count), let first = modulus.first, first & 0x80 != 0,
          let last = modulus.last, last & 1 == 1,
          exponent == Data([1, 0, 1]), signature.count == modulus.count
    else { throw IdentityError.claims }

    // Standard PKCS#1 RSAPublicKey ::= SEQUENCE { modulus INTEGER, publicExponent INTEGER }.
    // DER just imports JWK integers; cryptographic verification is entirely Security.framework.
    let publicDER = Self.der(0x30, Self.derInteger(modulus) + Self.derInteger(exponent))
    let attributes: [String: Any] = [
      kSecAttrKeyType as String: kSecAttrKeyTypeRSA,
      kSecAttrKeyClass as String: kSecAttrKeyClassPublic,
      kSecAttrKeySizeInBits as String: modulus.count * 8,
    ]
    let algorithm = SecKeyAlgorithm.rsaSignatureMessagePKCS1v15SHA256
    let message = Data((segments[0] + "." + segments[1]).utf8)
    guard let key = SecKeyCreateWithData(publicDER as CFData, attributes as CFDictionary, nil),
          SecKeyGetBlockSize(key) == modulus.count,
          SecKeyIsAlgorithmSupported(key, .verify, algorithm),
          SecKeyVerifySignature(key, algorithm, message as CFData, signature as CFData, nil),
          let payload = Self.base64URL(segments[1], limit: 24576),
          let claims = try? JSONDecoder().decode(VerifiedPayload.self, from: payload)
    else { throw IdentityError.claims }

    // Provider emits a signed at_hash with every issued access token; bind the exact token.
    let expectedHash = Data(SHA256.hash(data: Data(accessToken.utf8)).prefix(16))
    guard let atHash = Self.base64URL(claims.at_hash, limit: 16), atHash == expectedHash,
          claims.iat.isFinite, claims.exp.isFinite
    else { throw IdentityError.claims }
    return IdentityClaims(issuer: claims.iss, subject: claims.sub, audience: claims.aud.values,
      authorizedParty: claims.azp, nonce: claims.nonce, issued: Date(timeIntervalSince1970: claims.iat),
      expires: Date(timeIntervalSince1970: claims.exp), algorithm: "RS256")
  }

  private struct VerifiedPayload: Decodable {
    let iss: String
    let sub: String
    let aud: Audience
    let azp: String?
    let nonce: String?
    let iat: Double
    let exp: Double
    let at_hash: String
  }

  private struct Audience: Decodable {
    let values: [String]
    init(from decoder: Decoder) throws {
      let container = try decoder.singleValueContainer()
      if let single = try? container.decode(String.self) { values = [single] }
      else { values = try container.decode([String].self) }
    }
  }

  private static func validKid(_ kid: String) -> Bool {
    !kid.isEmpty && kid.utf8.count <= 128 && kid.utf8.allSatisfy { (33...126).contains($0) }
  }
  private static func base64URL(_ text: String, limit: Int) -> Data? {
    guard !text.isEmpty, text.utf8.count <= (limit * 4 + 2) / 3,
          text.utf8.allSatisfy({ (65...90).contains($0) || (97...122).contains($0) ||
                               (48...57).contains($0) || $0 == 45 || $0 == 95 }),
          text.count % 4 != 1 else { return nil }
    let aligned = text.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
      + String(repeating: "=", count: (4 - text.count % 4) % 4)
    guard let bytes = Data(base64Encoded: aligned), !bytes.isEmpty, bytes.count <= limit,
          bytes.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "") == text
    else { return nil }
    return bytes
  }

  private static func derInteger(_ bytes: Data) -> Data {
    // JWK n/e are unsigned; DER INTEGER is signed.
    let positive = bytes.first.map { $0 & 0x80 != 0 } == true ? Data([0]) + bytes : bytes
    return der(0x02, positive)
  }
  private static func der(_ tag: UInt8, _ body: Data) -> Data {
    let length = body.count
    let lengthBytes: [UInt8]
    if length < 128 { lengthBytes = [UInt8(length)] }
    else if length <= 255 { lengthBytes = [0x81, UInt8(length)] }
    else { lengthBytes = [0x82, UInt8(length >> 8), UInt8(length & 0xff)] }
    return Data([tag] + lengthBytes) + body
  }
}
#endif
