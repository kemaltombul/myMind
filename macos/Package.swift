// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "myMind",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(
            name: "MyMindCore",
            targets: ["MyMindCore"]
        )
    ],
    targets: [
        .target(
            name: "MyMindCore"
        ),
        .testTarget(
            name: "MyMindCoreTests",
            dependencies: ["MyMindCore"]
        )
    ]
)
