package xyz.mlxkj.gbqlog.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DXCC 实体的下一级地区（本版只有日本呼号区）。
 *
 * <p>规则放在 {@code dxcc/subdivisions.tsv}，随包发布，改规则需重启；
 * 加载方式与 {@link DxccEntityCodes} 一致（{@code ClassPathResource} + 静态只读表）。</p>
 *
 * <p>为什么日本不能靠 {@code cty.txt}：cty 只到实体级，Japan 的 {@code JA0~JA9}
 * 全在同一行，没有任何「区号 → 地区」的映射。区号只能从呼号本身取：</p>
 *
 * <ol>
 *   <li><b>例外先行</b>：{@code 7K}~{@code 7N} 开头恒为关东（1 区），
 *       否则 {@code 7K4AA} 会被判成关西；</li>
 *   <li>否则取主呼号<b>第 3 位字符</b>作区号（{@code JA1ABC}→1、{@code 7J1ABC}→1、
 *       {@code 8N1ABC}→1）。<b>不能</b>取「呼号里第一个数字」，
 *       否则 {@code 8J1ABC} 会变成北海道、{@code 7J1ABC} 变成东北；</li>
 *   <li>{@code /数字} 后缀覆盖区号（{@code JA1ABC/3} → 关西）；{@code /P}、{@code /QRP}
 *       这类非纯数字后缀忽略；</li>
 *   <li>{@code JD1}（小笠原/南鸟岛）是独立 DXCC 实体，直接判空。</li>
 * </ol>
 */
@Slf4j
public final class DxccSubdivisions {

    private static final String RESOURCE = "dxcc/subdivisions.tsv";

    /** 一个地区的展示值（中文 / 英文）。 */
    public record Region(String zh, String en) {
    }

    /**
     * 一条规则。
     *
     * @param entity    DXCC 编号
     * @param prefixRule true = {@code pre=} 前缀区间规则（优先），false = {@code digit=} 区号规则
     * @param prefixFrom 前缀区间起点（prefixRule 时有效）
     * @param prefixTo   前缀区间终点（prefixRule 时有效）
     * @param digit      区号（digit 规则时为 0~9；pre 规则时为对应区号，本版恒为 1）
     */
    private record Entry(int entity, boolean prefixRule, String prefixFrom, String prefixTo,
                         int digit, Region region) {
    }

    private static final Map<Integer, List<Entry>> BY_ENTITY = new HashMap<>();

    static {
        load();
    }

    private DxccSubdivisions() {
    }

