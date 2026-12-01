package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 时间基准的回归测试。
 *
 * <p>这套系统约定「库里存 UTC，前端按浏览器时区展示」。若后端用
 * {@code LocalDateTime.now()}（JVM 时区 = 东八区）取时间入库，前端会再加 8 小时，
 * 审计日志、迁移记录、QSO 创建时间会整体跑到未来 8 小时 —— 这不是显示问题，
 * 而是取证意义上的错误。本测试锁死 {@link Times#now()} 的行为，
 * 防止以后有人"顺手"改回 {@code LocalDateTime.now()}。</p>
 */
class TimesTest {

    @Test
    @DisplayName("now() 恒为 UTC，不受 JVM 默认时区影响")
    void nowIsUtcEvenIfJvmIsNot() {
        TimeZone original = TimeZone.getDefault();
        try {
            // 模拟生产容器：TZ=Asia/Shanghai，JVM 默认时区是东八区
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));

            LocalDateTime expectedUtc = LocalDateTime.now(ZoneOffset.UTC);
            LocalDateTime actual = Times.now();

            long driftSeconds = Math.abs(Duration.between(expectedUtc, actual).toSeconds());
            assertTrue(driftSeconds <= 3,
                    "Times.now() 应等于 UTC 当前时间，实际偏差 " + driftSeconds + " 秒：" + actual);

            // 同一时刻的本地时间应比 UTC 快约 8 小时
            LocalDateTime localNow = LocalDateTime.now();
            long hours = Duration.between(actual, localNow).toHours();
            assertTrue(Math.abs(hours - Times.LEGACY_OFFSET_HOURS) <= 1,
                    "东八区本地时间应比 UTC 快 8 小时，实际差 " + hours + " 小时");
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("老库北京时间按 -8h 换算成 UTC")
    void fromLegacyShiftsMinusEightHours() {
        LocalDateTime beijing = LocalDateTime.of(2026, 10, 18, 17, 49, 0);
        assertEquals(LocalDateTime.of(2026, 10, 18, 9, 49, 0), Times.fromLegacy(beijing));
        assertEquals(null, Times.fromLegacy(null));
    }

    @Test
    @DisplayName("today() 取的是 UTC 日期，跨零点时不会提前一天")
    void todayIsUtcDate() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            assertEquals(java.time.LocalDate.now(ZoneOffset.UTC), Times.today());
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
