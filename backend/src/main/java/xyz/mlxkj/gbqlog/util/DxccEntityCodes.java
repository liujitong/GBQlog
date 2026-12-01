package xyz.mlxkj.gbqlog.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DXCC 实体名 → ARRL DXCC 编号。
 *
 * <p><b>为什么需要这张表</b>：{@code cty.dat} 只给实体名、CQ/ITU 分区和坐标，
 * <b>不含</b> DXCC 编号；而 ADIF 的 {@code <DXCC>} 字段、LoTW 上传、Wavelog 的
 * {@code dxcc_id} 用的都是 ARRL 的编号（Japan=339、China=318…）。没有这张表，
 * 除中国相关实体外全都填不出编号，ADIF 导出会缺 {@code DXCC}、第三方查询返回 -1。</p>
 *
 * <p>数据来自 ARRL 官方 DXCC 列表，<b>按 {@code cty.dat} 的实体名建键</b>
 * （两边命名并不完全一致：ARRL 叫 {@code Sicily}、{@code Shetland Islands}，
 * 它们是 Italy 248 / Scotland 279 的分区变体，cty.dat 单独成行）。
 * 资源文件是 {@code dxcc/entity-codes.csv}，346 个实体。</p>
 *
 * <p>只读、无状态；查不到返回 {@code null}，调用方自己决定退化策略
 * （{@code dxcc_id} 给 -1、ADIF 不写该字段）。</p>
 */
@Slf4j
public final class DxccEntityCodes {

    private static final String RESOURCE = "dxcc/entity-codes.csv";

    /** 归一化实体名 → 编号。用 HashMap 而非 unmodifiable，加载后不再写。 */
    private static final Map<String, Integer> CODES = new HashMap<>();

    /** 少数常用别名，覆盖历史数据里出现过的旧写法。 */
    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("united states of america", "united states"),
            Map.entry("russian federation", "european russia"),
            Map.entry("macau", "macao"),
            Map.entry("中国", "china"),
            Map.entry("中国台湾", "taiwan"),
            Map.entry("中国香港", "hong kong"),
            Map.entry("中国澳门", "macao"),
            // 南海诸岛用中文正名（cty.dat 里是外文写法）
            Map.entry("南沙群岛", "spratly islands"),
            Map.entry("黄岩岛", "scarborough reef"),
            Map.entry("东沙群岛", "pratas island"));

    static {
        load();
    }

    private DxccEntityCodes() {
    }

    private static void load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#") || s.startsWith("entity,")) {
                    continue;
                }
                int comma = s.lastIndexOf(',');
                if (comma <= 0) {
                    continue;
                }
                try {
                    CODES.put(normalize(s.substring(0, comma)), Integer.parseInt(s.substring(comma + 1).trim()));
                } catch (NumberFormatException e) {
                    log.debug("跳过无法解析的 DXCC 编号行：{}", s);
                }
            }
            log.info("已加载 {} 个 DXCC 实体编号", CODES.size());
        } catch (Exception e) {
            log.warn("读取 {} 失败，DXCC 编号将不可用：{}", RESOURCE, e.getMessage());
        }
    }

    /** 实体名归一：小写、去多余空白、统一 {@code &} 写法。键是 cty.dat 的写法。 */
    private static String normalize(String entity) {
        return entity.trim().toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replaceAll("\\s+", " ");
    }

    /**
     * 实体名 → DXCC 编号。
     *
     * @param entity DXCC 实体名，如 {@code Japan}、{@code 中国台湾}
     * @return 编号；未知实体返回 {@code null}
     */
    public static Integer of(String entity) {
        if (entity == null || entity.isBlank()) {
            return null;
        }
        String key = normalize(entity);
        Integer code = CODES.get(key);
        if (code != null) {
            return code;
        }
        String alias = ALIASES.get(key);
        return alias == null ? null : CODES.get(alias);
    }

    /** 已加载的实体数，供测试与管理页核对。 */
    public static int size() {
        return CODES.size();
    }
}
