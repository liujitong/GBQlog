package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.CardExchange;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.LogbookOperator;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.QslCard;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.CardExchangeMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookOperatorMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.QslCardMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.util.Texts;
import xyz.mlxkj.gbqlog.util.Times;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 把「一个台站一本」的历史数据并回「一个执照呼号一本」。
 *
 * <p>1.17 的领域模型：<b>日志簿 = 执照呼号的管理单位</b>，台站只是该呼号下
 * 「地址 + 操作呼号（/5、/P…）」的集合，多台站共用一本簿；QSO 仍逐条记录
 * {@code station_id} 与 {@code station_callsign}，LoTW 按台站/QTH 分组签名。</p>
 *
 * <p>V20 只放开了唯一索引与外键；同一呼号下多余的日志簿需要把 QSO、卡片、
 * 往来账、成员逐表搬到保留下来的那一本，再删掉空壳。这段逻辑在 Java 里做，
 * 因为 H2 与 MySQL 的跨表 UPDATE 语法不一致，脚本很难两边都可靠。</p>
 *
 * <p><b>幂等</b>：每次启动都会跑；已经是一呼号一本时只做计数重算与缺失补建。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogbookConsolidator {

    private final LogbookMapper logbookMapper;
    private final LogbookOperatorMapper operatorMapper;
    private final StationMapper stationMapper;
    private final QsoMapper qsoMapper;
    private final QslCardMapper qslCardMapper;
    private final CardExchangeMapper cardExchangeMapper;
    private final CallsignMapper callsignMapper;
    private final JdbcTemplate jdbc;

    @Transactional(rollbackFor = Exception.class)
    public void consolidate() {
        List<Logbook> books = logbookMapper.selectList(Wrappers.<Logbook>lambdaQuery()
                .orderByAsc(Logbook::getId));
        Map<Long, Station> stations = new LinkedHashMap<>();
        for (Station st : stationMapper.selectList(Wrappers.<Station>lambdaQuery().orderByAsc(Station::getId))) {
            stations.put(st.getId(), st);
        }

        // 按「执照呼号本体」分组；callsign 为空的老簿用代表台站反推
        Map<String, List<Logbook>> groups = new LinkedHashMap<>();
        for (Logbook lb : books) {
            String call = normalize(lb.getCallsign());
            if (call == null && lb.getStationId() != null) {
                call = baseOf(stations.get(lb.getStationId()));
            }
            if (call == null) {
                continue;
            }
            groups.computeIfAbsent(call, k -> new ArrayList<>()).add(lb);
        }

        int merged = 0;
        for (Map.Entry<String, List<Logbook>> e : groups.entrySet()) {
            List<Logbook> group = e.getValue();
            Logbook keeper = group.get(0);
            if (group.size() > 1) {
                List<Long> extras = group.subList(1, group.size()).stream().map(Logbook::getId).toList();
                mergeInto(keeper, extras);
                merged += extras.size();
            }
            keeper.setCallsign(e.getKey());
            Long rep = representativeStation(e.getKey(), stations);
            if (rep != null) {
                keeper.setStationId(rep);
            }
            // 日志簿是执照级对象，名字默认就是呼号；历史数据里常见「簿名=某个台站名」，
            // 同呼号多台站时容易误以为还是一站一本，这里统一纠正。
            if (!Texts.hasText(keeper.getName())) {
                keeper.setName(e.getKey());
            } else if (group.size() > 1) {
                boolean looksLikeStation = stations.values().stream()
                        .anyMatch(st -> keeper.getName().equals(st.getName()));
                if (looksLikeStation) {
                    keeper.setName(e.getKey());
                }
            }
            logbookMapper.updateById(keeper);
        }

        // 每个出现过的台站呼号都要有一本簿（历史交付脚本可能完全没建簿）
        int created = 0;
        for (Station st : stations.values()) {
            String base = baseOf(st);
            if (base == null || groups.containsKey(base)) {
                continue;
            }
            Logbook lb = new Logbook();
            lb.setStationId(st.getId());
            lb.setCallsign(base);
            lb.setName(base);
            lb.setDescription(null);
            lb.setVisibility("PRIVATE");
            lb.setCreatedBy(ownerOf(base, st));
            lb.setQsoCount(0);
            lb.setCreatedAt(Times.now());
            lb.setUpdatedAt(Times.now());
            logbookMapper.insert(lb);
            lb.setPublicSlug("lb" + lb.getId());
            logbookMapper.updateById(lb);
            addOwner(lb.getId(), lb.getCreatedBy());
            groups.put(base, List.of(lb));
            created++;
        }

        // 计数按实际行数重算（合并、补建之后都要校正）
        jdbc.update("UPDATE logbook SET qso_count = ("
                + "SELECT COUNT(*) FROM qso WHERE qso.logbook_id = logbook.id AND qso.deleted = FALSE)");
        if (merged > 0 || created > 0) {
            log.warn("日志簿归一（一个执照呼号一本）：合并 {} 本、补建 {} 本", merged, created);
        }
    }

    private void mergeInto(Logbook keeper, List<Long> extras) {
        // QSO 与卡片跟着簿走
        qsoMapper.update(null, Wrappers.<Qso>lambdaUpdate()
                .in(Qso::getLogbookId, extras)
                .set(Qso::getLogbookId, keeper.getId()));
        qslCardMapper.update(null, Wrappers.<QslCard>lambdaUpdate()
                .in(QslCard::getLogbookId, extras)
                .set(QslCard::getLogbookId, keeper.getId()));

        // 卡片往来账：先并到 keeper，再按对方呼号去重（卡数相加）
        List<CardExchange> moved = cardExchangeMapper.selectList(Wrappers.<CardExchange>lambdaQuery()
                .in(CardExchange::getLogbookId, extras));
        for (CardExchange ce : moved) {
            ce.setLogbookId(keeper.getId());
            ce.setUpdatedAt(Times.now());
            cardExchangeMapper.updateById(ce);
        }
        dedupeExchanges(keeper.getId());

        // 成员：extras 里的成员并到 keeper，同一个人已存在则保留原角色
        List<LogbookOperator> members = operatorMapper.selectList(Wrappers.<LogbookOperator>lambdaQuery()
                .in(LogbookOperator::getLogbookId, extras));
        for (LogbookOperator op : members) {
            Long n = operatorMapper.selectCount(Wrappers.<LogbookOperator>lambdaQuery()
                    .eq(LogbookOperator::getLogbookId, keeper.getId())
                    .eq(LogbookOperator::getUserId, op.getUserId()));
            if (n == null || n == 0) {
                LogbookOperator row = new LogbookOperator();
                row.setLogbookId(keeper.getId());
                row.setUserId(op.getUserId());
                row.setRole(op.getRole());
                row.setCreatedAt(Times.now());
                operatorMapper.insert(row);
            }
        }
        operatorMapper.delete(Wrappers.<LogbookOperator>lambdaQuery()
                .in(LogbookOperator::getLogbookId, extras));
        logbookMapper.deleteBatchIds(extras);
    }

    private void dedupeExchanges(Long logbookId) {
        List<CardExchange> rows = cardExchangeMapper.selectList(Wrappers.<CardExchange>lambdaQuery()
                .eq(CardExchange::getLogbookId, logbookId)
                .orderByAsc(CardExchange::getId));
        Map<String, CardExchange> keep = new LinkedHashMap<>();
        List<Long> drop = new ArrayList<>();
        for (CardExchange ce : rows) {
            String key = normalize(ce.getCallsign());
            CardExchange first = keep.get(key);
            if (first == null) {
                keep.put(key, ce);
            } else {
                first.setCardCount((first.getCardCount() == null ? 0 : first.getCardCount())
                        + (ce.getCardCount() == null ? 0 : ce.getCardCount()));
                // 任一方向有卡即记 Y
                if ("Y".equals(ce.getReceive())) {
                    first.setReceive("Y");
                }
                if ("Y".equals(ce.getSend())) {
                    first.setSend("Y");
                }
                first.setUpdatedAt(Times.now());
                cardExchangeMapper.updateById(first);
                drop.add(ce.getId());
            }
        }
        if (!drop.isEmpty()) {
            cardExchangeMapper.deleteBatchIds(drop);
        }
    }

    private Long representativeStation(String call, Map<Long, Station> stations) {
        return stations.values().stream()
                .filter(st -> call.equals(baseOf(st)))
                .map(Station::getId)
                .filter(Objects::nonNull)
                .min(Long::compareTo)
                .orElse(null);
    }

    private Long ownerOf(String base, Station station) {
        Callsign cs = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, base).last("LIMIT 1"));
        if (cs != null && cs.getUserId() != null) {
            return cs.getUserId();
        }
        return station.getOwnerUserId();
    }

    private void addOwner(Long logbookId, Long userId) {
        if (logbookId == null || userId == null) {
            return;
        }
        Long n = operatorMapper.selectCount(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId)
                .eq(LogbookOperator::getUserId, userId));
        if (n == null || n == 0) {
            LogbookOperator row = new LogbookOperator();
            row.setLogbookId(logbookId);
            row.setUserId(userId);
            row.setRole("SUPER_ADMIN");
            row.setCreatedAt(Times.now());
            operatorMapper.insert(row);
        }
    }

    static String normalize(String callsign) {
        if (!Texts.hasText(callsign)) {
            return null;
        }
        String s = callsign.trim().toUpperCase(Locale.ROOT);
        int i = s.indexOf('/');
        return i > 0 ? s.substring(0, i) : s;
    }

    static String baseOf(Station st) {
        if (st == null) {
            return null;
        }
        return normalize(Texts.hasText(st.getBaseCallsign()) ? st.getBaseCallsign() : st.getCallsign());
    }
}