package io.github.lengsukq.opalcast.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class OpalCastSurfaceGeometryTest {
    @Test
    fun contentGroupsUseTheWorkstationRadiusScale() {
        assertEquals(22, OpalCastSurfaceGeometry.CONTENT_CARD_RADIUS_DP)
        assertEquals(16, OpalCastSurfaceGeometry.INSET_GROUP_RADIUS_DP)
    }
}
