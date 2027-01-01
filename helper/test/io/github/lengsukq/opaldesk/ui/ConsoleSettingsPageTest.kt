package io.github.lengsukq.opaldesk.ui

import io.github.lengsukq.opaldesk.settings.DexSettingsSearchIndex
import io.github.lengsukq.opaldesk.settings.SettingId
import org.junit.Assert.*
import org.junit.Test

class ConsoleSettingsPageTest {
    @Test fun displayLinksResolveToAUniqueDetailOrTheQuickControls() {
        val sections = ConsoleSectionKeys.ALL_KEYS.filter { it.startsWith("tab1_") }
        val routed = DisplayPage.entries.flatMap { it.anchors.toList() } + ConsoleSectionKeys.FPS_DPI
        assertEquals(sections.sorted(), routed.sorted())
        assertEquals(DisplayPage.INPUT, DisplayPage.forSection(ConsoleSectionKeys.DEX_IME))
        assertEquals(DisplayPage.CAST, DisplayPage.forSection(ConsoleSectionKeys.CAST_CONTROLS))
        assertNull(DisplayPage.forSection(ConsoleSectionKeys.FPS_DPI))
        assertTrue(DexSettingsSearchIndex.search("一键息屏").contains(SettingId.DOCK_SCREEN_OFF))
    }

    @Test fun everySettingsAnchorHasOneDestination() {
        val anchors = ConsoleSectionKeys.ALL_KEYS.filter { it.startsWith("tab2_") }
        val routed = ConsoleSettingsPage.entries.flatMap { it.sections.toList() }
        assertEquals(anchors.sorted(), routed.sorted())
        assertEquals(ConsoleSettingsPage.DESKTOP, ConsoleSettingsPage.forSection(ConsoleSectionKeys.SLOTS_AUTO_LAYOUT))
        assertNull(ConsoleSettingsPage.forSection(ConsoleSectionKeys.DEX_IME))
    }

    @Test fun translatedResultsRetainDeepLinks() {
        val items = io.github.lengsukq.opaldesk.search.ConsoleSearchCatalog.buildSectionItems()
        for (item in items.filter { it.tabIndex == 2 }) {
            val translated = item.withSettingsDestination(false)
            assertEquals(item.sectionKey, translated.sectionKey)
            assertTrue(translated.subtitle.startsWith("Settings › "))
            assertTrue(item.title in translated.keywords)
        }
    }

    @Test fun displaySearchSupportsBothLanguages() {
        for (query in listOf("清晰度", "画质", "resolution", "DPI fps")) {
            assertTrue(query, SettingId.DISPLAY in DexSettingsSearchIndex.search(query, true))
        }
    }
}
