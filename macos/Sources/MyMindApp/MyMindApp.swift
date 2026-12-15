import SwiftUI

@main
struct MyMindApp: App {
    @StateObject private var appState = AppState()

    var body: some Scene {
        MenuBarExtra("myMind", systemImage: "quote.opening") {
            Text("myMind")
                .padding()
                .environmentObject(appState)
        }
        .menuBarExtraStyle(.window)
    }
}
