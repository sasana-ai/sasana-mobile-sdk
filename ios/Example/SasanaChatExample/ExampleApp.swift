import SasanaChat
import SwiftUI

/// Example host app. Points at production (studio.sasana.ai) by default.
///
/// Set your agent with scheme environment variables (Edit Scheme → Run → Environment Variables):
/// - `SASANA_AGENT_ID`: your agent id, from Studio → My AI Agent
/// - `SASANA_STUDIO_URL`: a custom Studio origin, e.g. `http://localhost:8787` for `fixtures/server.py`
enum ExampleConfig {
    static let agentId = ProcessInfo.processInfo.environment["SASANA_AGENT_ID"] ?? "YOUR_AGENT_ID"

    static var environment: SasanaEnvironment {
        if let raw = ProcessInfo.processInfo.environment["SASANA_STUDIO_URL"], let url = URL(string: raw) {
            return .custom(url)
        }
        return .production
    }
}

@main
struct ExampleApp: App {
    init() {
        Sasana.configure(agentId: ExampleConfig.agentId, environment: ExampleConfig.environment)
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

struct ContentView: View {
    @State private var unread = 0
    @State private var log: [String] = []
    @State private var subscriptions: [SasanaSubscription] = []

    var body: some View {
        NavigationView {
            List {
                Section("Chat") {
                    Button("Open chat") { Sasana.present() }
                    HStack {
                        Text("Unread")
                        Spacer()
                        Text("\(unread)").monospacedDigit()
                    }
                }
                Section("Locale") {
                    Button("English") { Sasana.setLocale("en") }
                    Button("Bahasa Indonesia") { Sasana.setLocale("id") }
                    Button("Device language") { Sasana.setLocale(nil) }
                }
                Section("Account") {
                    Button("Log out (reset)", role: .destructive) { Sasana.reset() }
                }
                Section("Events") {
                    ForEach(Array(log.enumerated().reversed()), id: \.offset) { _, line in
                        Text(line).font(.footnote.monospaced())
                    }
                }
            }
            .navigationTitle("Sasana SDK example")
            .overlay(alignment: .bottomTrailing) {
                SasanaLauncherButton().padding(24)
            }
        }
        .navigationViewStyle(.stack)
        .onAppear {
            guard subscriptions.isEmpty else { return }
            subscriptions = [
                Sasana.onUnreadCountChange { unread = $0 },
                Sasana.onEvent { log.append(String(describing: $0)) },
            ]
        }
    }
}
