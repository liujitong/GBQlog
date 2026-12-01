package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.util.ChinaProvinces;
import xyz.mlxkj.gbqlog.util.DxccSubdivisions;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * QSO 的「地区」（DXCC 实体之下一级）解析与回填的唯一入口。
 *
 * <p>本版只覆盖两个实体：</p>
 * <ul>
 *   <li>318（China）→ {@link ChinaProvinces#ofTerritory} + {@link ChinaProvinces#enOf}；</li>
 *   <li>339（Japan）→ {@link DxccSubdivisions}（呼号区）。</li>
 * </ul>
 *
 * <p><b>港澳台（321 / 152 / 386）一律判空</b>：它们的 DXCC 实体本身就是地区，
 * 再填一遍会让列表渲染成「中国香港 · 中国香港」。</p>
 *
 * <p><b>不进 DxccInfo 缓存</b>：只有写入与回填时解析一次，结果落在
 * {@code qso.subdivision / qso.subdivision_en}，列表与导出直接读库。
 * 这样规则文件换了也不会被缓存锁住旧值。</p>
 *
 * <p><b>fail-soft</b>：任何异常只记 WARN 并返回 {@code null}，绝不让 QSO 写入失败
 * （业务异常仍是 HTTP 200 + code≠200 那套，不能因为地区为空就抛）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubdivisionService {

    /** 解析结果：中文值（如「江西省」「关东」）与英文值（如 "Jiangxi" "Kanto"）。 */
    public record Subdivision(String zh, String en) {
    }

    /** 回填统计。 */
    public record BackfillResult(int scanned, int updated, int skipped, long elapsedMs) {
    }

    private static final int CHINA = 318;
    private static final int JAPAN = 339;
    /** 实体本身即地区的，subdivision 留空。 */
    private static final Set<Integer> ENTITY_ONLY = Set.of(321, 152, 386);
    /** 回填只关心这三个国家（中国大陆 + 港澳台 + 日本），其余实体本版没有规则。 */
    private static final Set<String> BACKFILL_COUNTRIES =
            new HashSet<>(List.of("China", "中国", "Japan", "中国香港", "中国澳门", "中国台湾"));
    /** 单批写库条数：一批一个独立事务，避免一次锁太多行。 */
    private static final int BATCH_SIZE = 500;

    private final DxccService dxccService;
    private final QsoMapper qsoMapper;
    private final PlatformTransactionManager transactionManager;

    /**
     * 只用呼号解析（内部先查 DXCC 实体）。
     *
     * @return 判不出时返回 {@code null}
     */
    public Subdivision resolve(String callsign) {
        if (callsign == null || callsign.isBlank()) {
            return null;
        }
        try {
            Integer code = dxccService.resolve(callsign).code();
            return resolve(callsign, code);
        } catch (Exception e) {
            log.warn("地区解析失败（呼号={}）：{}", callsign, e.toString());
            return null;
        }
    }

    /**
     * 按已知的 DXCC 编号 + 呼号解析。调用方已经有了实体编号时用它，省一次前缀匹配。
     *
     * @return 判不出、实体不在本版范围、港澳台时返回 {@code null}
     */
    public Subdivision resolve(String callsign, Integer dxccCode) {
        if (callsign == null || callsign.isBlank() || dxccCode == null) {
            return null;
        }
        try {
            if (ENTITY_ONLY.contains(dxccCode)) {
                return null;
            }
            if (dxccCode == CHINA) {
                String zh = ChinaProvinces.ofTerritory(callsign);
                return zh == null ? null : new Subdivision(zh, ChinaProvinces.enOf(zh));
            }
            if (dxccCode == JAPAN) {
                DxccSubdivisions.Region region = DxccSubdivisions.resolve(JAPAN, callsign);
                return region == null ? null : new Subdivision(region.zh(), region.en());
            }
            return null;
        } catch (Exception e) {
            log.warn("地区解析失败（呼号={}，DXCC={}）：{}", callsign, dxccCode, e.toString());
            return null;
        }
    }

    /**
     * 历史数据回填：按呼号重算并原地写两列。
     *
     * <p>幂等：默认只处理 {@code subdivision IS NULL} 的行，重跑第二次 {@code updated = 0}。
     * <b>不写 {@code updated_at}</b>（那是业务时间戳，回填不该污染它）。
     * 解析失败的单行计入 {@code skipped} 并继续，不中断整批。</p>
     *
     * @param maxRows 单次最多扫描多少行（&lt;=0 时按 50000）
     * @param force   true 时连非空行也重算（规则修订后用）
     */
    public BackfillResult backfill(int maxRows, boolean force) {
        long started = System.currentTimeMillis();
        int limit = maxRows > 0 ? maxRows : 50000;
        int scanned = 0;
        int updated = 0;
        int skipped = 0;
        long lastId = 0L;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        while (scanned < limit) {
            int page = Math.min(BATCH_SIZE, limit - scanned);
            LambdaQueryWrapper<Qso> w = Wrappers.<Qso>lambdaQuery()
                    .select(Qso::getId, Qso::getCallsign, Qso::getDxcc, Qso::getCountry,
                            Qso::getSubdivision, Qso::getSubdivisionEn)
                    .gt(Qso::getId, lastId)
                    .and(q -> q.in(Qso::getDxcc, CHINA, JAPAN)
                            .or().in(Qso::getCountry, BACKFILL_COUNTRIES))
                    .orderByAsc(Qso::getId)
                    .last("LIMIT " + page);
            if (!force) {
                w.isNull(Qso::getSubdivision);
            }
            List<Qso> rows = qsoMapper.selectList(w);
            if (rows.isEmpty()) {
                break;
            }
            scanned += rows.size();
            lastId = rows.get(rows.size() - 1).getId();
            List<Qso> changed = new ArrayList<>();
            for (Qso q : rows) {
                Subdivision sub;
                try {
                    Integer code = q.getDxcc() != null ? q.getDxcc()
                            : dxccService.resolve(q.getCallsign()).code();
                    sub = resolve(q.getCallsign(), code);
                } catch (Exception e) {
                    skipped++;
                    log.warn("回填跳过 QSO {}（呼号={}）：{}", q.getId(), q.getCallsign(), e.toString());
                    continue;
                }
                if (sub == null) {
                    skipped++;
                    continue;
                }
                if (force && Objects.equals(sub.zh(), q.getSubdivision())
                        && Objects.equals(sub.en(), q.getSubdivisionEn())) {
                    skipped++;
                    continue;
                }
                q.setSubdivision(sub.zh());
                q.setSubdivisionEn(sub.en());
                changed.add(q);
            }
            updated += writeBatch(tx, changed);
        }
        long elapsed = System.currentTimeMillis() - started;
        log.info("QSO 地区回填：scanned={} updated={} skipped={} 耗时 {} ms", scanned, updated, skipped, elapsed);
        return new BackfillResult(scanned, updated, skipped, elapsed);
    }

    /** 一批一个独立事务；只更新两列，不碰 {@code updated_at}。 */
    private int writeBatch(TransactionTemplate tx, List<Qso> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        Integer n = tx.execute(status -> {
            int count = 0;
            for (Qso q : rows) {
                count += qsoMapper.update(null, Wrappers.<Qso>lambdaUpdate()
                        .eq(Qso::getId, q.getId())
                        .set(Qso::getSubdivision, q.getSubdivision())
                        .set(Qso::getSubdivisionEn, q.getSubdivisionEn()));
            }
            return count;
        });
        return n == null ? 0 : n;
    }
}
