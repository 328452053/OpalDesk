import OpalDeskCore
import SwiftUI

@MainActor
struct LanguagePriorityControls: View {
    let preferences: PreferencesStore

    private var zh: Bool { preferences.resolvedLocale.language.languageCode?.identifier == "zh" }
    private func label(_ english: String, _ chinese: String) -> String { zh ? chinese : english }

    var body: some View {
        VStack(alignment: .trailing, spacing: 8) {
            if preferences.languagePriorities.isEmpty {
                Text(OpalL10n.text("lang.system"))
                    .foregroundStyle(.secondary)
            } else {
                ForEach(Array(preferences.languagePriorities.enumerated()), id: \.element) { offset, tag in
                    row(offset, tag)
                }
                Button(OpalL10n.text("lang.system")) { preferences.languagePriorities = [] }
            }
            Menu(label("Add language", "添加语言")) {
                ForEach(available, id: \.self) { tag in
                    Button(title(tag)) {
                        preferences.languagePriorities = MacLanguagePacks.normalized(preferences.languagePriorities + [tag])
                    }
                    .disabled(preferences.languagePriorities.count >= 3 || preferences.languagePriorities.contains(tag))
                }
            }
            if MacLanguagePacks.sampleAvailable {
                Button(preferences.traditionalChineseInstalled
                    ? label("Uninstall Traditional Chinese", "卸载繁体中文")
                    : label("Install Traditional Chinese sample", "安装繁体中文试用包")) {
                    preferences.traditionalChineseInstalled.toggle()
                }
            }
        }
        .buttonStyle(.bordered)
    }

    private var available: [String] {
        ["en", "zh-Hans"] + (preferences.traditionalChineseInstalled ? ["zh-Hant"] : [])
    }

    private func title(_ tag: String) -> String {
        switch tag {
        case "en": "English"
        case "zh-Hans": "简体中文"
        case "zh-Hant": preferences.traditionalChineseInstalled ? "繁體中文" : label("繁體中文 (not installed)", "繁體中文（未安装）")
        default: tag
        }
    }

    private func row(_ index: Int, _ tag: String) -> some View {
        HStack {
            Text("\(index + 1). \(title(tag))")
                .fixedSize(horizontal: false, vertical: true)
            Button { move(index, -1) } label: { Image(systemName: "chevron.up") }
                .accessibilityLabel(label("Move language up", "上移语言"))
                .disabled(index == 0)
            Button { move(index, 1) } label: { Image(systemName: "chevron.down") }
                .accessibilityLabel(label("Move language down", "下移语言"))
                .disabled(index == preferences.languagePriorities.count - 1)
            Button { preferences.languagePriorities.remove(at: index) } label: { Image(systemName: "xmark") }
                .accessibilityLabel(label("Remove from language order", "从语言顺序中移除"))
        }
    }

    private func move(_ index: Int, _ offset: Int) {
        var order = preferences.languagePriorities
        let destination = index + offset
        guard order.indices.contains(destination) else { return }
        order.swapAt(index, destination)
        preferences.languagePriorities = order
    }
}
