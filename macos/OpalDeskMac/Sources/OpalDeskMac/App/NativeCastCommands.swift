import AppKit
import OpalDeskCore
import SwiftUI

/// Standard macOS menu bar, not a floating window. Remote operations capture and
/// revalidate the owning window/session; application-wide utilities don't target a cast.
struct NativeCastCommands: Commands {
    let model: AppModel
    let focus: CastMenuFocus
    @Environment(\.openWindow) private var openWindow

    var body: some Commands {
        let _ = focus.revision
        let _ = model.preferences.appLanguage
        let context = Context(ownership: CastMenuOwnership.current(model: model), model: model)
        CommandMenu(OpalL10n.text("cast.edge.menu_title")) {
            if let title = context.title {
                Text(title)
                Divider()
            }
            primaryControls(context)
            Divider()
            Menu(OpalL10n.text("cast.edge.menu_navigation")) { navigationControls(context) }
            Menu(OpalL10n.text("cast.edge.menu_device")) { deviceControls(context) }
            Menu(OpalL10n.text("cast.edge.toolbar_display")) { displayControls(context) }
            Menu(OpalL10n.text("cast.edge.toolbar_capture")) { audioAndCaptureControls(context) }
            Divider()
            if context.isDesktop || context.popout != nil {
                disconnectControl(context)
            } else {
                Text(OpalL10n.text("cast.edge.menu_focus_cast"))
            }
            Toggle(OpalL10n.text("cast.edge.toolbar_visibility"), isOn: Binding(
                get: { model.preferences.showCastToolbar },
                set: { model.preferences.showCastToolbar = $0 }
            ))
            .keyboardShortcut("u", modifiers: [.command, .option, .shift])
            Button(OpalL10n.text("menu.quit_opaldesk")) { model.forceTerminateApp() }
                .keyboardShortcut("q", modifiers: [.command, .option])
        }
    }

    @ViewBuilder
    private func primaryControls(_ context: Context) -> some View {
        command("cast.edge.menu_open_quick", icon: "square.grid.2x2", context,
                when: context.isDesktop && model.canUseWorkspaceQuick && !model.workspaceQuick.isPanelOpen) {
            guard model.canUseWorkspaceQuick else { return }
            model.workspaceQuick.present(from: .castMenu, send: model.sendWorkspaceQuick)
        }
        command("menu.back", icon: "chevron.backward", context, when: context.authenticated) {
            if let popout = context.popout { popout.sendAndroidBack() }
            else { model.sendAndroidBack() }
        }
        .keyboardShortcut("[", modifiers: [.command])

        if context.isDesktop && model.canExitRemoteFullscreen {
            command("display.exit_fullscreen", icon: "pip.exit", context, run: model.exitAndroidAppFullscreen)
        }
        if context.isDesktop {
            command(model.isWindowFullscreen ? "cast.edge.exit_local_fullscreen" : "menu.enter_fullscreen",
                    icon: model.isWindowFullscreen ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right",
                    context, run: model.toggleMainWindowFullscreen)
            .keyboardShortcut("f", modifiers: [.command, .control])
        } else if let popout = context.popout, popout.isNativeFullscreen {
            command("cast.edge.exit_local_fullscreen", icon: "arrow.down.right.and.arrow.up.left",
                    context, run: popout.exitNativeFullscreen)
            .keyboardShortcut("f", modifiers: [.command, .control])
        }
    }

    @ViewBuilder
    private func navigationControls(_ context: Context) -> some View {
        if let popout = context.popout {
            command("popout.return_desktop_help", icon: "macwindow.on.rectangle",
                    context, when: popout.isAuthenticated && popout.canReturnToDesktop) {
                guard popout.isAuthenticated && popout.canReturnToDesktop else { return }
                popout.returnToDesktop()
            }
        } else {
            command("menu.home", icon: "house", context, when: context.authenticated, run: model.sendAndroidHome)
                .keyboardShortcut("h", modifiers: [.command, .shift])
            command("menu.recents", icon: "rectangle.stack", context, when: context.authenticated, run: model.sendAndroidRecents)
        }
    }

