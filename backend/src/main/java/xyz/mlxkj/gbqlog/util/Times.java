package xyz.mlxkj.gbqlog.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 统一的时间来源。
 *
 * <p>本项目**库里一律存 UTC**，展示层按浏览器时区还原（前端 {@code utcToLocal} 负责）。
 * 所以后端任何"取当前时间"的地方都必须用本类，**禁止直接写 {@code LocalDateTime.now()}** ——
 * 后者取的是 JVM 时区（部署时 {@code TZ=Asia/Shanghai}），写进库是东八区时间，
 * 前端再按 UTC 转一次就变成"+8 再加 8"，审计日志会整体跑到 8 小时之后。</p>
 *
 * <p>数据库侧也要保持同一基准：容器启动参数里 {@code --default-time-zone=+00:00}
 * 保证 {@code NOW()} / {@code CURRENT_TIMESTAMP} 也是 UTC，两边的默认值才不会打架。</p>
 */
public final class Times {

    /** 全项目唯一的时区基准。 */
    public static final ZoneOffset ZONE = ZoneOffset.UTC;

    /** 老版本数据库里存的是北京时间，迁移时按此偏移换算成 UTC。 */
    public static final int LEGACY_OFFSET_HOURS = 8;

    private Times() {
    }

    /** 当前 UTC 时间，用于一切入库字段。 */
    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    /** 当前 UTC 日期。 */
    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** 北京时间 → UTC：老库（hamlogbook）的时间字段都是东八区，直接入库会整体偏 8 小时。 */
    public static LocalDateTime fromLegacy(LocalDateTime beijingTime) {
        return beijingTime == null ? null : beijingTime.minusHours(LEGACY_OFFSET_HOURS);
    }
}
