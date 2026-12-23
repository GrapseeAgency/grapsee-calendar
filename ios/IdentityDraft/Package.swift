// swift-tools-version: 5.9
import PackageDescription

// Private source proof. No external package is fetched by this manifest.
let package = Package(
  name: "CalendarIdentity",
  platforms: [.iOS(.v16)],
  targets: [
    .target(name: "CalendarIdentity"),
    .testTarget(name: "CalendarIdentityTests", dependencies: ["CalendarIdentity"]),
  ]
)
