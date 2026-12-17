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

    @Test fun spreadFitsNearEdgesAndAvoidsControls() {
        for (count in 2..8) {
            val points = vip.ringling.recon.ui.map.spreadTargets(Offset(410f, 0f), count, 48f, 411f, 340f, 72f)
            assertEquals(count, points.size)
            points.forEach { p ->
                check(p.x in 24f..327f && p.y in 96f..288f)
                points.filter { it != p }.forEach { q -> check((p - q).getDistance() >= 48f) }
            }
        }
    }

    @Test fun zoomSeparatesPinsWithoutChainingOrLosingRecords() {
        fun layout(step: Float) = markerGroups(pins.reversed(), 48f) {
            Offset(step * pins.indexOf(it), 0f)
        }.map { group -> group.members.map { it.id } }
        assertEquals(listOf(listOf("a", "b", "c")), layout(0f))
        assertEquals(listOf(listOf("a", "b"), listOf("c")), layout(30f))
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c")), layout(48f))
    }
}
