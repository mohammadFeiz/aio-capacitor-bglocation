// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "AioBglocation",
    platforms: [.iOS(.v15)],
    products: [
        .library(
            name: "AioBglocation",
            targets: ["BGLocationPlugin"])
    ],
    dependencies: [
        .package(url: "https://github.com/ionic-team/capacitor-swift-pm.git", from: "8.0.0")
    ],
    targets: [
        .target(
            name: "BGLocationPlugin",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor-swift-pm"),
                .product(name: "Cordova", package: "capacitor-swift-pm")
            ],
            path: "ios/Sources/BGLocationPlugin"),
        .testTarget(
            name: "BGLocationPluginTests",
            dependencies: ["BGLocationPlugin"],
            path: "ios/Tests/BGLocationPluginTests")
    ]
)