    @ViewBuilder
    private func deviceControls(_ context: Context) -> some View {
        Button(OpalL10n.text("hub.dashboard.title"), systemImage: "macbook.and.iphone") {
            showWindow(WindowID.deviceDashboard)
        }
        Button(OpalL10n.text("menu.phone_files_ellipsis"), systemImage: "folder") {
            openPhoneFiles(context)
        }
        .keyboardShortcut("f", modifiers: [.command, .shift])
        .disabled(context.ownership != nil && context.fingerprint == nil)

        if context.isDesktop {
            command("hub.row.standalone_window", icon: "macwindow.on.rectangle", context, when: context.authenticated) {
                model.openRemoteAppPicker(for: .activeDesktop)
            }
            command("menu.install_apk_ellipsis", icon: "shippingbox", context, when: context.authenticated) {
                model.presentApkFileChooser(targetWindow: .main)
            }
            .keyboardShortcut("i", modifiers: [.command, .shift])
        }
        if context.ownership == nil || model.deviceFileChannel?.fingerprint == context.fingerprint {
            Button(
                OpalL10n.text(model.finderMountState.isMounted ? "menu.open_finder_disk" : "menu.mount_finder"),
                systemImage: "externaldrive"
            ) {
                guard context.ownership == nil || (isCurrent(context) && model.deviceFileChannel?.fingerprint == context.fingerprint) else { return }
                if model.finderMountState.isMounted { model.openMountedFinderVolume() }
                else { model.toggleFinderMount() }
            }
            .keyboardShortcut("f", modifiers: [.command, .option])
            .disabled(!model.isAnyChannelConnected)
        }
        Button(OpalL10n.text("menu.shortcuts_ellipsis")) { model.openShortcutManager() }
    }

    @ViewBuilder
    private func displayControls(_ context: Context) -> some View {
        if let popout = context.popout {
            popoutDisplayControls(popout, context: context)
        } else if context.isDesktop {
            desktopDisplayControls(context)
        }
        command("menu.reload_dpi", icon: "textformat.size", context,
                when: context.authenticated && (context.popout != nil || !model.deviceState.topAppPackage.isEmpty)) {
            if let popout = context.popout { popout.reloadAppDPI() }
            else { model.reloadCurrentAppDPI() }
        }
        command("menu.request_idr", icon: "arrow.triangle.2.circlepath", context, when: context.authenticated) {
            if let popout = context.popout { popout.requestIDR() }
            else { model.requestIDR() }
        }
    }

    @ViewBuilder
    private func desktopDisplayControls(_ context: Context) -> some View {
        command(model.isBlackoutActive ? "menu.screen_on" : "menu.screen_off",
                icon: model.isBlackoutActive ? "iphone" : "iphone.slash", context,
                when: context.authenticated, run: model.toggleBlackout)
        .keyboardShortcut("b", modifiers: [.command, .shift])
        command("menu.toggle_mode", icon: "macwindow", context, when: context.authenticated, run: model.toggleDisplayMode)
            .keyboardShortcut("d", modifiers: [.command, .shift])
        command("menu.rotate_cw", icon: "rotate.right", context, when: context.authenticated, run: model.rotateClockwise)
            .keyboardShortcut("r", modifiers: [.command, .shift])
        if model.displayMode == .mirror && !model.isWindowFullscreen {
            command(model.mainCastEdgeDock.isPreview ? "cast.edge.preview_restore" : "cast.edge.preview_enter",
                    icon: "pip.enter", context, when: context.authenticated && context.hasFrame, run: toggleMirrorDock)
        }
        Toggle(OpalL10n.text("display.cursor.single"), isOn: Binding(
            get: { model.preferences.hideLocalCursor },
            set: {
                guard isCurrent(context) else { return }
                model.preferences.hideLocalCursor = $0
                model.popoutManager.updateHideLocalCursor($0)
            }
        ))
        Toggle(OpalL10n.text("settings.hud.title"), isOn: Binding(
            get: { model.preferences.showHUDStats },
            set: { if isCurrent(context) { model.preferences.showHUDStats = $0 } }
        ))
        Menu(OpalL10n.text("settings.bitrate.label")) {
            ForEach(DisplayPresets.bitrateOptionsKbps, id: \.self) { rate in
                let label = rate == 0 ? OpalL10n.text("settings.bitrate.auto_option") : "\(rate / 1000) Mbps"
                Button {
                    if isCurrent(context) { model.applyBitrateKbps(rate) }
                } label: {
                    if model.preferences.bitrateKbps == rate { Label(label, systemImage: "checkmark") }
                    else { Text(label) }
                }
            }
        }
        .disabled(!context.authenticated)
    }

