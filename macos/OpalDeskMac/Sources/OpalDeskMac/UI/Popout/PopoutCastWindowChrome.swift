import AppKit

/// With the floating toolbar off, the existing popout receives real macOS window
/// controls and drag space. Parked previews restore their own saved chrome.
@MainActor
enum PopoutCastWindowChrome {
    static func apply(to window: NSWindow, floating: Bool) {
        window.titleVisibility = floating ? .hidden : .visible
        window.titlebarAppearsTransparent = floating
        if floating { window.styleMask.insert(.fullSizeContentView) }
        else { window.styleMask.remove(.fullSizeContentView) }
        for type: NSWindow.ButtonType in [.closeButton, .miniaturizeButton, .zoomButton] {
            window.standardWindowButton(type)?.isHidden = floating
        }
    }
}
