package vip.ringling.recon.data

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import vip.ringling.recon.domain.GeoPoint
import vip.ringling.recon.domain.Severity
import vip.ringling.recon.ui.map.MapPin
import vip.ringling.recon.ui.map.markerGroups

class RegistryMarkersTest {
    private val pins = listOf("a", "b", "c").map { MapPin(it, GeoPoint(0.0, 0.0), Severity.INFO, it) }

    @Test fun zoomSeparatesPinsWithoutChainingOrLosingRecords() {
        fun layout(step: Float) = markerGroups(pins.reversed(), 48f) {
            Offset(step * pins.indexOf(it), 0f)
        }.map { group -> group.members.map { it.id } }
        assertEquals(listOf(listOf("a", "b", "c")), layout(0f))
        assertEquals(listOf(listOf("a", "b"), listOf("c")), layout(30f))
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c")), layout(48f))
    }
}