    @ViewBuilder
    private func audioAndCaptureControls(_ context: Context) -> some View {
        command(context.muted ? "menu.unmute" : "menu.mute", icon: context.muted ? "speaker.slash" : "speaker.wave.2",
                context, when: context.authenticated) {
            if let popout = context.popout { popout.toggleAudioMute() }
            else { model.toggleAudio() }
        }
        .keyboardShortcut("m", modifiers: [.command, .shift])

        if context.isDesktop {
            command(model.isMicEnabled ? "display.mic.off_help" : "display.mic.on_help",
                    icon: model.isMicEnabled ? "mic.fill" : "mic.slash", context,
                    when: context.authenticated, run: model.toggleMicrophone)
            command(model.isCameraEnabled ? "display.cam.off_help" : "display.cam.on_help",
                    icon: model.isCameraEnabled ? "video.fill" : "video.slash", context,
                    when: context.authenticated, run: model.toggleCamera)
        }
        command("menu.screenshot", icon: "camera", context, when: context.authenticated && context.hasFrame) {
            if let popout = context.popout { popout.captureScreenshot() }
            else { model.captureMainWindowScreenshot() }
        }
        .keyboardShortcut("s", modifiers: [.command, .shift])

        Button {
            guard isCurrent(context) else { return }
            if let popout = context.popout { popout.toggleRecording() }
            else { model.toggleMainWindowRecording() }
        } label: {
            Label(context.recordingDuration.map { OpalL10n.format("menu.stop_recording_fmt", $0) } ?? OpalL10n.text("menu.start_recording"),
                  systemImage: context.recordingDuration == nil ? "record.circle" : "stop.circle.fill")
        }
        .keyboardShortcut("v", modifiers: [.command, .shift])
        .disabled(!context.authenticated || (!context.hasFrame && context.recordingDuration == nil))
    }

    private func disconnectControl(_ context: Context) -> some View {
        command(context.isDesktop ? "menu.disconnect_home" : "cast.edge.menu_close_standalone",
                icon: "rectangle.portrait.and.arrow.right", context) {
            if let popout = context.popout { model.popoutManager.closeWindow(id: popout.id) }
            else { model.forceDisconnectAndReturnHome() }
        }
        .keyboardShortcut("w", modifiers: [.command, .shift])
    }

    private func command(_ title: String, icon: String, _ context: Context, when enabled: Bool = true,
                         run: @escaping () -> Void) -> some View {
        Button(OpalL10n.text(title), systemImage: icon) {
            guard isCurrent(context), enabled else { return }
            run()
        }
        .disabled(context.ownership == nil || !enabled)
    }

    private func isCurrent(_ context: Context) -> Bool {
        guard let owner = context.ownership else { return false }
        return owner == CastMenuOwnership.current(model: model)
    }

    private func openPhoneFiles(_ context: Context) {
        if context.ownership == nil {
            showWindow(WindowID.fileBrowser)
            return
        }
        guard isCurrent(context), let device = context.fingerprint else { return }
        // Keep other device windows independent. Cast-only USB peers may need the
        // already-authorized legacy aggregate file connection to be selected first.
        if context.isDesktop && model.deviceConnections.existing(device)?.isAuthenticated != true {
            guard model.canSwitchFileDevice else { return }
            model.selectFileDevice(device)
        }
        openWindow(id: "device-files", value: device)
        NSApp.activate(ignoringOtherApps: true)
    }

