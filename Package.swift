// swift-tools-version:5.7
import PackageDescription

let package = Package(
    name: "SasanaChat",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "SasanaChat", targets: ["SasanaChat"]),
    ],
    targets: [
        .target(
            name: "SasanaChat",
            path: "ios/Sources/SasanaChat",
            resources: [.copy("PrivacyInfo.xcprivacy")]
        ),
        .testTarget(
            name: "SasanaChatTests",
            dependencies: ["SasanaChat"],
            path: "ios/Tests/SasanaChatTests"
        ),
    ]
)
