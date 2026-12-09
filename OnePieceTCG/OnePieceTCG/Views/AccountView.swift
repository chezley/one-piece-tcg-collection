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
                Text("Signing in is optional: everything works without an account, and your collection and decks stay on this device. An account is the first step towards syncing them across your devices.")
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
        }
    }
}

/// One button per sign-in method the server offers. Apple is native Sign in with Apple when the
/// server can check its tokens, else the web flow like the others. With an account, they add a method.
private struct SignInButtons: View {
    @ObservedObject var store: AccountStore
    let providers: [AuthProvider]
    var verb = "Sign in with"
    @Environment(\.colorScheme) private var colorScheme
    @State private var nonce = ""

    var body: some View {
        ForEach(providers) { provider in
            if provider == .apple && store.nativeApple {
                SignInWithAppleButton(store.account == nil ? .signIn : .continue) { request in
                    nonce = Account.makeVerifier()
                    request.requestedScopes = [.fullName, .email]
                    request.nonce = Account.sha256Hex(nonce)
                } onCompletion: { result in
                    let raw = nonce
                    Task { await store.signInWithApple(result, nonce: raw) }
                }
                .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
                .frame(height: 44)
                .disabled(store.isWorking)
            } else {
                Button("\(verb) \(provider.name)") {
                    Task { await store.signIn(with: provider) }
                }
                .disabled(store.isWorking)
            }
        }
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
                                  verb: "Add")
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
