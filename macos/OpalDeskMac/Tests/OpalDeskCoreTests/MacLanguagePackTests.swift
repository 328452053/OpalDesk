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
        XCTAssertEqual(MacLanguagePacks.priorityCount(3), "已選擇 3 種語言")
        XCTAssertEqual(OpalL10n.text("menu.quit_opaldesk"), "Quit OpalCast")
        XCTAssertEqual(OpalL10n.text("lang.title", language: .en), "Language")
    }

    func testRemoveSampleWithoutDestroyingConfiguredOrder() {
        let order = ["zh-TW", "fr-FR", "zh-Hans"]
        MacLanguagePacks.update(priorities: order, traditionalChinese: true)
        XCTAssertEqual(OpalL10n.text("lang.title"), "語言優先順序")
        XCTAssertEqual(MacLanguagePacks.priorityCount(3), "已選擇 3 種語言")
        XCTAssertEqual(OpalL10n.text("menu.quit_opaldesk"), "退出 OpalCast")
        MacLanguagePacks.update(priorities: order, traditionalChinese: false)
        XCTAssertEqual(OpalL10n.text("lang.title"), "语言")
        MacLanguagePacks.update(priorities: order, traditionalChinese: true)
        XCTAssertEqual(OpalL10n.text("lang.title"), "語言優先順序")
        XCTAssertEqual(MacLanguagePacks.priorityCount(3), "已選擇 3 種語言")
    }

    func testRejectsUnconfiguredImportAndUnsafePlaceholders() {
        XCTAssertFalse(MacLanguagePacks.acceptsReviewedImports)
        XCTAssertNil(MacLanguagePacks.inspectReviewed(Data()))
        XCTAssertFalse(MacLanguageMessage.plain("Unknown {wrong}").isValid(names: ["count"]))
        XCTAssertFalse(MacLanguageMessage.plain("%@").isValid(names: []))
        XCTAssertFalse(MacLanguageMessage.plural(selector: "count", forms: ["one": "{count}"])
            .isValid(names: ["count"]))
        let plural = MacLanguageMessage.plural(selector: "count", forms: ["one": "{count} item", "other": "{count} items"])
        XCTAssertEqual(plural.render(locale: "en", count: 1), "1 item")
        XCTAssertEqual(plural.render(locale: "en", count: 2), "2 items")
    }

    func testNormalizedPriorityClampsAndRejectsMalformedTags() {
        XCTAssertEqual(MacLanguagePacks.normalized(["zh-Hant", "zh_hant", "?", "ja", "en", "fr"]),
                       ["zh-Hant", "ja", "en"])
        XCTAssertTrue(MacLanguagePacks.traditional("zh-HK"))
        XCTAssertFalse(MacLanguagePacks.traditional("zh-Hans-HK"))
    }
}
