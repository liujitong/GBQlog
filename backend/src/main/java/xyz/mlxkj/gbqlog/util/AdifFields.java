package xyz.mlxkj.gbqlog.util;

import xyz.mlxkj.gbqlog.domain.entity.Qso;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * ADIF 字段名 → GBQlog 字段值的映射，供 Wavelog 兼容 API 的
 * {@code get_contacts_adif} 在 {@code output_format=json} 时使用。
 *
 * <p><b>为什么要有这一层</b>：Wavelog 的 JSON 导出直接用 ADIF 标签名当键
 * （{@code CALL}、{@code QSO_DATE}、{@code RST_SENT}…），客户端按这套键名取值。
 * 我们的实体字段名是驼峰（{@code callsign}、{@code qsoTimeUtc}），必须翻译一次。</p>
 *
 * <p><b>兼容策略</b>：{@link #ALL} 收录 Wavelog 接受的全部字段名，所以客户端传
 * {@code fields} 时不会被判成 "Unknown fields"；其中 GBQlog 没有对应数据的字段
 * （如 {@code MY_VUCC_GRIDS}、{@code UKSMG}）返回空串，而不是伪造一个值。</p>
 */
public final class AdifFields {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    /** Wavelog 接受的全部 ADIF 字段名（与其 Api.php 中的白名单一致）。 */
    public static final Set<String> ALL = new LinkedHashSet<>(java.util.List.of(
            "ADDRESS", "AGE", "A_INDEX", "ANT_AZ", "ANT_EL", "ANT_PATH", "ARRL_SECT",
            "AWARD_GRANTED", "AWARD_SUBMITTED", "BAND", "BAND_RX", "BIOGRAPHY", "CALL", "CHECK",
            "CLASS", "CLUBLOG_QSO_UPLOAD_STATUS", "CNTY", "COMMENT", "CONT", "CONTACTED_OP",
            "CONTEST_ID", "COUNTRY", "CQZ", "CREDIT_GRANTED", "CREDIT_SUBMITTED", "DARC_DOK",
            "DISTANCE", "DXCC", "EMAIL", "EQ_CALL", "EQSL_QSL_RCVD", "EQSL_QSL_SENT", "EQSL_STATUS",
            "EQSL_AG", "FISTS", "FISTS_CC", "FORCE_INIT", "GRIDSQUARE", "HEADING", "IOTA", "ITUZ",
            "K_INDEX", "LAT", "LON", "LOTW_QSL_RCVD", "LOTW_QSL_SENT", "LOTW_STATUS", "MAX_BURSTS",
            "MODE", "MS_SHOWER", "NAME", "NOTES", "NR_BURSTS", "NR_PINGS", "OPERATOR",
            "OWNER_CALLSIGN", "PFX", "PRECEDENCE", "PROP_MODE", "PUBLIC_KEY",
            "HRDLOG_QSO_UPLOAD_STATUS", "QRZCOM_QSO_UPLOAD_STATUS", "QRZCOM_QSO_DOWNLOAD_STATUS",
            "QSLMSG", "QSL_RCVD", "QSL_RCVD_VIA", "QSL_SENT", "QSL_SENT_VIA", "QSL_VIA",
            "QSO_COMPLETE", "QSO_RANDOM", "QTH", "REGION", "RIG", "RST_RCVD", "RST_SENT", "RX_PWR",
            "SAT_MODE", "SAT_NAME", "SFI", "SILENT_KEY", "SKCC", "SOTA_REF", "WWFF_REF", "POTA_REF",
            "SRX", "SRX_STRING", "STATE", "STX", "STX_STRING", "SUBMODE", "SWL", "TEN_TEN", "TX_PWR",
            "UKSMG", "USACA_COUNTIES", "VUCC_GRIDS", "WEB", "CNTY_ALT", "MY_CNTY_ALT", "MY_DARC_DOK",
            "MORSE_KEY_INFO", "MORSE_KEY_TYPE", "QSLMSG_RCVD", "DCL_QSL_RCVD", "DCL_QSL_SENT",
            "EQSL_QSLRDATE", "EQSL_QSLSDATE", "LOTW_QSLRDATE", "LOTW_QSLSDATE", "QSLRDATE", "QSLSDATE",
            "CLUBLOG_QSO_UPLOAD_DATE", "HRDLOG_QSO_UPLOAD_DATE", "QRZCOM_QSO_UPLOAD_DATE",
            "QRZCOM_QSO_DOWNLOAD_DATE", "DCL_QSLRDATE", "DCL_QSLSDATE", "FREQ", "FREQ_RX",
            "QSO_DATE", "TIME_ON", "QSO_DATE_OFF", "TIME_OFF", "STATION_CALLSIGN", "MY_CITY",
            "MY_COUNTRY", "MY_DXCC", "MY_GRIDSQUARE", "MY_VUCC_GRIDS", "MY_IOTA", "MY_SOTA_REF",
            "MY_WWFF_REF", "MY_POTA_REF", "MY_CQ_ZONE", "MY_ITU_ZONE", "MY_STATE", "MY_CNTY",
            "MY_SIG", "MY_SIG_INFO", "SIG", "SIG_INFO", "MY_ANTENNA", "MY_ANTENNA_INTL"));

    /** 真正有数据可填的字段。表里没有的字段按空串返回。 */
    private static final Map<String, Function<Qso, String>> MAPPERS = new LinkedHashMap<>();

    static {
        put("CALL", Qso::getCallsign);
        put("QSO_DATE", q -> q.getQsoTimeUtc() == null ? null : q.getQsoTimeUtc().format(DATE));
        put("TIME_ON", q -> q.getQsoTimeUtc() == null ? null : q.getQsoTimeUtc().format(TIME));
        put("BAND", Qso::getBand);
        put("FREQ", q -> plain(q.getFreqMhz()));
        put("FREQ_RX", q -> plain(q.getFreqRxMhz()));
        put("MODE", Qso::getMode);
        put("SUBMODE", Qso::getSubmode);
        put("RST_SENT", Qso::getRstSent);
        put("RST_RCVD", Qso::getRstRecv);
        put("TX_PWR", q -> plain(q.getTxPower()));
        put("RX_PWR", q -> plain(q.getRxPower()));
        put("GRIDSQUARE", Qso::getGrid);
        put("DXCC", q -> q.getDxcc() == null ? null : q.getDxcc().toString());
        put("COUNTRY", Qso::getCountry);
        put("CONT", Qso::getCont);
        put("CQZ", q -> q.getCqz() == null ? null : q.getCqz().toString());
        put("ITUZ", q -> q.getItuz() == null ? null : q.getItuz().toString());
        put("PFX", Qso::getPfx);
        put("STATE", Qso::getState);
        put("CNTY", Qso::getCnty);
        put("IOTA", Qso::getIota);
        put("SOTA_REF", Qso::getSotaRef);
        put("POTA_REF", Qso::getPotaRef);
        put("WWFF_REF", Qso::getWwffRef);
        put("QSL_SENT", Qso::getQslSent);
        put("QSL_SENT_VIA", Qso::getQslSentVia);
        put("QSLSDATE", q -> q.getQslSentDate() == null ? null : q.getQslSentDate().format(DATE));
        put("QSL_RCVD", Qso::getQslRcvd);
        put("QSL_RCVD_VIA", Qso::getQslRcvdVia);
        put("QSLRDATE", q -> q.getQslRcvdDate() == null ? null : q.getQslRcvdDate().format(DATE));
        put("LOTW_QSL_SENT", Qso::getLotwSent);
        put("LOTW_QSL_RCVD", Qso::getLotwRcvd);
        put("EQSL_QSL_SENT", Qso::getEqslSent);
        put("EQSL_QSL_RCVD", Qso::getEqslRcvd);
        put("CONTEST_ID", Qso::getContestId);
        put("SRX", Qso::getSrx);
        put("STX", Qso::getStx);
        put("PROP_MODE", Qso::getPropMode);
        put("SAT_NAME", Qso::getSatName);
        put("SAT_MODE", Qso::getSatMode);
        put("RIG", Qso::getRig);
        put("MY_ANTENNA", Qso::getAntenna);
        put("ANTENNA", Qso::getPeerAntenna);
        put("MY_GRIDSQUARE", Qso::getMyGrid);
        put("STATION_CALLSIGN", Qso::getStationCallsign);
        put("OPERATOR", Qso::getOperatorCallsign);
        put("NAME", Qso::getName);
        put("QTH", Qso::getQth);
        put("EMAIL", Qso::getEmail);
        put("QSL_VIA", Qso::getQslVia);
        put("COMMENT", Qso::getRemark);
        put("NOTES", Qso::getNotes);
        put("LAT", q -> plain(q.getLat()));
        put("LON", q -> plain(q.getLon()));
    }

    private AdifFields() {
    }

    private static void put(String name, Function<Qso, String> mapper) {
        MAPPERS.put(name, mapper);
    }

    private static String plain(java.math.BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().toPlainString();
    }

    /**
     * 取一个 ADIF 字段的值。
     *
     * @return 没有对应数据时返回空串（不返回 null，避免客户端直接当数字/字符串用时炸掉）
     */
    public static String value(Qso qso, String field) {
        Function<Qso, String> mapper = MAPPERS.get(field);
        if (mapper == null) {
            return "";
        }
        String v = mapper.apply(qso);
        return v == null ? "" : v;
    }

    /** 该字段是否有对应数据源（用于文档与自检）。 */
    public static boolean hasMapper(String field) {
        return MAPPERS.containsKey(field);
    }
}
