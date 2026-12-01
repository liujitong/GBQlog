package xyz.mlxkj.gbqlog.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import xyz.mlxkj.gbqlog.domain.entity.Qso;

import java.util.List;
import java.util.Map;

public interface QsoMapper extends BaseMapper<Qso> {

    @Select("SELECT COUNT(*) FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE")
    long countByLogbook(@Param("logbookId") Long logbookId);

    @Select("SELECT COALESCE(band, 'UNKNOWN') AS k, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY band ORDER BY v DESC")
    List<Map<String, Object>> countByBand(@Param("logbookId") Long logbookId);

    @Select("SELECT COALESCE(mode, 'UNKNOWN') AS k, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY mode ORDER BY v DESC")
    List<Map<String, Object>> countByMode(@Param("logbookId") Long logbookId);

    @Select("SELECT COALESCE(country, 'Unknown') AS k, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY country ORDER BY v DESC")
    List<Map<String, Object>> countByCountry(@Param("logbookId") Long logbookId);

    @Select("SELECT YEAR(qso_time_utc) AS y, MONTH(qso_time_utc) AS m, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY YEAR(qso_time_utc), MONTH(qso_time_utc) ORDER BY y, m")
    List<Map<String, Object>> countByMonth(@Param("logbookId") Long logbookId);

    @Select("SELECT operator_user_id AS k, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY operator_user_id")
    List<Map<String, Object>> countByOperator(@Param("logbookId") Long logbookId);

    @Select("SELECT COALESCE(station_callsign, 'UNKNOWN') AS k, COUNT(*) AS v FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE GROUP BY station_callsign")
    List<Map<String, Object>> countByStationCallsign(@Param("logbookId") Long logbookId);

    @Select("SELECT COUNT(*) FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE AND qsl_sent = 'Y'")
    long countQslSent(@Param("logbookId") Long logbookId);

    @Select("SELECT COUNT(*) FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE AND qsl_rcvd = 'Y'")
    long countQslRcvd(@Param("logbookId") Long logbookId);

    @Select("SELECT COUNT(DISTINCT country) FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE")
    long countDxcc(@Param("logbookId") Long logbookId);

    @Select("SELECT COUNT(*) FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE AND qso_time_utc >= #{start} AND qso_time_utc < #{end}")
    long countBetween(@Param("logbookId") Long logbookId, @Param("start") java.time.LocalDateTime start, @Param("end") java.time.LocalDateTime end);

    @Select("SELECT * FROM qso WHERE logbook_id = #{logbookId} AND deleted = FALSE ORDER BY qso_time_utc DESC")
    List<Qso> findAllForExport(@Param("logbookId") Long logbookId);
}