    private func showWindow(_ id: String) {
        openWindow(id: id)
        NSApp.activate(ignoringOtherApps: true)
    }

    private func toggleMirrorDock() {
        let dock = model.mainCastEdgeDock
        let reducedMotion = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        if dock.isPreview { dock.restore(reduceMotion: reducedMotion); return }
        let aspect = CGFloat(max(model.currentVideoWidth, 1)) / CGFloat(max(model.currentVideoHeight, 1))
        dock.dockNearest(aspect: aspect, reduceMotion: reducedMotion) { model.resizeDebounceTask?.cancel() }
    }

    @ViewBuilder
    private func popoutDisplayControls(_ popout: PopoutAppController, context: Context) -> some View {
        command(popout.isPinnedOnTop ? "popout.unpin_shortcut" : "popout.pin_shortcut",
                icon: popout.isPinnedOnTop ? "pin.fill" : "pin", context, run: popout.togglePinnedOnTop)
        command(popout.castEdgeDock.isPreview ? "cast.edge.preview_restore" : "cast.edge.preview_enter",
                icon: "pip.enter", context, when: context.authenticated && context.hasFrame) {
            let reducedMotion = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
            if popout.castEdgeDock.isPreview { popout.castEdgeDock.restore(reduceMotion: reducedMotion); return }
            let aspect = CGFloat(max(popout.currentVideoWidth, 1)) / CGFloat(max(popout.currentVideoHeight, 1))
            popout.castEdgeDock.dockNearest(aspect: aspect, reduceMotion: reducedMotion,
                                          onWillPreview: popout.cancelCanvasResizeForPreview)
        }
        Menu(OpalL10n.text("popout.opacity_a11y")) {
            ForEach([100, 90, 80, 70, 60, 50, 40], id: \.self) { percent in
                Button {
                    if isCurrent(context) { popout.setWindowOpacity(Double(percent) / 100) }
                } label: {
                    let label = "\(percent)%"
                    if Int((popout.windowOpacity * 100).rounded()) == percent { Label(label, systemImage: "checkmark") }
                    else { Text(label) }
                }
            }
        }
        Menu(OpalL10n.text("popout.menu.preset_help")) {
            PopoutAppearanceMenuItems(controller: popout, allowAction: { isCurrent(context) })
        }
    }
}

private extension NativeCastCommands {
    struct Context {
        let ownership: CastMenuOwnership?
        let isDesktop: Bool
        let popout: PopoutAppController?
        let title: String?
        let fingerprint: String?
        let authenticated: Bool
        let hasFrame: Bool
        let muted: Bool
        let recordingDuration: String?

        @MainActor
        init(ownership: CastMenuOwnership?, model: AppModel) {
            self.ownership = ownership
            isDesktop = ownership?.scope == .desktop
            if case .standalone(let id) = ownership?.scope {
                popout = model.popoutManager.controllers.first { $0.id == id }
            } else { popout = nil }
            title = popout.map { "\($0.appLabel) · \($0.deviceName)" } ?? (isDesktop ? model.activeConnection?.deviceName : nil)
            authenticated = ownership?.authenticated == true
            let rawFingerprint = popout?.authenticatedFingerprint ?? (isDesktop ? model.activeConnection?.fingerprint : nil)
            let normalized = FingerprintUtil.normalize(rawFingerprint ?? "")
            fingerprint = authenticated && !normalized.isEmpty ? normalized : nil
            hasFrame = (popout?.videoMetrics.totalFramesDecoded ?? (isDesktop ? model.videoMetrics.totalFramesDecoded : 0)) > 0
            muted = popout?.isAudioMuted ?? (isDesktop && model.isAudioMuted)
            if let popout, popout.isRecording { recordingDuration = popout.formattedRecordingDuration }
            else if isDesktop && model.isMainWindowRecording { recordingDuration = model.formattedRecordingDuration }
            else { recordingDuration = nil }
        }
    }
}
