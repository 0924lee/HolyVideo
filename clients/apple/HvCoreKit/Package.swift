// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "HvCoreKit",
    platforms: [
        .iOS(.v16),
        .macOS(.v13)
    ],
    products: [
        .library(name: "HvCoreKit", targets: ["HvCoreKit"])
    ],
    targets: [
        .target(
            name: "CHvCore",
            path: "Sources/CHvCore",
            sources: ["shim.c"],
            publicHeadersPath: "include"
        ),
        .target(
            name: "HvCoreKit",
            dependencies: ["CHvCore"],
            path: "Sources/HvCoreKit",
            linkerSettings: [
                .linkedLibrary("hv_core"),
                .linkedLibrary("resolv"),
                .linkedLibrary("iconv"),
                .linkedFramework("Security"),
                .linkedFramework("CoreFoundation"),
                .linkedFramework("CryptoKit")
            ]
        ),
        .testTarget(
            name: "HvCoreKitTests",
            dependencies: ["HvCoreKit"],
            path: "Tests/HvCoreKitTests",
            resources: [
                .copy("Fixtures")
            ]
        )
    ]
)
