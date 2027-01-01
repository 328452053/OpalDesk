import AppKit
import OpalDeskCore
import SwiftUI

enum OpalSettingsCategory: String, CaseIterable, Identifiable {
    case display
    case companion
    case devices
    case updates

    var id: String { rawValue }

    var title: String {
        switch self {
        case .display: return OpalL10n.text("settings.cat.display")
        case .companion: return OpalL10n.text("settings.cat.companion")
        case .devices: return OpalL10n.text("settings.cat.devices")
        case .updates: return OpalL10n.text("settings.cat.updates")
        }
    }

    var icon: String {
        switch self {
        case .display: return "display"
        case .companion: return "iphone.radiowaves.left.and.right"
        case .devices: return "lock.shield"
        case .updates: return "arrow.down.circle"
        }
    }
}

/// Standalone `⌘,` macOS Settings window hosting the exact same iOS Inset-Grouped settings
/// design as the embedded Hub settings tab (zero dated macOS `Form.formStyle(.grouped)` chrome).
public struct SettingsView: View {
    @Bindable public var model: AppModel

    public init(model: AppModel) {
        self.model = model
    }

    public var body: some View {
        let _ = model.preferences.localizationRevision
        ScrollView {
            OpalSettingsContentView(model: model, isEmbeddedInHub: false)
                .padding(OpalSpacing.xl)
        }
        .frame(minWidth: 510, idealWidth: 820, maxWidth: 1080, minHeight: 420, idealHeight: 630)
        .background(OpalAmbientBackdrop(intensity: 0.72, accent: OpalFluidPalette.brandIndigo))
        .environment(\.opalAccent, OpalFluidPalette.brandIndigo)
    }
}

/// Shared LightIsle / iOS Inset-Grouped settings body used both in `DeviceHubView` and `SettingsView`.
struct OpalSettingsContentView: View {
    @Bindable var model: AppModel
    var isEmbeddedInHub: Bool = true

    @State private var activeCategory: OpalSettingsCategory = .display
    @State private var confirmRevokeAll: Bool = false
    @State private var settingsQuery = ""

