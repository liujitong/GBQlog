package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.util.GeoMath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeoMathTest {

    @Test
    void greatCircleDistanceAndConversions() {
        Double d = GeoMath.distanceKm(0.0, 0.0, 0.0, 1.0);
        assertTrue(d != null && Math.abs(d - 111.195) < 0.5, "0/0→0/1 应约 111.2km: " + d);
        assertEquals(0.0, GeoMath.distanceKm(30.0, 120.0, 30.0, 120.0), 0.001);
        assertNull(GeoMath.distanceKm(null, 1.0, 2.0, 3.0));
        assertNull(GeoMath.distanceKm(91.0, 0.0, 0.0, 0.0));

        Double grid = GeoMath.distanceFromGrid("OL78VR", null, null, "PN47LR", null, null);
        assertTrue(grid != null && grid > 1000, "OL78VR→PN47LR 应超过 1000km: " + grid);
        assertTrue(GeoMath.distanceFromGrid("OL78VR", null, null, "OL78", null, null) != null);
        assertTrue(GeoMath.EQUATOR_KM > 40000 && GeoMath.MOON_KM > 380000);
    }
}
