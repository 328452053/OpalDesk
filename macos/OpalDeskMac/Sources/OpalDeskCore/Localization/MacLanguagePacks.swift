import CryptoKit
import Foundation
import os

public enum MacLanguagePacks {
    private struct Envelope: Decodable {
        let schemaVersion: Int
        let keyId: String
        let payload: Data
        let signature: Data
    }

    private struct Pack: Decodable {
        struct Content: Decodable {
            let locale: String
            let messages: [String: String]
        }
        let schemaVersion: Int
        let id: String
        let type: String
        let versionCode: Int
        let targets: [String]
        let content: Content
    }

    private struct Pin: Decodable {
        let keyId: String
        let publicKey: Data
        let sha256: String
    }

    struct State: Sendable {
        var priorities: [String]?
        var traditionalChinese = false
    }

    private static let state = OSAllocatedUnfairLock(initialState: State())
    private static let sample = loadSample()

    public static var sampleAvailable: Bool { sample != nil }

    public static func update(priorities: [String]?, traditionalChinese: Bool) {
        state.withLock {
            $0 = State(priorities: priorities.map(normalized), traditionalChinese: traditionalChinese)
        }
    }

    public static func normalized(_ tags: [String]) -> [String] {
        var result = [String]()
        for raw in tags {
            let tag = raw.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "_", with: "-")
            guard tag.range(of: #"^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$"#, options: .regularExpression) != nil,
                  tag.count <= 60 else { continue }
            let normalized = Locale(identifier: tag).identifier.replacingOccurrences(of: "_", with: "-")
            if !result.contains(where: { $0.caseInsensitiveCompare(normalized) == .orderedSame }) {
                result.append(normalized)
            }
            if result.count == 3 { break }
        }
        return result
    }

    static func traditional(_ tag: String) -> Bool {
        let parts = tag.lowercased().split(separator: "-")
        guard parts.first == "zh", !parts.contains("hans") else { return false }
        return parts.contains("hant") || parts.contains { ["tw", "hk", "mo"].contains($0) }
    }

    static func builtin(for tag: String) -> ResolvedLanguage? {
        switch tag.lowercased().split(separator: "-").first {
        case "zh": return traditional(tag) ? nil : .zhHans
        case "en": return .en
        default: return nil
        }
    }

    public static var displayLocale: Locale? {
        let current = state.withLock { $0 }
        return candidates(current)?.first(where: {
            builtin(for: $0) != nil || (traditional($0) && current.traditionalChinese && sampleAvailable)
        }).map { Locale(identifier: $0) }
    }

    static func text(_ key: String, builtinText: (ResolvedLanguage) -> String?) -> String? {
        let current = state.withLock { $0 }
        guard let ordered = candidates(current) else { return nil }
        for tag in ordered {
            if traditional(tag), current.traditionalChinese, let word = sample?.content.messages["mac." + key] {
                return word
            }
            if let locale = builtin(for: tag), let word = builtinText(locale) { return word }
        }
        let primary = ordered.first ?? ""
        return (primary.lowercased().hasPrefix("zh") ? builtinText(.zhHans) : nil) ?? builtinText(.en)
    }

    private static func candidates(_ current: State) -> [String]? {
        current.priorities.map { $0.isEmpty ? normalized(Locale.preferredLanguages) : $0 }
    }

    private static func loadSample() -> Pack? {
        let bundle = OpalL10n.resourceBundle
        guard let packURL = bundle.url(forResource: "MacTraditional", withExtension: "opalpack"),
              let pinURL = bundle.url(forResource: "MacTraditionalPin", withExtension: "json"),
              let bytes = try? Data(contentsOf: packURL), bytes.count <= 524_288,
              let pinData = try? Data(contentsOf: pinURL),
              let pin = try? JSONDecoder().decode(Pin.self, from: pinData),
              SHA256.hash(data: bytes).map({ String(format: "%02x", $0) }).joined() == pin.sha256,
              let envelope = try? JSONDecoder().decode(Envelope.self, from: bytes),
              envelope.schemaVersion == 1, envelope.keyId == pin.keyId,
              envelope.payload.count <= 368_640, envelope.signature.count == 64,
              let publicKey = try? P256.Signing.PublicKey(derRepresentation: pin.publicKey),
              let signature = try? P256.Signing.ECDSASignature(rawRepresentation: envelope.signature),
              publicKey.isValidSignature(signature, for: Data("OpalDeskResourcePack/1\n".utf8) + envelope.payload),
              let pack = try? JSONDecoder().decode(Pack.self, from: envelope.payload),
              pack.id == "opaldesk.sample.zh-hant-mac", pack.schemaVersion == 1,
              pack.type == "language", pack.versionCode == 1, pack.targets == ["mac"],
              pack.content.locale == "zh-Hant",
              pack.content.messages.allSatisfy({ allowedKeys.contains($0.key) && safeText($0.value) })
        else { return nil }
        return pack
    }

    private static let allowedKeys: Set<String> = [
        "mac.lang.title", "mac.lang.footer", "mac.lang.system", "mac.settings.section.codec_fps"
    ]

    private static func safeText(_ value: String) -> Bool {
        !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && value.count <= 1_200 &&
            !value.contains(where: { "<>{}%".contains($0) }) &&
            !value.unicodeScalars.contains(where: {
                CharacterSet.controlCharacters.contains($0) || (0x202a...0x202e).contains($0.value) ||
                    (0x2066...0x2069).contains($0.value)
            })
    }
}
