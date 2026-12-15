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
        ),
        .executable(
            name: "MyMindApp",
            targets: ["MyMindApp"]
        )
    ],
    targets: [
        .target(
            name: "MyMindCore",
            resources: [
                .process("Resources")
            ]
        ),
        .executableTarget(
            name: "MyMindApp",
            dependencies: ["MyMindCore"]
        ),
        .testTarget(
            name: "MyMindCoreTests",
            dependencies: ["MyMindCore"]
        )
    ]
)
