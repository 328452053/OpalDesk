import OpalDeskCore
import SwiftUI

/// The native Cast menu and the optional popout overlay share the same actions.
struct PopoutAppearanceMenuItems: View {
    let controller: PopoutAppController
    var allowAction: () -> Bool = { true }

    var body: some View {
        Section(OpalL10n.text("popout.menu.aspect_section")) {
            ForEach(PopoutAspectPreset.allCases) { preset in
                Button {
                    if allowAction() { controller.applyAspectPreset(preset) }
                } label: {
                    HStack {
                        Label(preset.title, systemImage: preset.systemImage)
                        if controller.activePreset == preset { Image(systemName: "checkmark") }
                    }
                }
            }
        }
        dpiMenu
        Button {
            if allowAction() { controller.setCompatibilityResolution(!controller.isCompatibilityResolution) }
        } label: {
            HStack {
                Text(OpalL10n.text("popout.menu.compat_res"))
                if controller.isCompatibilityResolution { Image(systemName: "checkmark") }
            }
        }
        Button {
            if allowAction() { controller.toggleFavorite() }
        } label: {
            Label(
                controller.isFavorite ? OpalL10n.text("popout.menu.pinned_fav") : OpalL10n.text("popout.menu.pin_fav"),
                systemImage: controller.isFavorite ? "star.fill" : "star"
            )
        }
        Divider()
        Button(OpalL10n.text("popout.menu.reload_window"), systemImage: "arrow.clockwise") {
            if allowAction() { controller.retryStart() }
        }
        Button(OpalL10n.text("popout.menu.refresh_idr"), systemImage: "arrow.triangle.2.circlepath") {
            if allowAction() { controller.requestIDR() }
        }
    }

    private var dpiMenu: some View {
        Menu(OpalL10n.text("popout.menu.custom_dpi")) {
            dpiOption(nil)
            Divider()
            ForEach(PopoutAppController.customDpiOptions, id: \.self) { dpiOption($0) }
        }
    }

    private func dpiOption(_ dpi: Int?) -> some View {
        let title = dpi.map { "\($0) DPI" } ?? OpalL10n.text("common.auto")
        return Button {
            if allowAction() { controller.setCustomDpi(dpi) }
        } label: {
            HStack {
                Text(title)
                if controller.customDpi == dpi { Image(systemName: "checkmark") }
            }
        }
    }
}
