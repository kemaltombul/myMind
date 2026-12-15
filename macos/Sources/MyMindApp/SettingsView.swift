import AppKit
import MyMindCore
import SwiftUI

public struct SettingsView: View {
    private static let githubTokenURL = URL(string: "https://github.com/settings/tokens/new?scopes=gist&description=myMind")!

    @EnvironmentObject private var appState: AppState
    @State private var tokenInput = ""
    @State private var showQRCode = false
    @FocusState private var isTokenFieldFocused: Bool

    private let onClose: () -> Void

    public init(onClose: @escaping () -> Void = {}) {
        self.onClose = onClose
    }

    public var body: some View {
        VStack(spacing: 0) {
            headerBar
                .padding(.horizontal, 14)
                .padding(.top, 12)
                .padding(.bottom, 10)

            Divider()
                .overlay(MyMindTheme.borderSubtle)

            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let errorMessage = appState.lastErrorMessage, !errorMessage.isEmpty {
                        localErrorCard(errorMessage)
                    }

                    githubSyncSection
                    startupSection

                    Text("Wallpapers render automatically in #1E1F22 with Lora and rotate on sleep or lock.")
                        .font(.system(size: 11))
                        .foregroundStyle(MyMindTheme.mutedText)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, 2)
                }
                .padding(14)
            }
        }
        .background(MyMindTheme.popoverBackground)
        .preferredColorScheme(.dark)
        .onDisappear {
            showQRCode = false
            isTokenFieldFocused = false
        }
    }

    private var headerBar: some View {
        HStack(spacing: 8) {
            Button(action: onClose) {
                HStack(spacing: 4) {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 11, weight: .semibold))
                    Text("Back")
                        .font(.system(size: 12, weight: .medium))
                }
                .foregroundStyle(MyMindTheme.primaryText)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
                )
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.cancelAction)

            Text("Settings")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(MyMindTheme.primaryText)

            Spacer(minLength: 8)

            SyncStatusPill(status: appState.syncStatus) {
                if appState.isGitHubConnected, !isSyncing {
                    Task {
                        await appState.syncNow()
                    }
                }
            }
        }
    }

    private func localErrorCard(_ message: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 11))
                .foregroundStyle(MyMindTheme.danger)
                .padding(.top, 2)

            Text(message)
                .font(.system(size: 11.5))
                .foregroundStyle(MyMindTheme.primaryText)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                appState.lastErrorMessage = nil
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(MyMindTheme.secondaryText)
            }
            .buttonStyle(.plain)
            .help("Dismiss error")
        }
        .padding(10)
        .background(MyMindTheme.danger.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(MyMindTheme.danger.opacity(0.32), lineWidth: 1)
        )
    }

    private var githubSyncSection: some View {
        VStack(alignment: .leading, spacing: 11) {
            HStack {
                Text("GitHub Sync")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(MyMindTheme.primaryText)

                Spacer()

                Text(syncSummaryLabel)
                    .font(.system(size: 11))
                    .foregroundStyle(MyMindTheme.secondaryText)
            }

            if case .error(let syncError) = appState.syncStatus {
                HStack(alignment: .top, spacing: 7) {
                    Image(systemName: "exclamationmark.circle.fill")
                        .font(.system(size: 11))
                        .foregroundStyle(MyMindTheme.danger)
                        .padding(.top, 2)
                    Text(syncError)
                        .font(.system(size: 11.5))
                        .foregroundStyle(MyMindTheme.danger)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(9)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(MyMindTheme.danger.opacity(0.10), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .stroke(MyMindTheme.danger.opacity(0.28), lineWidth: 1)
                )
            }

            if !appState.isGitHubConnected || isSyncError {
                tokenSetupBlock
            }

            if appState.isGitHubConnected {
                connectedControlsBlock
            }
        }
        .padding(12)
        .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
        )
    }

    private var tokenSetupBlock: some View {
        let canConnect = !tokenInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isSyncing

        return VStack(alignment: .leading, spacing: 9) {
            VStack(alignment: .leading, spacing: 4) {
                stepRow("1.", "Open GitHub to create a personal access token (gist scope pre-selected).")
                stepRow("2.", "Generate the token and copy it.")
                stepRow("3.", "Paste the token below and click \(appState.isGitHubConnected ? "Reconnect" : "Connect").")
            }

            Button {
                NSWorkspace.shared.open(Self.githubTokenURL)
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "arrow.up.right.square")
                        .font(.system(size: 11))
                    Text("Create GitHub Token")
                }
            }
            .buttonStyle(SecondaryActionButtonStyle())

            SecureField("Paste GitHub token (ghp_…)", text: $tokenInput)
                .textFieldStyle(.plain)
                .font(.system(size: 12))
                .foregroundStyle(MyMindTheme.primaryText)
                .focused($isTokenFieldFocused)
                .onSubmit {
                    if canConnect {
                        Task { await connectToken() }
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .stroke(
                            isTokenFieldFocused ? MyMindTheme.accent.opacity(0.55) : MyMindTheme.borderSubtle,
                            lineWidth: 1
                        )
                )

            HStack {
                Spacer()
                Button(appState.isGitHubConnected ? "Reconnect" : "Connect") {
                    Task { await connectToken() }
                }
                .buttonStyle(PrimaryActionButtonStyle(isDisabled: !canConnect))
                .disabled(!canConnect)
            }
        }
    }

    private var connectedControlsBlock: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Button {
                    Task {
                        await appState.syncNow()
                    }
                } label: {
                    HStack(spacing: 5) {
                        if isSyncing {
                            ProgressView()
                                .controlSize(.mini)
                                .scaleEffect(0.7)
                        } else {
                            Image(systemName: "arrow.triangle.2.circlepath")
                                .font(.system(size: 11))
                        }
                        Text(isSyncing ? "Syncing…" : "Sync Now")
                    }
                }
                .buttonStyle(SecondaryActionButtonStyle())
                .disabled(isSyncing)

                Spacer()

                Button("Disconnect") {
                    showQRCode = false
                    tokenInput = ""
                    appState.disconnectGitHub()
                }
                .buttonStyle(.plain)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(MyMindTheme.danger)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(MyMindTheme.danger.opacity(0.10), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .stroke(MyMindTheme.danger.opacity(0.28), lineWidth: 1)
                )
            }

            Divider()
                .overlay(MyMindTheme.borderSubtle)

            VStack(alignment: .leading, spacing: 9) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Pair with Android")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(MyMindTheme.primaryText)
                        Text("Keep the QR code hidden until you are ready to scan.")
                            .font(.system(size: 11))
                            .foregroundStyle(MyMindTheme.secondaryText)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    Spacer(minLength: 8)

                    Button(showQRCode ? "Hide QR Code" : "Show QR Code") {
                        showQRCode.toggle()
                    }
                    .buttonStyle(SecondaryActionButtonStyle())
                }

                if showQRCode {
                    qrPairingBlock
                }
            }
        }
    }

    @ViewBuilder
    private var qrPairingBlock: some View {
        if let cgImage = appState.pairingPayload?.renderQRImage(size: 220) {
            VStack(spacing: 8) {
                Image(nsImage: NSImage(cgImage: cgImage, size: NSSize(width: 220, height: 220)))
                    .interpolation(.none)
                    .resizable()
                    .frame(width: 220, height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .padding(8)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                Text("Scan this QR code in the myMind Android app to pair sync.")
                    .font(.system(size: 11))
                    .foregroundStyle(MyMindTheme.secondaryText)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .padding(.top, 4)
        } else {
            Text("Sync once while online to generate your Android pairing QR code.")
                .font(.system(size: 11.5))
                .foregroundStyle(MyMindTheme.secondaryText)
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        }
    }

    private var startupSection: some View {
        let isBundled = Bundle.main.bundleURL.pathExtension == "app"

        return VStack(alignment: .leading, spacing: 6) {
            Toggle(
                isOn: Binding(
                    get: { appState.launchAtLogin },
                    set: { appState.setLaunchAtLogin($0) }
                )
            ) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Launch at Login")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(MyMindTheme.primaryText)
                    Text("Start myMind silently in the menu bar when you log in.")
                        .font(.system(size: 11))
                        .foregroundStyle(MyMindTheme.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .toggleStyle(.switch)
            .disabled(!isBundled)

            if !isBundled {
                Text("Available when running from myMind.app.")
                    .font(.system(size: 11))
                    .foregroundStyle(MyMindTheme.mutedText)
            }
        }
        .padding(12)
        .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
        )
    }

    private func stepRow(_ number: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 6) {
            Text(number)
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(MyMindTheme.accent)
                .frame(width: 14, alignment: .leading)
            Text(text)
                .font(.system(size: 11.5))
                .foregroundStyle(MyMindTheme.secondaryText)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var isSyncing: Bool {
        if case .syncing = appState.syncStatus {
            return true
        }
        return false
    }

    private var isSyncError: Bool {
        if case .error = appState.syncStatus {
            return true
        }
        return false
    }

    private var syncSummaryLabel: String {
        switch appState.syncStatus {
        case .notConfigured:
            return "Not connected"
        case .syncing:
            return "Syncing…"
        case .offlineSavedLocally:
            return "Offline — saved locally"
        case .error:
            return "Error"
        case .idle(let lastSynced):
            if let lastSynced {
                return "Synced \(lastSynced.formatted(date: .omitted, time: .shortened))"
            }
            return "Connected"
        }
    }

    private func connectToken() async {
        let candidate = tokenInput
        await appState.connectGitHub(token: candidate)
        if appState.isGitHubConnected, !isSyncError {
            tokenInput = ""
        }
    }
}
