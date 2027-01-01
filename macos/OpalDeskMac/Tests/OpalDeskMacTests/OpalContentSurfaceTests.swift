import XCTest
import SwiftUI
@testable import OpalDeskMac

final class OpalContentSurfaceTests: XCTestCase {
    func testSettingsReuseTheWorkstationCardGeometry() {
        XCTAssertEqual(OpalRadius.card, 22)
        XCTAssertEqual(OpalRadius.control, 14)
    }
}