    var body: some View {
        let _ = model.preferences.localizationRevision
        VStack(alignment: .leading, spacing: OpalSpacing.xl) {
            OpalSearchField(placeholder: OpalL10n.text("workspace.settings_search"), text: $settingsQuery)
            if settingsQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .top, spacing: 24) {
                        categoryRail.frame(width: 172)
                        VStack(alignment: .leading, spacing: 20) { categoryContent(activeCategory) }
                            .frame(minWidth: 500, maxWidth: .infinity)
                    }
                    VStack(alignment: .leading, spacing: 20) {
                        Picker("", selection: $activeCategory) {
                            ForEach(OpalSettingsCategory.allCases) { Text($0.title).tag($0) }
                        }
                        .labelsHidden()
                        .accessibilityLabel(OpalL10n.text("workspace.settings_search"))
                        .pickerStyle(.menu)
                        categoryContent(activeCategory)
                    }
                }
            } else {
                let matches = CastSetting.results(for: settingsQuery)
                if matches.isEmpty {
                    Text(OpalL10n.text("workspace.no_matches")).foregroundStyle(.secondary)
                }
                ForEach(OpalSettingsCategory.allCases) { category in
                    let rows = matches.filter { $0.category == category }
                    if !rows.isEmpty {
                        OpalSettingsGroup(title: category.title) {
                            ForEach(rows) { setting in settingRow(setting) }
                        }
                    }
                }
            }
        }
        .confirmationDialog(
            OpalL10n.text("settings.trusted.revoke_all_title"),
            isPresented: $confirmRevokeAll,
            titleVisibility: .visible
        ) {
            Button(OpalL10n.text("settings.trusted.revoke_all_btn"), role: .destructive) { model.revokeAllTrustedDevices() }
            Button(OpalL10n.text("common.cancel"), role: .cancel) {}
        } message: {
            Text(OpalL10n.text("settings.trusted.revoke_all_msg"))
        }
    }

    private var categoryRail: some View {
        VStack(spacing: 4) {
            ForEach(OpalSettingsCategory.allCases) { category in
                let selected = activeCategory == category
                Button {
                    activeCategory = category
                } label: {
                    Label(category.title, systemImage: category.icon)
                        .font(.system(size: 13, weight: selected ? .semibold : .regular))
                        .frame(maxWidth: .infinity, minHeight: 34, alignment: .leading)
                        .padding(.horizontal, 10)
                        .background(
                            .tint.opacity(selected ? 0.14 : 0),
                            in: RoundedRectangle(cornerRadius: OpalRadius.control, style: .continuous)
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(6)
        .opalGlassSurface(.inset, cornerRadius: OpalRadius.card)
    }

    @ViewBuilder
    private func categoryContent(_ category: OpalSettingsCategory) -> some View {
        switch category {
        case .display: displaySettingsSections
        case .companion: inputAndCompanionSections
        case .devices: adbAndTrustedDevicesSections
        case .updates: CastUpdateView()
        }
    }

    // MARK: - 1. Display & Stream

    @ViewBuilder
    private var displaySettingsSections: some View {
        OpalSettingsGroup(title: OpalL10n.text("settings.section.codec_fps")) {
            settingRow(.codec)

            settingRow(.fps)

            settingRow(.bitrate)

            settingRow(.displayMode)

            settingRow(.dpi)
        }

        OpalSettingsGroup(title: OpalL10n.text("settings.section.overlay")) {
            settingRow(.audio)

            settingRow(.hud)
        }
        OpalSettingsGroup(title: OpalL10n.text("lang.section")) {
            settingRow(.language)
        }
    }

    // MARK: - 2. Input & Companion Continuity

    @ViewBuilder
    private var inputAndCompanionSections: some View {
        OpalSettingsGroup(
            title: OpalL10n.text("settings.section.companion"),
            footer: OpalL10n.text("settings.companion.group_footer")
        ) {
            settingRow(.companion)

            settingRow(.notifications)

            settingRow(.otp)

            settingRow(.calls)

            settingRow(.media)

            settingRow(.ble)

            settingRow(.directOpen)
        }

        OpalSettingsGroup(
            title: OpalL10n.text("settings.input.group"),
            footer: OpalL10n.text("settings.input.group_footer")
        ) {
            settingRow(.input)

            settingRow(.commandControl)

            settingRow(.clipboard)

            settingRow(.toolbar)
            settingRow(.gestures)
        }
    }

    // MARK: - 3. ADB & Trusted Devices

    @ViewBuilder
    private var adbAndTrustedDevicesSections: some View {
        OpalSettingsGroup(
            title: OpalL10n.text("settings.adb.group"),
            footer: OpalL10n.text("settings.adb.footer")
        ) {
            settingRow(.adbStatus)

            settingRow(.adbPath)

            settingRow(.usbTether)
        }

        settingRow(.trust)
    }

    var trustedSettings: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack {
                Text(OpalL10n.text("settings.trusted.title"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(.primary.opacity(0.86))
                    .padding(.horizontal, 4)
                Spacer()
                if !model.discovery.trustedDevices.isEmpty {
                    Button(OpalL10n.text("common.clear_all")) { confirmRevokeAll = true }
                        .buttonStyle(OpalLiquidButtonStyle(variant: .destructive, size: .mini, isPill: true))
                }
            }

            VStack(spacing: 0) {
                if model.discovery.trustedDevices.isEmpty {
                    OpalEmptyStateRow(
                        icon: "lock.shield",
                        tint: OpalFluidPalette.brandEmerald,
                        title: OpalL10n.text("settings.trusted.empty_title"),
                        subtitle: OpalL10n.text("settings.trusted.empty_desc")
                    )
                } else {
                    ForEach(Array(model.discovery.trustedDevices.enumerated()), id: \.element.id) { idx, device in
                        trustedDeviceRow(device, showsDivider: idx < model.discovery.trustedDevices.count - 1)
                    }
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: OpalRadius.panel, style: .continuous))
            .opalGlassSurface(.panel)
        }
    }

    private func trustedDeviceRow(_ device: TrustedDevice, showsDivider: Bool) -> some View {
        let endpointText: String = {
            if let host = device.lastHost, let port = device.lastPort {
                return "\(OpalL10n.format("hub.fingerprint_fmt", device.shortFingerprint)) · \(host):\(port)"
            }
            return OpalL10n.format("hub.fingerprint_fmt", device.shortFingerprint)
        }()

        return OpalSettingsRow(
            title: device.deviceName,
            subtitle: endpointText,
            icon: "iphone.radiowaves.left.and.right",
            iconTint: OpalFluidPalette.brandEmerald,
            showsDivider: showsDivider
        ) {
            Button(OpalL10n.text("settings.trusted.revoke")) { model.revokeTrustedDevice(device) }
                .buttonStyle(OpalLiquidButtonStyle(variant: .destructive, size: .small, isPill: true))
        }
    }

    func bleAuthDescription(for state: BleAuthorizationState) -> String {
        switch state {
        case .ready:
            return OpalL10n.text("settings.ble.ready")
        case .poweredOff:
            return OpalL10n.text("settings.ble.off")
        case .unauthorized:
            return OpalL10n.text("settings.ble.unauthorized")
        case .unsupported:
            return OpalL10n.text("settings.ble.unsupported")
        case .unknown:
            return OpalL10n.text("settings.ble.unknown")
        }
    }

    func pickCustomAdbBinary() {
        guard let url = OpalFilePanels.pickAdbExecutable() else { return }
        model.preferences.customAdbPath = url.path
        model.refreshAdbPath()
    }
}
