package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HostContentShapesTest {
    @Test
    fun consoleGroupsShareTheHomeCardGeometry() {
        assertEquals(RoundedCornerShape(22.dp), HostContentShapes.card)
        assertEquals(RoundedCornerShape(16.dp), HostContentShapes.inset)
    }
}
