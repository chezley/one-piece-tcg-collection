import AuthenticationServices
import SwiftUI

/// Settings → Account: sign in, or who is signed in, a link to `AccountDetailView` and Sign out.
/// Port of `AccountPanel` in the website's `web/src/pages/AccountPage.tsx`.
struct AccountSection: View {
    @ObservedObject private var store = AccountStore.shared

    var body: some View {
        switch store.status {
        case .loading, .unavailable:
            if let error = store.errorMessage {
                Section("Account") { Text(error).font(.footnote).foregroundStyle(.red) }
            }
        case .signedOut:
            Section {
                SignInButtons(store: store, providers: store.providers)
                AccountMessages(store: store)
            } header: {
                Text("Account")
            } footer: {
                Text("Signing in is optional: everything works without an account, and your collection and decks stay on this device. Sign in to sync your collection, decks, logged games, binder art and marketplace settings with the website and your other devices.")
            }
        case .signedIn(let account):
            Section("Account") {
                LabeledContent("Signed in as \(Account.accountTitle(account))",
                               value: account.identities.map { $0.provider.name }.joined(separator: ", "))
                NavigationLink {
                    AccountDetailView()
                } label: {
                    LabeledContent("Manage account", value: "Sign-in methods, export, delete")
                }
                Button("Sign out") { Task { await store.signOut() } }
                    .disabled(store.isWorking)
                AccountMessages(store: store)
            }
            SyncSection()
        }
    }
}

/// Settings → Sync (signed in): status, Sync now, the first-sync question and the backup kept
/// before it. Port of `SyncRows` in the website's `web/src/pages/AccountPage.tsx`.
private struct SyncSection: View {
    @ObservedObject private var sync = SyncService.shared

    var body: some View {
        Section {
            if case .confirm(let preview) = sync.status {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Merge this device with your account?").font(.headline)
                    Text(Sync.firstSyncMessage(preview)).font(.footnote)
                }
                Button("Merge and sync") { Task { await sync.confirmFirstSync() } }
                Button("Not now", role: .cancel) { sync.declineFirstSync() }
            } else {
                TimelineView(.periodic(from: .now, by: 30)) { context in
                    LabeledContent("Sync", value: statusText(now: context.date))
                }
                Button("Sync now") { Task { await sync.syncNow() } }
                    .disabled(sync.status == .syncing)
            }
            if let backup = sync.backupURL {
                ShareLink(item: backup) {
                    Text("Share backup from before the first sync")
                }
            }
        } header: {
            Text("Sync")
        } footer: {
            Text("Your collection, decks, logged games, binder art and marketplace settings sync with the website and your other devices while you’re signed in. Changes made offline upload when you’re back online.")
        }
    }

    private func statusText(now: Date) -> String {
        switch sync.status {
        case .syncing: "Syncing…"
        case .offline: "Offline: changes will upload later"
        case .failed(let message): message
        case .off, .idle, .confirm: Sync.lastSyncedText(sync.syncedAt, now: now)
        }
    }
}

/// One button per sign-in method the server offers, each in its provider's branding (as the website's
/// `SignInButtons` in `AccountPage.tsx`). Apple is native Sign in with Apple when the server can check
/// its tokens, else the web flow like the others. With `linking`, they add a method to the account.
private struct SignInButtons: View {
    @ObservedObject var store: AccountStore
    let providers: [AuthProvider]
    var linking = false
    @Environment(\.colorScheme) private var colorScheme
    @State private var nonce = ""

    var body: some View {
        ForEach(providers) { provider in
            if provider == .apple && store.nativeApple {
                SignInWithAppleButton(linking ? .continue : .signIn) { request in
                    nonce = Account.makeVerifier()
                    request.requestedScopes = [.fullName, .email]
                    request.nonce = Account.sha256Hex(nonce)
                } onCompletion: { result in
                    let raw = nonce
                    Task { await store.signInWithApple(result, nonce: raw) }
                }
                .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
                .frame(height: 44)
                .clipShape(RoundedRectangle(cornerRadius: 8))
                .disabled(store.isWorking)
            } else {
                Button {
                    Task { await store.signIn(with: provider) }
                } label: {
                    Text(Account.signInLabel(provider, linking: linking))
                }
                .buttonStyle(ProviderButtonStyle(provider: provider, dark: colorScheme == .dark))
                .disabled(store.isWorking)
            }
        }
    }
}

/// A sign-in button in its provider's branding, the same size as the native Sign in with Apple
/// button: Google's white (dark: #131314) button with the four-colour G, Discord's blurple
/// #5865F2 with the white logo, and Apple black (dark: white) for the web flow. Same colours as
/// `.signin-btn` in the website's `styles.css`.
private struct ProviderButtonStyle: ButtonStyle {
    let provider: AuthProvider
    let dark: Bool
    @Environment(\.isEnabled) private var isEnabled

    private var background: Color {
        switch provider {
        case .apple: dark ? Color.white : Color.black
        case .google: dark ? Color(red: 0x13 / 255, green: 0x13 / 255, blue: 0x14 / 255) : Color.white
        case .discord: Color(red: 0x58 / 255, green: 0x65 / 255, blue: 0xF2 / 255)
        }
    }

