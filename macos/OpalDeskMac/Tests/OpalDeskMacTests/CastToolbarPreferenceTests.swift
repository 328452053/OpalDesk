import Foundation
import Testing
@testable import OpalDeskMac

@MainActor
struct CastToolbarPreferenceTests {
    @Test func preferenceDefaultsOnAndRemembersBothChoices() throws {
        let name = "CastToolbarPreferenceTests.\(UUID())"
        let defaults = try #require(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let preferences = PreferencesStore(defaults: defaults)
        #expect(preferences.showCastToolbar)
        preferences.showCastToolbar = false
        #expect(!PreferencesStore(defaults: defaults).showCastToolbar)
        preferences.showCastToolbar = true
        #expect(PreferencesStore(defaults: defaults).showCastToolbar)
    }
}
