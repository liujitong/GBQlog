package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.domain.entity.DxccPrefix;
import xyz.mlxkj.gbqlog.mapper.DxccPrefixMapper;
import xyz.mlxkj.gbqlog.util.ChinaProvinces;
import xyz.mlxkj.gbqlog.util.DxccEntityCodes;
import xyz.mlxkj.gbqlog.util.Flags;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 呼号 → DXCC 实体解析。
 *
 * <p>数据来源是 AD1C 维护的 <b>cty.dat</b>（官方格式，
 * <a href="https://www.country-files.com/cty/cty.dat">country-files.com</a>），
 * 首次启动用内置的 {@code cty.txt} 兜底，之后由 {@link DxccUpdateService} 定期自动更新。
 * 匹配策略是「精确呼号例外优先 → 最长前缀匹配 → 回退第一段」。</p>
 *
 * <p><b>中国口径</b>：按 ARRL DXCC 规则，中国大陆全境是 <b>China（318）</b> 一个实体，
 * 不会因为呼号来自江西就变成「JiangXi China」——那种按省拆开的写法只存在于国内魔改版
 * cty 文件里，会让 DXCC 计数虚高。省份由 {@link ChinaProvinces} 按官方分区表另行判定，
 * 写入 {@code qso.state}，不参与实体计数。港澳台是各自独立的 DXCC 实体
 * （Hong Kong 321 / Macao 152 / Taiwan 386），名称统一为「中国香港 / 中国澳门 / 中国台湾」；
 * 旗帜上台湾地区用五星红旗，港澳用各自区旗（HK / MO），南海诸岛（南沙群岛 / 黄岩岛 /
 * 东沙群岛）用五星红旗的中文正名。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DxccService {

    /** cty.dat 头行：实体名: CQ: ITU: 洲: 纬度: 经度(西经为正): 时差: 主前缀: */
    private static final Pattern HEADER = Pattern.compile(
            "^\\*?(.*?):\\s*(-?\\d+):\\s*(-?\\d+):\\s*([A-Z]{2}):\\s*(-?[\\d.]+):\\s*(-?[\\d.]+):\\s*(-?[\\d.]+):\\s*"
                    // 主前缀不全是「大写」，还有三种写法：*4U1V（带星号）、
                    // 3D2/c、3Y/b、JD/o（小写表示"带 /x 后缀的呼号"）。
                    // 只认大写会把这类实体整行漏掉，它的别名行还会挂到上一个实体上。
                    + "(\\*?[A-Za-z0-9/]+):?\\s*$");

    /** 别名上的临时覆盖标记：(#) [##] {aa} ~#~，解析前先剥掉。 */
    private static final Pattern OVERRIDE = Pattern.compile(
            "\\([^)]*\\)|\\[[^\\]]*]|\\{[^}]*}|~[^~]*~");

    /**
     * 这三个是真正独立的 DXCC 实体，虽然名字里带 China，不能被归一掉。
     *
     * <p>中英文两种写法都要认：{@code canonicalEntity} 之后是中文正名，但从
     * cty.dat 直接读出来的实体名仍是 AD1C 的英文写法（{@code Spratly Is} 等），
     * 少一半就会出现该填编号却填不出来的情况。</p>
     */
    private static final Map<String, Integer> SPECIAL_CODES = Map.ofEntries(
            Map.entry("南沙群岛", 247), Map.entry("Spratly Is", 247), Map.entry("Spratly Islands", 247),
            Map.entry("黄岩岛", 506), Map.entry("Scarborough Reef", 506),
            Map.entry("东沙群岛", 505), Map.entry("Pratas I", 505), Map.entry("Pratas Island", 505));

    /** 大陆 / 港澳台的 DXCC 实体编号。 */
    public static final Map<String, Integer> CHINA_CODES = Map.of(
            "China", 318,
            "中国台湾", 386,
            "中国香港", 321,
            "中国澳门", 152);

    private final DxccPrefixMapper dxccPrefixMapper;
    private final xyz.mlxkj.gbqlog.util.DxccNames dxccNames;
    private final Map<String, DxccPrefix> prefixIndex = new ConcurrentHashMap<>();
    private final Map<String, DxccPrefix> exactIndex = new ConcurrentHashMap<>();
    private final Map<String, DxccInfo> cache = new ConcurrentHashMap<>();

    /**
     * 解析结果。
     *
     * @param entity   DXCC 实体名（已归一，如 {@code China}、{@code 中国台湾}）
     * @param code     DXCC 实体编号（ARRL 编号，未知实体为 null）
     * @param province 省级行政区（仅中国相关呼号有值，如 {@code 江西省}）
     * @param flag     国旗 emoji
     */
    public record DxccInfo(String entity, Integer cqZone, Integer ituZone, String continent,
                           BigDecimal latitude, BigDecimal longitude, String matchedPrefix,
                           Integer code, String province, String flag) {
        public static DxccInfo unknown() {
            return new DxccInfo("Unknown", null, null, null, null, null, null, null, null, Flags.UNKNOWN);
        }
    }

    // ------------------------------------------------------------------
    // 装载
    // ------------------------------------------------------------------

    /**
     * 装载前缀表：<b>缺则补、多则不删</b>，可重复执行。
     *
     * <p>旧实现只在"表为空"时才导入内置 cty.txt，于是历史上被截断成 7000 多条的表
     * 永远补不回来 —— 长前缀缺失会退化匹配到更短前缀（缺 {@code VP2E} 就落到 {@code VP2}），
     * 把呼号判到错误实体。这里改成按内置文件逐条比对、只插缺失的：既不覆盖人工修正过的行，
     * 也不会删掉表里多出来的前缀（删除留给显式的"在线更新/整体替换"路径）。</p>
     */
    public synchronized void reload() {
        int added = ensureBundledPrefixes();
        if (added > 0) {
            log.info("已从内置 cty.txt 补全 {} 条呼号前缀", added);
        }
        backfillCodes();
        rebuildIndex();
    }

    /**
     * 把内置 cty.txt 里缺失的前缀补进库。
     *
     * @return 实际新增条数；已经有则返回 0（幂等）
     */
    private int ensureBundledPrefixes() {
        List<DxccPrefix> expected;
        try (InputStream in = new ClassPathResource("cty.txt").getInputStream()) {
            expected = parse(in);
        } catch (Exception e) {
            log.error("读取内置 cty.txt 失败，跳过前缀补齐", e);
            return 0;
        }
        if (expected.isEmpty()) {
            return 0;
        }
        // 只取前缀列：几万条也只搬一列字符串，比整表实体省内存
        Set<String> existing = new HashSet<>();
        for (DxccPrefix p : dxccPrefixMapper.selectList(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<DxccPrefix>lambdaQuery()
                        .select(DxccPrefix::getPrefix))) {
            if (p.getPrefix() != null) {
                existing.add(p.getPrefix().toUpperCase(Locale.ROOT));
            }
        }
        int inserted = 0;
        for (DxccPrefix row : expected) {
            if (existing.contains(row.getPrefix().toUpperCase(Locale.ROOT))) {
                continue;
            }
            try {
                dxccPrefixMapper.insert(row);
                inserted++;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 并发/重复执行时的兜底：prefix 有唯一索引，撞了就当下一条
                log.debug("跳过重复前缀 {}（{}）", row.getPrefix(), row.getEntityName());
            }
        }
        return inserted;
    }

    /**
     * 给历史行补 DXCC 编号。
     *
     * <p>早期版本只认得中国相关实体的编号（{@code codeOf} 里只有几张特例表），
     * 其余行的 {@code dxcc_code} 全是 NULL，导致 ADIF 导出缺 {@code <DXCC>}、
     * Wavelog 兼容接口的 {@code dxcc_id} 返回 -1。这里在装载时补一次，
     * 幂等且只在有空值时执行，正常启动不产生写操作。</p>
     */
    private void backfillCodes() {
        List<DxccPrefix> missing = dxccPrefixMapper.selectList(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<DxccPrefix>lambdaQuery()
                        .isNull(DxccPrefix::getDxccCode));
        if (missing.isEmpty()) {
            return;
        }
        // 按实体名分组后再更新：一个实体可能对应上万条前缀（如中国、美国），
        // 逐行 updateById 会让启动多花二十几秒，按实体名一条 UPDATE 就够
        java.util.Map<String, Integer> byEntity = new java.util.LinkedHashMap<>();
        for (DxccPrefix p : missing) {
            Integer code = codeOf(p.getEntityName());
            if (code != null) {
                byEntity.put(p.getEntityName(), code);
            }
        }
        int fixed = 0;
        for (java.util.Map.Entry<String, Integer> e : byEntity.entrySet()) {
            fixed += dxccPrefixMapper.update(null,
                    com.baomidou.mybatisplus.core.toolkit.Wrappers.<DxccPrefix>lambdaUpdate()
                            .set(DxccPrefix::getDxccCode, e.getValue())
                            .eq(DxccPrefix::getEntityName, e.getKey())
                            .isNull(DxccPrefix::getDxccCode));
        }
        if (fixed > 0) {
            cache.clear();
            log.info("已为 {} 条呼号前缀补上 DXCC 编号", fixed);
        }
    }

    /** 解析内置 cty.txt 并写库（首次启动用）。 */
    @Transactional
    public int importBundled() {
        try (InputStream in = new ClassPathResource("cty.txt").getInputStream()) {
            return importCty(in);
        } catch (Exception e) {
            log.error("读取内置 cty.txt 失败", e);
            return 0;
        }
    }

    /**
     * 解析任意 cty.dat / cty.txt 内容并<b>整体替换</b>前缀表。
     *
     * <p>用整体替换而不是增量合并：cty.dat 每次更新都可能删掉或改动前缀，
     * 增量合并会留下幽灵前缀，让已经注销的呼号继续匹配到老实体。</p>
     *
     * @return 实际写入的前缀条数
     */
    @Transactional
    public synchronized int importCty(InputStream in) throws Exception {
        List<DxccPrefix> rows = parse(in);
        if (rows.isEmpty()) {
            throw new IllegalStateException("cty 文件为空或格式不匹配");
        }
        dxccPrefixMapper.delete(null);
        int written = 0;
        for (DxccPrefix row : rows) {
            try {
                dxccPrefixMapper.insert(row);
                written++;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 前缀表有唯一索引；将来 cty.dat 若再出现同前缀多实体，跳过而不是让整批失败
                log.debug("跳过重复前缀 {}（{}）", row.getPrefix(), row.getEntityName());
            }
        }
        rebuildIndex();
        return written;
    }

    /** 纯解析，不落库，便于测试与预览。 */
    public List<DxccPrefix> parse(InputStream in) throws Exception {
        // 按「前缀」去重而不是按「前缀 + 是否精确」：dxcc_prefix.prefix 上有唯一索引，
        // cty.dat 里同一个串既可能作为普通前缀出现（EF6），又可能带 = 作为精确匹配出现，
        // 两种都插就会撞唯一约束，整批导入直接中断。
        Map<String, DxccPrefix> byPrefix = new java.util.LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            DxccPrefix current = null;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                Matcher m = HEADER.matcher(line);
                if (m.matches()) {
                    current = new DxccPrefix();
                    String entity = canonicalEntity(m.group(1).trim());
                    current.setEntityName(entity);
                    current.setCqZone(Integer.parseInt(m.group(2)));
                    current.setItuZone(Integer.parseInt(m.group(3)));
                    current.setContinent(m.group(4));
                    current.setLatitude(new BigDecimal(m.group(5)));
                    // cty.dat 的经度是「西经为正」（美国 +91.67、日本 -138.38），
                    // 换算成常规「东经为正」必须取负，否则地图东西半球镜像。
                    current.setLongitude(new BigDecimal(m.group(6)).negate());
                    current.setUtcOffset(new BigDecimal(m.group(7)));
                    current.setDxccCode(codeOf(entity));
                    // 主前缀本身也是一个前缀，cty.dat 的别名行通常已包含它。
                    // 星号是 AD1C 的"含子前缀"标记，不是前缀的一部分。
                    String mainPrefix = m.group(8).replace("*", "");
                    addRow(byPrefix, current, mainPrefix, false);
                    continue;
                }
                if (!line.startsWith(" ") && line.indexOf(':') > 0) {
                    // 看起来像实体头却没匹配上：宁可丢掉这个实体，也不能把它的别名行
                    // 记到上一个实体名下（那会静默改写别的实体的归属）
                    log.warn("无法解析的 cty 行，已跳过：{}", line);
                    current = null;
                    continue;
                }
                if (current == null) {
                    // 文件头注释行（"This file was last updated..." 之类）
                    continue;
                }
                boolean end = line.contains(";");
                String cleaned = OVERRIDE.matcher(line.replace(";", "")).replaceAll("");
                for (String token : cleaned.split(",")) {
                    String t = token.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    boolean exact = t.startsWith("=");
                    String prefix = exact ? t.substring(1) : t;
                    addRow(byPrefix, current, prefix, exact);
                }
                if (end) {
                    current = null;
                }
            }
        }
        return new ArrayList<>(byPrefix.values());
    }

    /**
     * 收一条前缀。
     *
     * <p>同一个前缀重复出现时<b>精确匹配优先</b>：{@code =EF6} 比 {@code EF6} 更具体，
     * 留精确的那条。库里 prefix 唯一，也只能留一条。</p>
     */
    private void addRow(Map<String, DxccPrefix> byPrefix, DxccPrefix src, String rawPrefix, boolean exact) {
        String prefix = rawPrefix == null ? "" : rawPrefix.trim().toUpperCase(Locale.ROOT);
        // 带空格的是 "FR/J" 这类分段写法，当前匹配器按整串前缀处理，跳过即可
        if (prefix.isEmpty() || prefix.contains(" ") || prefix.length() > 24) {
            return;
        }
        if (!prefix.matches("[A-Z0-9/]+")) {
            return;
        }
        DxccPrefix existing = byPrefix.get(prefix);
        if (existing != null) {
            if (exact && !Boolean.TRUE.equals(existing.getExactMatch())) {
                existing.setExactMatch(true);
                existing.setEntityName(src.getEntityName());
                existing.setCqZone(src.getCqZone());
                existing.setItuZone(src.getItuZone());
                existing.setContinent(src.getContinent());
                existing.setLatitude(src.getLatitude());
                existing.setLongitude(src.getLongitude());
                existing.setUtcOffset(src.getUtcOffset());
                existing.setDxccCode(src.getDxccCode());
            }
            return;
        }
        DxccPrefix row = new DxccPrefix();
        row.setPrefix(prefix);
        row.setEntityName(src.getEntityName());
        row.setCqZone(src.getCqZone());
        row.setItuZone(src.getItuZone());
        row.setContinent(src.getContinent());
        row.setLatitude(src.getLatitude());
        row.setLongitude(src.getLongitude());
        row.setUtcOffset(src.getUtcOffset());
        row.setDxccCode(src.getDxccCode());
        row.setExactMatch(exact);
        byPrefix.put(prefix, row);
    }

    private synchronized void rebuildIndex() {
        List<DxccPrefix> all = dxccPrefixMapper.selectList(null);
        prefixIndex.clear();
        exactIndex.clear();
        cache.clear();
        for (DxccPrefix p : all) {
            if (Boolean.TRUE.equals(p.getExactMatch())) {
                exactIndex.put(p.getPrefix().toUpperCase(Locale.ROOT), p);
            } else {
                prefixIndex.put(p.getPrefix().toUpperCase(Locale.ROOT), p);
            }
        }
        log.info("DXCC 前缀索引就绪：{} 条（实体 {} 个）", all.size(),
                all.stream().map(DxccPrefix::getEntityName).distinct().count());
    }

    // ------------------------------------------------------------------
    // 实体归一
    // ------------------------------------------------------------------

    /**
     * 把各种来源的实体名归一。
     *
     * <p>国内流传的魔改 cty 文件把中国按省拆成 {@code JiangXi China}、{@code BeiJing China}
     * 甚至 {@code SuZhou JiangSu China} 这类"实体"，DXCC 计数会被拆得七零八落。
     * 这里统一归到 {@code China}，省份另算。港澳台归到「中国xx」并保留各自的实体编号。</p>
     */
    public static String canonicalEntity(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Unknown";
        }
        String n = raw.trim();
        String lower = n.toLowerCase(Locale.ROOT);
        if (lower.equals("taiwan") || lower.equals("taiwan china")) {
            return "中国台湾";
        }
        if (lower.equals("hong kong") || lower.equals("hong kong china")) {
            return "中国香港";
        }
        if (lower.equals("macao") || lower.equals("macau") || lower.equals("macao china")) {
            return "中国澳门";
        }
        if (lower.equals("spratly is") || lower.equals("spratly islands")
                || lower.equals("spratly islands china") || n.equals("南沙群岛")) {
            return "南沙群岛";
        }
        if (lower.equals("scarborough reef") || lower.equals("scarborough reef china")
                || lower.equals("scarborough shoal") || n.equals("黄岩岛")) {
            return "黄岩岛";
        }
        if (lower.equals("pratas i") || lower.equals("pratas island")
                || lower.equals("pratas i china") || lower.equals("pratas island china")
                || n.equals("东沙群岛")) {
            return "东沙群岛";
        }
        // 其余 "... China" 都是"省 + China"的伪实体，统一成 China
        if (lower.endsWith(" china")) {
            return "China";
        }
        return n;
    }

    /**
     * 实体名 → DXCC 编号；未知返回 null。
     *
     * <p>先查中国与南海的特例表（实体名已归一成「中国台湾」这类中文名），
     * 再查内置的 {@link DxccEntityCodes}（cty.dat 的 346 个实体名）。
     * cty.dat 本身不带编号，不查这张表的话除中国相关实体外全都填不出 {@code DXCC}。</p>
     */
    public Integer codeOf(String entity) {
        if (entity == null) {
            return null;
        }
        Integer code = CHINA_CODES.get(entity);
        if (code != null) {
            return code;
        }
        code = SPECIAL_CODES.get(entity);
        if (code != null) {
            return code;
        }
        // 中文实体名先翻回 cty.dat 的英文写法再查编号表
        return DxccEntityCodes.of(dxccNames.en(entity));
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public DxccInfo resolve(String callsign) {
        if (callsign == null || callsign.isBlank()) {
            return DxccInfo.unknown();
        }
        String key = callsign.trim().toUpperCase(Locale.ROOT);
        return cache.computeIfAbsent(key, this::doResolve);
    }

    private DxccInfo doResolve(String callsign) {
        DxccPrefix exact = exactIndex.get(callsign);
        if (exact != null) {
            return toInfo(exact, callsign);
        }
        String base = candidate(callsign);
        // 先试"带后缀"的实体：cty.dat 里 Conway Reef 写作 3D2/c、Bouvet 写作 3Y/b、
        // Ogasawara 写作 JD/o，意思是"3D2 呼号带 /c 后缀才算这个实体"。
        // 不先试这一步，3D2XYZ/C 会被最长前缀 3D2 判成 Fiji。
        DxccPrefix suffixed = matchSuffixed(callsign, base);
        if (suffixed != null) {
            return toInfo(suffixed, callsign);
        }
        for (int len = Math.min(base.length(), 16); len >= 1; len--) {
            DxccPrefix p = prefixIndex.get(base.substring(0, len));
            if (p != null) {
                return toInfo(p, callsign);
            }
        }
        // 回退到第一段（处理 VP2E/G4XYZ 这类呼号）
        String first = callsign.split("/")[0];
        for (int len = Math.min(first.length(), 16); len >= 1; len--) {
            DxccPrefix p = prefixIndex.get(first.substring(0, len));
            if (p != null) {
                return toInfo(p, callsign);
            }
        }
        return DxccInfo.unknown();
    }

    /**
     * 匹配 {@code BASE/后缀} 形式的实体规则。
     *
     * <p>cty.dat 用 {@code 3D2/c} 表示"3D2 开头、带 /c 后缀的呼号属于 Conway Reef"。
     * 这里把 {@code 3D2XYZ/C} 依次试 {@code 3D2XY/C}、{@code 3D2X/C}、{@code 3D2/C}，
     * 命中即返回。只处理单字母/双字母后缀，避免把 {@code /QRP}、{@code /MM} 误判。</p>
     */
    private DxccPrefix matchSuffixed(String callsign, String base) {
        String[] parts = callsign.split("/");
        if (parts.length < 2 || !parts[0].equals(base)) {
            return null;
        }
        String suffix = parts[parts.length - 1].trim();
        if (suffix.isEmpty() || suffix.length() > 2) {
            return null;
        }
        for (int len = Math.min(base.length(), 16); len >= 1; len--) {
            DxccPrefix p = prefixIndex.get(base.substring(0, len) + "/" + suffix);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    /** 去掉 /P /M /QRP /5 等后缀，优先保留含数字的主呼号段。 */
    private String candidate(String callsign) {
        String[] parts = callsign.split("/");
        if (parts.length == 1) {
            return callsign;
        }
        String first = parts[0];
        if (first.length() >= 3 && first.matches(".*\\d.*")) {
            return first;
        }
        for (int i = parts.length - 1; i >= 0; i--) {
            if (parts[i].length() >= 3 && parts[i].matches(".*\\d.*")) {
                return parts[i];
            }
        }
        return first;
    }

    private DxccInfo toInfo(DxccPrefix p, String callsign) {
        String entity = p.getEntityName();
        String province = ChinaProvinces.isChinaFamily(entity) ? ChinaProvinces.of(callsign) : null;
        return new DxccInfo(entity, p.getCqZone(), p.getItuZone(), p.getContinent(),
                p.getLatitude(), p.getLongitude(), p.getPrefix(),
                p.getDxccCode() != null ? p.getDxccCode() : codeOf(entity),
                province, Flags.ofEntity(entity));
    }

    /** 已装载的前缀条数，供管理页展示。 */
    public int prefixCount() {
        return prefixIndex.size() + exactIndex.size();
    }

    /** 已装载的实体个数。 */
    public long entityCount() {
        return prefixIndex.values().stream().map(DxccPrefix::getEntityName).distinct().count();
    }
}
