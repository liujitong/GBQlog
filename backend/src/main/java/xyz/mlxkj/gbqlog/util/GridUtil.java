package xyz.mlxkj.gbqlog.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * 梅登海德网格与经纬度互转。
 */
public final class GridUtil {

    private GridUtil() {
    }

    public static double[] toLatLon(String grid) {
        if (grid == null || grid.length() < 2) {
            return null;
        }
        String g = grid.trim().toUpperCase(Locale.ROOT);
        if (g.length() != 2 && g.length() != 4 && g.length() != 6 && g.length() != 8) {
            return null;
        }
        if (g.charAt(0) < 'A' || g.charAt(0) > 'R' || g.charAt(1) < 'A' || g.charAt(1) > 'R') {
            return null;
        }
        for (int i = 2; i < g.length(); i += 2) {
            char c = g.charAt(i);
            char d = g.charAt(i + 1);
            if (i % 4 == 2) {
                if (c < '0' || c > '9' || d < '0' || d > '9') {
                    return null;
                }
            } else if (c < 'A' || c > 'X' || d < 'A' || d > 'X') {
                return null;
            }
        }
        // 左下角坐标 + 当前精度下的方格尺寸
        double lon = (g.charAt(0) - 'A') * 20.0 - 180.0;
        double lat = (g.charAt(1) - 'A') * 10.0 - 90.0;
        double cellLon = 20.0;
        double cellLat = 10.0;
        if (g.length() >= 4) {
            lon += (g.charAt(2) - '0') * 2.0;
            lat += (g.charAt(3) - '0') * 1.0;
            cellLon = 2.0;
            cellLat = 1.0;
            if (g.length() >= 6) {
                lon += (g.charAt(4) - 'A') * (2.0 / 24);
                lat += (g.charAt(5) - 'A') * (1.0 / 24);
                cellLon = 2.0 / 24;
                cellLat = 1.0 / 24;
                if (g.length() >= 8) {
                    lon += (g.charAt(6) - '0') * (2.0 / 240);
                    lat += (g.charAt(7) - '0') * (1.0 / 240);
                    cellLon = 2.0 / 240;
                    cellLat = 1.0 / 240;
                }
            }
        }
        // 取方格中心：偏移量随精度变化，不能固定为 4 位网格的半格
        return new double[]{lat + cellLat / 2, lon + cellLon / 2};
    }

    public static String fromLatLon(BigDecimal lat, BigDecimal lon) {
        if (lat == null || lon == null) {
            return null;
        }
        double rawLat = lat.doubleValue();
        double rawLon = lon.doubleValue();
        if (rawLat < -90 || rawLat > 90 || rawLon < -180 || rawLon > 180) {
            return null;
        }
        double la = Math.min(rawLat, 89.999999) + 90.0;
        double lo = Math.min(rawLon, 179.999999) + 180.0;
        int lonField = (int) (lo / 20);
        int latField = (int) (la / 10);
        lo -= lonField * 20;
        la -= latField * 10;
        int lonSquare = (int) (lo / 2);
        int latSquare = (int) la;
        lo -= lonSquare * 2;
        la -= latSquare;
        int lonSub = (int) (lo / (2.0 / 24));
        int latSub = (int) (la / (1.0 / 24));
        return "" + (char) ('A' + lonField) + (char) ('A' + latField) + lonSquare + latSquare
                + (char) ('A' + lonSub) + (char) ('A' + latSub);
    }

    public static BigDecimal round(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }
}