    private var foreground: Color {
        switch provider {
        case .apple: dark ? Color.black : Color.white
        case .google: dark ? Color(red: 0xE3 / 255, green: 0xE3 / 255, blue: 0xE3 / 255)
            : Color(red: 0x1F / 255, green: 0x1F / 255, blue: 0x1F / 255)
        case .discord: Color.white
        }
    }

    private var outline: Color {
        guard provider == .google else { return .clear }
        return dark ? Color(red: 0x8E / 255, green: 0x91 / 255, blue: 0x8F / 255)
            : Color(red: 0x74 / 255, green: 0x77 / 255, blue: 0x75 / 255)
    }

    @ViewBuilder private var logo: some View {
        switch provider {
        case .apple: Image(systemName: "apple.logo").font(.system(size: 17, weight: .medium))
        case .google: Image("GoogleLogo").resizable().scaledToFit().frame(width: 18, height: 18)
        case .discord: Image("DiscordLogo").renderingMode(.template).resizable().scaledToFit().frame(width: 20, height: 20)
        }
    }

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 8) {
            logo.accessibilityHidden(true)
            configuration.label.font(.system(size: 17, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
        }
        .foregroundStyle(foreground)
        .frame(maxWidth: .infinity, minHeight: 44)
        .background(background, in: RoundedRectangle(cornerRadius: 8))
        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(outline, lineWidth: 1))
        .opacity(isEnabled ? (configuration.isPressed ? 0.75 : 1) : 0.45)
        .contentShape(RoundedRectangle(cornerRadius: 8))
    }
}

private struct AccountMessages: View {
    @ObservedObject var store: AccountStore

    var body: some View {
        if let error = store.errorMessage {
            Text(error).font(.footnote).foregroundStyle(.red)
        } else if let message = store.message {
            Text(message).font(.footnote).foregroundStyle(.green)
        }
    }
}

/// Account screen: linked sign-in methods, export, sign out, delete.
/// Port of `AccountPage` in `web/src/pages/AccountPage.tsx`.
struct AccountDetailView: View {
    @ObservedObject private var store = AccountStore.shared
    @Environment(\.dismiss) private var dismiss
    @State private var exportDocument: BackupDocument?
    @State private var isExporting = false
    @State private var pendingRemoval: AuthProvider?
    @State private var isConfirmingDelete = false

    var body: some View {
        Form {
            if let account = store.account {
                Section(Account.accountTitle(account)) {
                    if let email = account.user.email { LabeledContent("Email", value: email) }
                    LabeledContent("Member since", value: String(account.user.createdAt.prefix(10)))
                }

                Section {
                    ForEach(account.identities) { identity in
                        HStack {
                            VStack(alignment: .leading) {
                                Text(identity.provider.name)
                                if let email = identity.email { Text(email).font(.caption).foregroundStyle(.secondary) }
                            }
                            Spacer()
                            Button("Remove", role: .destructive) { pendingRemoval = identity.provider }
                                .buttonStyle(.borderless)
                                .disabled(!Account.canRemoveIdentity(account.identities, identity.provider) || store.isWorking)
                        }
                    }
                    SignInButtons(store: store,
                                  providers: Account.linkableProviders(available: store.providers, identities: account.identities),
                                  linking: true)
                } header: {
                    Text("Linked sign-in methods")
                } footer: {
                    Text("Sign in with any of these. Methods that share a verified email are linked automatically.")
                }

                Section {
                    Button("Export account data") {
                        Task {
                            if let data = await store.exportData() {
                                exportDocument = BackupDocument(data: data)
                                isExporting = true
                            }
                        }
                    }
                    Button("Sign out") { Task { await store.signOut(); dismiss() } }
                    Button("Sign out everywhere") { Task { await store.signOut(everywhere: true); dismiss() } }
                    Button("Delete account", role: .destructive) { isConfirmingDelete = true }
                    AccountMessages(store: store)
                } header: {
                    Text("Your account data")
                } footer: {
                    Text("Download everything we store about your account (a JSON file), sign out, or delete the account and all its data.")
                }
            } else {
                Section { Text("You’re signed out.").foregroundStyle(.secondary) }
            }
        }
        .navigationTitle("Account")
        .disabled(store.isWorking)
        .fileExporter(isPresented: $isExporting, document: exportDocument, contentType: .json,
                      defaultFilename: "logposedeck-account-\(String(ISO8601DateFormatter().string(from: Date()).prefix(10)))") { _ in }
        .confirmationDialog(
            "Stop signing in with \(pendingRemoval?.name ?? "")?",
            isPresented: Binding(get: { pendingRemoval != nil }, set: { if !$0 { pendingRemoval = nil } }),
            titleVisibility: .visible
        ) {
            Button("Remove", role: .destructive) {
                if let provider = pendingRemoval { Task { await store.removeIdentity(provider) } }
                pendingRemoval = nil
            }
        }
        .confirmationDialog("Delete your \(Legal.appName) account?", isPresented: $isConfirmingDelete, titleVisibility: .visible) {
            Button("Delete account", role: .destructive) {
                Task {
                    await store.deleteAccount()
                    dismiss()
                }
            }
        } message: {
            Text("This deletes everything stored with your account and can’t be undone. Your collection and decks on this device are kept.")
        }
    }
}
