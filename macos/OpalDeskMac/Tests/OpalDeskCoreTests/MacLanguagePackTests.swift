import XCTest
@testable import OpalDeskCore

final class MacLanguagePackTests: XCTestCase {
    override func tearDown() {
        MacLanguagePacks.update(priorities: nil, traditionalChinese: false)
        super.tearDown()
    }

    func testSampleVerifiesAndOnlyOverridesApprovedPlainStrings() {
        XCTAssertTrue(MacLanguagePacks.sampleAvailable)
        MacLanguagePacks.update(priorities: ["zh-Hant", "en", "zh-Hans"], traditionalChinese: true)
        XCTAssertEqual(OpalL10n.text("lang.title"), "語言優先順序")
        XCTAssertEqual(OpalL10n.text("menu.quit_opaldesk"), "Quit OpalCast")
        XCTAssertEqual(OpalL10n.text("lang.title", language: .en), "Language")
    }

    func testRemoveSampleWithoutDestroyingConfiguredOrder() {
        let order = ["zh-TW", "fr-FR", "zh-Hans"]
        MacLanguagePacks.update(priorities: order, traditionalChinese: true)
        XCTAssertEqual(OpalL10n.text("lang.title"), "語言優先順序")
        XCTAssertEqual(OpalL10n.text("menu.quit_opaldesk"), "退出 OpalCast")
        MacLanguagePacks.update(priorities: order, traditionalChinese: false)
        XCTAssertEqual(OpalL10n.text("lang.title"), "语言")
        MacLanguagePacks.update(priorities: order, traditionalChinese: true)
        XCTAssertEqual(OpalL10n.text("lang.title"), "語言優先順序")
    }

    func testNormalizedPriorityClampsAndRejectsMalformedTags() {
        XCTAssertEqual(MacLanguagePacks.normalized(["zh-Hant", "zh_hant", "?", "ja", "en", "fr"]),
                       ["zh-Hant", "ja", "en"])
        XCTAssertTrue(MacLanguagePacks.traditional("zh-HK"))
        XCTAssertFalse(MacLanguagePacks.traditional("zh-Hans-HK"))
    }
}
