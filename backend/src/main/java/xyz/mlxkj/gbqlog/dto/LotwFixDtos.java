package xyz.mlxkj.gbqlog.dto;

import java.util.List;

/** LoTW 台站不符确认 / 台站一致性修正的请求结构。 */
public final class LotwFixDtos {

    private LotwFixDtos() {
    }

    /**
     * 单条修正：id 是 lotw_station_mismatch.id；qsoId 用于台站一致性检查直接修 QSO。
     * basis: RECOMMENDED / MANUAL；gridMismatchAck 表示用户已确认网格不一致。
     */
    public record FixItem(Long id, Long qsoId, Long stationId, String basis, Boolean gridMismatchAck) {
    }

    /**
     * 新格式传 items；旧格式传 ids + stationId 时必须带 confirmLegacy=true。
     */
    public record MismatchFixRequest(List<Long> ids, Long stationId,
                                     List<FixItem> items, Boolean confirmLegacy) {
    }

    public record ConsistencyFixRequest(List<FixItem> items) {
    }
}