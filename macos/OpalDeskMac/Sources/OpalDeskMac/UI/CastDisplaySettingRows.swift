import AppKit
import OpalDeskCore
import SwiftUI

extension OpalSettingsContentView {
    var languageSetting: some View {
        return OpalSettingsRow(
            title: OpalL10n.text("lang.title"),
            subtitle: OpalL10n.text("lang.footer"),
            icon: "globe",
            iconTint: OpalFluidPalette.brandBlue,
            showsDivider: false
        ) {
            LanguagePriorityControls(preferences: model.preferences)
                .frame(minWidth: 220)
        }
    }

    var codecSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.codec.label"),
            subtitle: OpalL10n.text("settings.codec.sub"),
            icon: "film",
            iconTint: OpalFluidPalette.brandBlue
        ) {
            OpalSegmentedControl(
                selection: $prefs.preferredCodec,
                options: [
                    OpalSegmentOption(value: OpalCastVideoCodec.hevc, label: "HEVC"),
                    OpalSegmentOption(value: OpalCastVideoCodec.h264, label: "H.264"),
                ] + (Av1Obu.hardwareDecodeSupported ? [OpalSegmentOption(value: OpalCastVideoCodec.av1, label: OpalL10n.text("settings.codec.av1_beta"))] : []),
                compact: true
            )
        }
    }

    var fpsSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.fps.label"),
            subtitle: OpalL10n.text("settings.fps.sub"),
            icon: "speedometer",
            iconTint: OpalFluidPalette.brandCyan
        ) {
            TargetFPSMenu(value: prefs.targetFPS, apply: model.applyTargetFPS)
        }
    }

    var bitrateSetting: some View {
        OpalSettingsRow(title: OpalL10n.text("settings.bitrate.label"), icon: "waveform.path") {
            CastBitrateSlider(value: model.preferences.bitrateKbps, commit: model.applyBitrateKbps)
        }
    }

    var displayModeSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.display_mode.label"),
            subtitle: OpalL10n.text("settings.display_mode.sub"),
            icon: "macwindow",
            iconTint: OpalFluidPalette.brandBlue
        ) {
            OpalSegmentedControl(
                selection: Binding(
                    get: { prefs.defaultDisplayMode },
                    set: { mode in
                        prefs.defaultDisplayMode = mode
                        model.displayMode = mode
                    }
                ),
                options: [
                    OpalSegmentOption(value: OpalCastDisplayMode.dex, label: OpalL10n.text("hub.mode.dex")),
                    OpalSegmentOption(value: OpalCastDisplayMode.mirror, label: OpalL10n.text("hub.mode.mirror")),
                ],
                compact: true
            )
        }
    }

    var dpiSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.dpi.label"),
            subtitle: OpalL10n.text("settings.dpi.sub"),
            icon: "textformat.size",
            iconTint: OpalFluidPalette.brandViolet,
            showsDivider: false
        ) {
            Picker("", selection: Binding(
                get: { prefs.defaultDPI },
                set: { newDPI in
                    prefs.defaultDPI = newDPI
                    model.selectDPI(newDPI)
                }
            )) {
                ForEach(DisplayPresets.dpiOptions, id: \.self) { dpi in
                    Text(dpi == DisplayPresets.automaticReceiverDPI ? OpalL10n.text("common.auto") : "\(dpi) DPI").tag(dpi)
                }
            }
            .labelsHidden()
            .pickerStyle(.menu)
            .frame(width: 112)
        }
    }

    var audioSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.audio.toggle"),
            subtitle: OpalL10n.text("settings.audio.sub"),
            icon: "speaker.wave.2.fill",
            iconTint: OpalFluidPalette.brandEmerald
        ) {
            Toggle("", isOn: $prefs.audioEnabled)
                .labelsHidden()
                .toggleStyle(.switch)
        }
    }

    var hudSetting: some View {
        @Bindable var prefs = model.preferences
        return OpalSettingsRow(
            title: OpalL10n.text("settings.hud.title"),
            subtitle: OpalL10n.text("settings.hud.sub"),
            icon: "gauge.with.dots.needle.67percent",
            iconTint: OpalFluidPalette.brandCyan,
            showsDivider: false
        ) {
            Toggle("", isOn: $prefs.showHUDStats)
                .labelsHidden()
                .toggleStyle(.switch)
        }
    }
}

/// Index the actual negotiated choices rather than quantizing a legacy custom preference.
struct CastBitrateSteps {
    let options: [Int]

    init(_ current: Int) {
        let presets = DisplayPresets.bitrateOptionsKbps
        options = current > 0 && !presets.contains(current) ? (presets + [current]).sorted() : presets
    }

    static func label(_ kbps: Int) -> String {
        if kbps == 0 { return OpalL10n.text("settings.bitrate.auto_option") }
        let rate = (Double(kbps) / 1000).formatted(.number.precision(.fractionLength(0...3)))
        return "\(rate) Mbps"
    }
}

struct CastBitrateSlider: View {
    let value: Int
    let commit: (Int) -> Void
    @State private var draft: Int?
    @State private var lastManual: Int = 24000

    var body: some View {
        let steps = Array(CastBitrateSteps(value).options.dropFirst())
        VStack(alignment: .trailing, spacing: 6) {
            Toggle(OpalL10n.text("common.auto"), isOn: Binding(
                get: { value == 0 },
                set: { enabled in
                    if value > 0 { lastManual = value }
                    commit(enabled ? 0 : lastManual)
                }
            )).toggleStyle(.switch)
            if value > 0 {
                HStack(spacing: 8) {
                    Slider(value: Binding(
                        get: { Double(steps.firstIndex(of: draft ?? value) ?? 0) },
                        set: { draft = steps[Int($0.rounded())] }
                    ), in: 0...Double(steps.count - 1), step: 1) { editing in
                        if !editing {
                            if let draft, draft != value { commit(draft) }
                            draft = nil
                        }
                    }
                    .accessibilityLabel(OpalL10n.text("settings.bitrate.label"))
                    .accessibilityValue(CastBitrateSteps.label(draft ?? value))
                    .frame(width: 136)
                    Text(CastBitrateSteps.label(draft ?? value)).monospacedDigit()
                        .frame(minWidth: 72, alignment: .trailing)
                }
            }
        }.onChange(of: value) { _, _ in draft = nil }
    }
}
