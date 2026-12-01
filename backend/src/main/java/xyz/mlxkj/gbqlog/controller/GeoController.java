package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.util.GridUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 网格 / 经纬度互转（登录后可用；前端输入框与导入工具复用同一套算法）。
 */
@RestController
@RequestMapping("/api/geo")
@RequiredArgsConstructor
public class GeoController {

    /**
     * 二选一：
     * <ul>
     *   <li>{@code ?grid=OL78VR} → 返回网格中心经纬度；</li>
     *   <li>{@code ?lat=28.7&lon=115.8} → 返回 6 位网格与该格中心。</li>
     * </ul>
     */
    @GetMapping("/convert")
    public ApiResponse<Map<String, Object>> convert(@RequestParam(required = false) String grid,
                                                    @RequestParam(required = false) BigDecimal lat,
                                                    @RequestParam(required = false) BigDecimal lon) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (grid != null && !grid.isBlank()) {
            double[] ll = GridUtil.toLatLon(grid);
            if (ll == null) {
                throw new BizException(400, "网格格式不正确，应为 AA00 或 AA00aa（如 OL78VR）");
            }
            out.put("grid", grid.trim().toUpperCase(Locale.ROOT));
            out.put("lat", round(ll[0]));
            out.put("lon", round(ll[1]));
            return ApiResponse.ok(out);
        }
        if (lat == null || lon == null) {
            throw new BizException(400, "请提供 grid，或同时提供 lat 与 lon");
        }
        String g = GridUtil.fromLatLon(lat, lon);
        if (g == null) {
            throw new BizException(400, "经纬度超出范围：纬度 -90~90、经度 -180~180");
        }
        double[] center = GridUtil.toLatLon(g);
        out.put("grid", g);
        out.put("lat", round(center[0]));
        out.put("lon", round(center[1]));
        return ApiResponse.ok(out);
    }

    private static BigDecimal round(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }
}