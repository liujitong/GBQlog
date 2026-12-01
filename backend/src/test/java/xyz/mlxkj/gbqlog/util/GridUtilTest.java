package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 梅登海德网格换算的边界值与往返一致性。
 */
class GridUtilTest {

    private static final double EPS = 0.02;

    @Test
    @DisplayName("4 位网格转换为网格中心经纬度")
    void fourCharGrid() {
        // PM95 = 东京一带，中心约 35.5N / 139.0E
        double[] tokyo = GridUtil.toLatLon("PM95");
        assertEquals(35.5, tokyo[0], EPS);
        assertEquals(139.0, tokyo[1], EPS);

        // OL78 = 示例城市一带（BG2ABC/5 常用网格前缀）：覆盖 114~116E / 28~29N
        double[] nanchang = GridUtil.toLatLon("OL78");
        assertTrue(nanchang[0] > 28 && nanchang[0] <= 29, "纬度应在 28~29 之间");
        assertTrue(nanchang[1] >= 114 && nanchang[1] < 116, "经度应在 114~116 之间");
    }

    @Test
    @DisplayName("6 位网格细分到更小方格")
    void sixCharGrid() {
        double[] g = GridUtil.toLatLon("OL78VR");
        double[] coarse = GridUtil.toLatLon("OL78");
        assertTrue(Math.abs(g[0] - coarse[0]) < 1.0);
        assertTrue(Math.abs(g[1] - coarse[1]) < 2.0);
    }

    @Test
    @DisplayName("非法输入返回 null")
    void invalidInput() {
        assertNull(GridUtil.toLatLon(null));
        assertNull(GridUtil.toLatLon("A"));
        assertNull(GridUtil.fromLatLon(null, BigDecimal.ONE));
    }

    @Test
    @DisplayName("经纬度转网格可再转回，误差不超过一个 6 位网格")
    void roundTrip() {
        BigDecimal lat = new BigDecimal("29.208333");
        BigDecimal lon = new BigDecimal("116.750000");
        String grid = GridUtil.fromLatLon(lat, lon);
        assertEquals(6, grid.length());
        assertTrue(grid.startsWith("OL"), "示例城市应落在 OL 场：" + grid);

        // 6 位网格方格为 2/24° × 1/24°，取中心后往返误差不超过半格
        double[] back = GridUtil.toLatLon(grid);
        assertEquals(lat.doubleValue(), back[0], 0.03);
        assertEquals(lon.doubleValue(), back[1], 0.05);

        // 二次往返应稳定在同一网格（不漂移）
        String again = GridUtil.fromLatLon(
                BigDecimal.valueOf(back[0]), BigDecimal.valueOf(back[1]));
        assertEquals(grid, again, "网格二次往返应一致");
    }
}
