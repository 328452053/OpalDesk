import XCTest
import SwiftUI
import AppKit
@testable import OpalDeskMac

final class CastSettingSearchTests: XCTestCase {
    func testBitratePreservesCustomValues() {
        let steps = CastBitrateSteps(17500)
        XCTAssertEqual(steps.options, [0, 8000, 16000, 17500, 24000, 36000, 50000, 80000, 100000])
        XCTAssertEqual(CastBitrateSteps(0).options, CastBitrateSteps(24000).options)
        XCTAssertEqual(CastBitrateSteps.label(80000), "80 Mbps")
    }

    @MainActor func testGroupedSettingsCanStackTheEditorInNarrowWindows() {
        _ = NSApplication.shared
        func height(width: CGFloat) -> CGFloat {
            let group = OpalSettingsGroup(title: "Video") {
                OpalSettingsRow(title: "Video bitrate", subtitle: "Balance clarity and network usage", icon: "waveform") {
                    CastBitrateSlider(value: 17500, commit: { _ in XCTFail("Layout must not change preferences") })
                }
            }.frame(width: width)
            let host = NSHostingView(rootView: group)
            host.layoutSubtreeIfNeeded()
            return host.fittingSize.height
        }
        XCTAssertGreaterThan(height(width: 340), height(width: 620))
    }

    func testFrameRateDoesNotReturnEveryDisplaySetting() {
        XCTAssertEqual(CastSetting.results(for: "帧率"), [.fps])
        XCTAssertEqual(CastSetting.results(for: " FPS  "), [.fps])
    }

    func testOtherControlsAreActuallyIndexed() {
        XCTAssertEqual(CastSetting.results(for: "floating toolbar"), [.toolbar])
        XCTAssertEqual(CastSetting.results(for: "配对"), [.trust])
        XCTAssertTrue(CastSetting.results(for: "not-a-real-setting").isEmpty)
    }
}
