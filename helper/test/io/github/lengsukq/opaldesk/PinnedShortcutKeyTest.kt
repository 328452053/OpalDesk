package io.github.lengsukq.opaldesk

import io.github.lengsukq.opaldesk.bar.BarComponentRegistry
import io.github.lengsukq.opaldesk.protocol.AppProfileKey
import io.github.lengsukq.opaldesk.protocol.CompositorSceneParser
import io.github.lengsukq.opaldesk.ui.AppLauncherSorter
import io.github.lengsukq.opaldesk.ui.UnifiedAppItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PinnedShortcutKeyTest {

    @Test
    fun appProfileKeyRoundTripsShortcutsWithSpecialCharsAndProfiles() {
        val id = "web:https://example.com/a,b#c?k=v&t=快捷方式"
        val primaryKey = AppProfileKey.format("com.example.browser", 0, id)
        assertEquals("com.example.browser" to 0, AppProfileKey.parse(primaryKey))
        assertEquals(id, AppProfileKey.parseShortcutId(primaryKey))
        assertTrue("," !in primaryKey)

        val secondaryKey = AppProfileKey.format("com.example.browser", 999, id)
        assertEquals("com.example.browser" to 999, AppProfileKey.parse(secondaryKey))
        assertEquals(id, AppProfileKey.parseShortcutId(secondaryKey))

        assertEquals("com.example.browser" to 0, AppProfileKey.parse("com.example.browser"))
        assertEquals("", AppProfileKey.parseShortcutId("com.example.browser"))
        assertEquals("", AppProfileKey.parseShortcutId("com.example.browser#s***invalid***"))
    }

    @Test
    fun exactShortcutIdAndProfileAreNeverNormalizedIntoAnotherIdentity() {
        val key = AppProfileKey.format("com.example.browser", 10, " id ")
        assertNotEquals(key, AppProfileKey.format("com.example.browser", 10, "id"))
        assertEquals(" id ", AppProfileKey.parseShortcutId(key))
        val parsed = AppProfileKey.parsePinnedShortcutsJson("""
            [{"pkg":"com.example.browser","id":" id ","userId":10},
             {"pkg":"com.example.browser","id":"id","userId":-1},
             {"pkg":"com.example.browser","id":"id"}]
        """.trimIndent())
        assertEquals(listOf(key), parsed.map { it.appKey })
    }

    @Test
    fun ownLauncherCatalogUsesSameBoundsAsDaemon() {
        assertTrue(AppProfileKey.isSupportedShortcutId(" id "))
        assertTrue(!AppProfileKey.isSupportedShortcutId("bad\n"))
        assertTrue(!AppProfileKey.isSupportedShortcutId("x".repeat(513)))
        assertEquals("a".repeat(120), AppProfileKey.shortcutLabel("a".repeat(200), "fallback"))
        assertEquals("fallback", AppProfileKey.shortcutLabel("\n", "fallback"))
    }

    @Test
    fun parsePinnedShortcutsJsonDeduplicatesAndSkipsInvalidEntries() {
        val json = """
            [
              {"pkg":"com.example.browser","id":"sc-1","label":"Docs","cls":"com.example.Main","userId":0,"profileType":""},
              {"pkg":"com.example.browser","id":"sc-1","label":"Docs Dup","cls":"","userId":0,"profileType":""},
              {"pkg":"com.example.browser","id":"","label":"Missing Id","cls":"","userId":0,"profileType":""},
              {"pkg":"com.example.browser","id":"sc-2","label":"Work Site","cls":"","userId":10,"profileType":"work"}
            ]
        """.trimIndent()
        val parsed = AppProfileKey.parsePinnedShortcutsJson(json)
        assertEquals(2, parsed.size)
        assertEquals("Docs", parsed[0].label)
        assertEquals("com.example.Main", parsed[0].activityClass)
        assertEquals("work", parsed[1].profileType)
        assertNotEquals(parsed[0].appKey, parsed[1].appKey)
    }

    @Test
    fun barComponentRegistryAcceptsValidShortcutDockKeys() {
        val key = AppProfileKey.format("com.example.browser", 10, "shortcut/alpha:1")
        assertEquals(key, BarComponentRegistry.dockAppKey(BarComponentRegistry.dockAppId(key)))
        assertNull(BarComponentRegistry.dockAppKey("app:com.example.browser#sbad!token"))
        assertNull(BarComponentRegistry.dockAppKey("app:com.example.browser#s" + "a".repeat(800)))
    }

    @Test
    fun compositorSceneParserPreservesDistinctShortcutKeys() {
        val sceneJson = """
            {
              "seq": 3, "canvasW": 1920, "canvasH": 1200, "canvasDpi": 240,
              "activeVdCount": 2, "maxVdCount": 6, "softVdBudget": 6, "memoryPressure": 0,
              "windows": [
                {
                  "windowId": 1, "pkg": "com.example.browser", "userId": 0, "cls": "Main", "title": "Browser",
                  "state": "LIVE", "stageParked": false, "stageFrame": false, "multitaskFrame": false,
                  "presentation": "FLOATING", "left": 0, "top": 0, "right": 800, "bottom": 600,
                  "geometryInstanceSlot": 0, "independentTask": false, "contentW": 800, "contentH": 560,
                  "contentDpi": 240, "displayId": 10, "displayUniqueId": "vd:10", "taskId": 101,
                  "taskVerified": true, "zOrder": 1, "focused": false
                },
                {
                  "windowId": 2, "pkg": "com.example.browser", "userId": 0, "cls": "", "title": "Docs",
                  "shortcutId": "sc-docs",
                  "state": "LIVE", "stageParked": false, "stageFrame": false, "multitaskFrame": false,
                  "presentation": "FLOATING", "left": 40, "top": 40, "right": 840, "bottom": 640,
                  "geometryInstanceSlot": 1, "independentTask": false, "contentW": 800, "contentH": 560,
                  "contentDpi": 240, "displayId": 11, "displayUniqueId": "vd:11", "taskId": 102,
                  "taskVerified": true, "zOrder": 2, "focused": true
                }
              ]
            }
        """.trimIndent()
        val scene = CompositorSceneParser.parseAuthoritative(sceneJson, 1920, 1200)
        assertNotNull(scene)
        assertEquals(2, scene!!.windows.size)
        assertNotEquals(scene.windows[0].appKey, scene.windows[1].appKey)
        assertEquals("sc-docs", scene.windows[1].shortcutId)
        assertTrue(scene.windows[1].isPinnedShortcut)
    }

    @Test
    fun launcherSorterMatchesShortcutKeywords() {
        val items = listOf(
            UnifiedAppItem("com.example.browser", "Main", "Browser"),
            UnifiedAppItem("com.example.browser", "", "Docs", shortcutId = "sc-docs"),
        )
        assertEquals(1, AppLauncherSorter.filterAndSort(items, "shortcut", sortByUsage = false, Locale.US).size)
        assertEquals(1, AppLauncherSorter.filterAndSort(items, "快捷方式", sortByUsage = false, Locale.CHINA).size)
        assertEquals(2, AppLauncherSorter.filterAndSort(items, "browser", sortByUsage = false, Locale.US).size)
    }
}
