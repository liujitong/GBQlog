package xyz.mlxkj.gbqlog.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 大圆距离（Haversine）与常见距离换算。 */
public final class GeoMath {

    public static final double EARTH_RADIUS_KM = 6371.0088;
    public static final double EQUATOR_KM = 40075.017;
    public static final double MOON_KM = 384400.0;
    public static final double LIGHT_KM_PER_SECOND = 299792.458;

    private GeoMath() {
    }

    /** 返回 km；任何一边缺失返回 null。 */
    public static Double distanceKm(Double lat1, Double lon1, Double lat2, Double lon2) {
        if (lat1 == null || lon1 == null || lat2 == null || lon2 == null) return null;
        if (lat1 < -90 || lat1 > 90 || lat2 < -90 || lat2 > 90 || lon1 < -180 || lon1 > 180 || lon2 < -180 || lon2 > 180) {
            return null;
        }
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    public static Double distanceFromGrid(String myGrid, Double myLat, Double myLon,
                                          String peerGrid, Double peerLat, Double peerLon) {
        double[] a = myGrid != null && !myGrid.isBlank() ? GridUtil.toLatLon(myGrid)
                : (myLat != null && myLon != null ? new double[]{myLat, myLon} : null);
        double[] b = peerGrid != null && !peerGrid.isBlank() ? GridUtil.toLatLon(peerGrid)
                : (peerLat != null && peerLon != null ? new double[]{peerLat, peerLon} : null);
        if (a == null || b == null) return null;
        return distanceKm(a[0], a[1], b[0], b[1]);
    }

    public static double round(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }
}
