import SwiftUI

/// Settings → About → Data sources and credits, and the privacy policy.
/// Port of the website's `web/src/pages/LegalPages.tsx`. Text from `Legal` (App/Legal.swift).

/// The unofficial-app disclaimer and copyright line (Settings → About, Data sources).
struct DisclaimerText: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(Legal.disclaimer)
            Text(Legal.copyright)
        }
        .font(.footnote)
        .foregroundStyle(.secondary)
    }
}

/// Small source credit under data that comes from someone else.
struct CreditText: View {
    let text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        Text(text)
            .font(.caption2)
            .foregroundStyle(.tertiary)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct DataSourcesView: View {
    var body: some View {
        List {
            Section {
                DisclaimerText()
                VStack(alignment: .leading, spacing: 6) {
                    Text(Legal.takedown)
                    Link("Contact us", destination: Legal.contactURL)
                }
                .font(.footnote)
                .foregroundStyle(.secondary)
            } header: {
                Text("About \(Legal.appName)")
            }

            Section {
                ForEach(Legal.dataSources) { source in
                    Link(destination: source.url) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(source.name)
                            Text(source.provides)
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            } header: {
                Text("Where the data comes from")
            } footer: {
                Text("Thanks to everyone who runs these sites and shares their data with the community.")
            }
        }
        .navigationTitle("Data sources and credits")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct PrivacyPolicyView: View {
    var body: some View {
        List {
            Section {
                Text("\(Legal.appName) · Last updated \(Legal.privacyUpdated)")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            ForEach(Legal.privacyPolicy) { section in
                Section(section.title) {
                    ForEach(section.paragraphs, id: \.self) { paragraph in
                        Text(Self.linked(paragraph))
                    }
                }
            }
        }
        .navigationTitle("Privacy policy")
        .navigationBarTitleDisplayMode(.inline)
    }

    /// The paragraph with its bare https:// links made tappable.
    static func linked(_ text: String) -> AttributedString {
        var result = AttributedString(text)
        guard let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) else { return result }
        for match in detector.matches(in: text, range: NSRange(text.startIndex..., in: text)) {
            guard let url = match.url, let range = Range(match.range, in: text),
                  let attributed = result.range(of: String(text[range])) else { continue }
            result[attributed].link = url
        }
        return result
    }
}

#Preview {
    NavigationStack { PrivacyPolicyView() }
}