    private static void load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                // 记事本/Excel 存过的文件可能带 BOM，先剥掉再判注释行
                String s = line.replace("\uFEFF", "").trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\t", -1);
                if (f.length < 4) {
                    log.warn("{} 第 {} 行列数不足，已跳过：{}", RESOURCE, lineNo, s);
                    continue;
                }
                try {
                    int entity = Integer.parseInt(f[0].trim());
                    Entry entry = parseEntry(entity, f[1].trim(), f[2].trim(), f[3].trim());
                    if (entry != null) {
                        BY_ENTITY.computeIfAbsent(entity, k -> new ArrayList<>()).add(entry);
                    }
                } catch (RuntimeException e) {
                    log.warn("{} 第 {} 行解析失败，已跳过：{}（{}）", RESOURCE, lineNo, s, e.getMessage());
                }
            }
            log.info("已加载 {} 个 DXCC 实体的下一级地区规则", BY_ENTITY.size());
        } catch (Exception e) {
            // 降级为空表：地区解析不出只是少个展示值，绝不能让启动或 QSO 写入失败
            log.warn("读取 {} 失败，下一级地区将不可用：{}", RESOURCE, e.getMessage());
        }
    }

    private static Entry parseEntry(int entity, String rule, String zh, String en) {
        if (zh.isEmpty() || en.isEmpty() || rule.isEmpty()) {
            return null;
        }
        if (rule.startsWith("pre=")) {
            String range = rule.substring(4);
            int dash = range.indexOf('-');
            if (dash <= 0 || dash == range.length() - 1) {
                throw new IllegalArgumentException("pre 规则格式应为 pre=AA-BB：" + rule);
            }
            String from = range.substring(0, dash).toUpperCase(Locale.ROOT);
            String to = range.substring(dash + 1).toUpperCase(Locale.ROOT);
            // 前缀例外的区号由同实体的 digit 规则决定，这里先记 1（关东），
            // 真正取值时走 pre 命中直接返回 region。
            return new Entry(entity, true, from, to, 1, new Region(zh, en));
        }
        if (rule.startsWith("digit=")) {
            String d = rule.substring(6).trim();
            if (d.length() != 1 || !Character.isDigit(d.charAt(0))) {
                throw new IllegalArgumentException("digit 规则格式应为 digit=0~9：" + rule);
            }
            return new Entry(entity, false, null, null, d.charAt(0) - '0', new Region(zh, en));
        }
        throw new IllegalArgumentException("未知 zone_rule：" + rule);
    }

    /**
     * 按 DXCC 编号 + 呼号解析下一级地区。
     *
     * @param dxccCode DXCC 编号（如 Japan=339）
     * @param callsign 原始呼号（可带 {@code /P}、{@code /3} 后缀）
     * @return 地区；该实体无规则、呼号判不出、或 {@code JD1} 时返回 {@code null}
     */
    public static Region resolve(Integer dxccCode, String callsign) {
        if (dxccCode == null || callsign == null || callsign.isBlank()) {
            return null;
        }
        List<Entry> entries = BY_ENTITY.get(dxccCode);
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        String call = callsign.trim().toUpperCase(Locale.ROOT);
        String[] parts = call.split("/");
        String base = baseOf(parts);
        if (base.length() < 3) {
            return null;
        }
        // 小笠原是独立实体，这里再挡一次，防止调用方传错编号
        if (base.startsWith("JD1")) {
            return null;
        }
        Region assigned = null;
        // 例外先行：7K~7N 不论数字恒属关东
        String two = base.length() >= 2 ? base.substring(0, 2) : base;
        for (Entry e : entries) {
            if (e.prefixRule() && two.compareTo(e.prefixFrom()) >= 0 && two.compareTo(e.prefixTo()) <= 0) {
                assigned = e.region();
                break;
            }
        }
        if (assigned == null) {
            char third = base.charAt(2);
            if (Character.isDigit(third)) {
                assigned = byDigit(entries, third - '0');
            }
        }
        // /数字 后缀覆盖区号（操作地优先）
        int portable = portableDistrict(parts, base);
        if (portable >= 0) {
            assigned = byDigit(entries, portable);
        }
        return assigned;
    }

    private static Region byDigit(List<Entry> entries, int digit) {
        for (Entry e : entries) {
            if (!e.prefixRule() && e.digit() == digit) {
                return e.region();
            }
        }
        return null;
    }

    /** 主呼号段：优先取「含数字」的那一段（{@code JA1ABC/3} → {@code JA1ABC}）。 */
    private static String baseOf(String[] parts) {
        for (String p : parts) {
            if (p.length() >= 3 && p.matches(".*\\d.*")) {
                return p;
            }
        }
        return parts.length == 0 ? "" : parts[0];
    }

    /** {@code /} 分段里长度为 1 的纯数字段（{@code /3}），多个取最后一个；没有则返回 -1。 */
    private static int portableDistrict(String[] parts, String base) {
        for (int i = parts.length - 1; i >= 1; i--) {
            String seg = parts[i];
            if (seg.equals(base)) {
                continue;
            }
            if (seg.length() == 1 && Character.isDigit(seg.charAt(0))) {
                return seg.charAt(0) - '0';
            }
        }
        return -1;
    }

    /** 已加载的实体数，供测试核对。 */
    public static int size() {
        return BY_ENTITY.size();
    }
}
