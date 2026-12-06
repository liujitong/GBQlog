package xyz.mlxkj.gbqlog.service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

import xyz.mlxkj.gbqlog.util.ChinaProvinces;
import static xyz.mlxkj.gbqlog.util.Texts.hasText;
import static xyz.mlxkj.gbqlog.util.Texts.orEmpty;
import static xyz.mlxkj.gbqlog.util.Texts.upper;

/**
 * LoTW（Logbook of the World）上传文件构造器 —— 纯函数，便于单测。
 *
 * <p><b>为什么不用 TQSL？</b> 很多人以为上传 LoTW 必须安装 ARRL 的 TQSL 桌面程序，
 * 其实 TQSL 做的事就是：把 ADIF 记录拼成一个固定格式的「签名串」，用证书私钥做
 * SHA1withRSA 签名，再把整体 gzip 成 {@code .tq8}。wavelog / QLog 等开源项目
 * 都是这么做的（wavelog 甚至直接用 PHP 的 {@code openssl_sign} 自己实现）。
 * JDK 自带 {@code Signature("SHA1withRSA")} 与 PKCS12 密钥库，因此这里不引入任何
 * 外部可执行文件，直接把算法在本地实现 —— 部署时不需要装 TQSL，跨平台也不用担心路径问题。</p>
 *
 * <p><b>格式来源</b>：{@code wavelog/application/views/lotw_views/adif_views/adif_export.php}
 * 与 {@code wavelog/application/controllers/Lotw.php::signlog()}。
 * 签名串的字段顺序必须严格一致，顺序错了 LoTW 会判为签名无效。</p>
 *
 * <p>生成的字节流是 gzip 压缩后的 tQ8，直接作为 multipart 字段 {@code upfile}
 * POST 到 {@code https://lotw.arrl.org/lotw/upload}。</p>
 */
public final class LotwSigner {

    /** TQSL 标识行，LoTW 侧按此识别格式版本 */
    private static final String TQSL_IDENT =
            "<TQSL_IDENT:54>TQSL V2.8.2 Lib: V2.6 Config: V11.34 AllowDupes: false";

    private static final DateTimeFormatter QSO_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter QSO_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private LotwSigner() {
    }

    /** 台站信息（tSTATION 记录 + 签名串的台站部分） */
    public record StationInfo(
            String callsign,
            Integer dxcc,
            String grid,
            Integer ituZone,
            Integer cqZone,
            String iota,
            String state,
            String county
    ) {
    }

    /** 单条通联（tCONTACT 记录） */
    public record Contact(
            String call,
            String band,
            String bandRx,
            String mode,
            String submode,
            String propMode,
            String satName,
            BigDecimal freqMhz,
            BigDecimal freqRxMhz,
            LocalDateTime qsoTimeUtc
    ) {
    }

    /**
     * 构造 tQ8 字节流。
     *
     * @param certPem    证书 PEM（含 BEGIN/END 行）
     * @param privateKey 由 p12 解出的私钥
     * @param station    台站信息
     * @param contacts   待上传通联
     */
    public static byte[] buildTq8(String certPem, PrivateKey privateKey,
                                  StationInfo station, List<Contact> contacts) {
        if (contacts == null || contacts.isEmpty()) {
            throw new IllegalArgumentException("没有需要上传的通联");
        }
        String body = certificateRecord(certPem) + stationRecord(station) + contactRecords(privateKey, station, contacts);
        return gzip(body.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ 记录

    private static String certificateRecord(String certPem) {
        String base64 = certPem
                .replace("-----BEGIN CERTIFICATE-----", "")
                .replace("-----END CERTIFICATE-----", "")
                .replaceAll("\\s+", "");
        // wavelog 此处长度取「正文长度 + 1」，且值末尾带换行，保持一致
        String value = base64 + "\n";
        return TQSL_IDENT + "\n\n"
                + "<Rec_Type:5>tCERT\n"
                + "<CERT_UID:1>1\n"
                + tag("CERTIFICATE", value) + "\n"
                + "<eor>\n\n";
    }

    private static String stationRecord(StationInfo s) {
        StringBuilder sb = new StringBuilder();
        sb.append("<Rec_Type:8>tSTATION\n");
        sb.append("<STATION_UID:1>1\n");
        sb.append("<CERT_UID:1>1\n");
        sb.append(line("CALL", upper(s.callsign())));
        if (s.dxcc() != null) {
            sb.append(line("DXCC", String.valueOf(s.dxcc())));
        }
        if (hasText(s.grid())) {
            sb.append(line("GRIDSQUARE", upper(s.grid())));
        }
        if (s.ituZone() != null) {
            sb.append(line("ITUZ", String.valueOf(s.ituZone())));
        }
        if (s.cqZone() != null) {
            sb.append(line("CQZ", String.valueOf(s.cqZone())));
        }
        if (hasText(s.iota())) {
            sb.append(line("IOTA", upper(s.iota())));
        }
        // 各省/州字段按 DXCC 实体区分（与签名串保持一致）
        Integer dxcc = s.dxcc();
        String province = chinaProvinceCode(s);
        if (dxcc != null && hasText(s.state())) {
            String st = upper(s.state());
            switch (dxcc) {
                case 6, 110, 291 -> {
                    if (hasText(s.county())) {
                        sb.append(line("US_COUNTY", upper(s.county())));
                    }
                    sb.append(line("US_STATE", st));
                }
                case 1 -> sb.append(line("CA_PROVINCE", st));
                case 15, 54, 61, 125, 151 -> sb.append(line("RU_OBLAST", st));
                case 318 -> {
                    // TQSL 的 CN_PROVINCE 认 ADIF 两字母代码（HE/JX…），不认中文省名
                    if (province != null) {
                        sb.append(line("CN_PROVINCE", province));
                    }
                }
                case 150 -> sb.append(line("AU_STATE", st));
                case 339 -> {
                    if (hasText(s.county())) {
                        sb.append(line("JA_CITY_GUN_KU", upper(s.county())));
                    }
                    sb.append(line("JA_PREFECTURE", st));
                }
                case 5, 224 -> sb.append(line("FI_KUNTA", st));
                default -> {
                }
            }
        } else if (dxcc != null && dxcc == 318 && province != null) {
            // 账号/台站没填省份时，按呼号区号推断，保证 TQSL 仍能带 CN_PROVINCE
            sb.append(line("CN_PROVINCE", province));
        }
        sb.append("<eor>\n\n");
        return sb.toString();
    }

    private static String contactRecords(PrivateKey key, StationInfo station, List<Contact> contacts) {
        StringBuilder sb = new StringBuilder();
        for (Contact c : contacts) {
            String signString = signString(station, c);
            String signature = sign(key, signString);
            sb.append("<Rec_Type:8>tCONTACT\n");
            sb.append("<STATION_UID:1>1\n");
            sb.append(line("CALL", upper(c.call())));
            sb.append(line("BAND", upper(c.band())));
            sb.append(line("MODE", lotwMode(c.mode(), c.submode())));
            if (c.freqMhz() != null && c.freqMhz().signum() > 0) {
                sb.append(line("FREQ", mhz(c.freqMhz())));
            }
            if (c.freqRxMhz() != null && c.freqRxMhz().signum() > 0) {
                sb.append(line("FREQ_RX", mhz(c.freqRxMhz())));
            }
            String propMode = lotwPropMode(c);
            if (hasText(propMode)) {
                sb.append(line("PROP_MODE", propMode));
            }
            if (hasText(c.satName())) {
                sb.append(line("SAT_NAME", xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(upper(c.satName()))));
            }
            if (hasText(c.bandRx())) {
                sb.append(line("BAND_RX", upper(c.bandRx())));
            }
            sb.append(line("QSO_DATE", c.qsoTimeUtc().format(QSO_DATE)));
            sb.append(line("QSO_TIME", c.qsoTimeUtc().format(QSO_TIME) + "Z"));
            sb.append("<SIGN_LOTW_V2.0:").append(wrappedLength(signature)).append(":6>");
            sb.append(wrapped(signature));
            sb.append(line("SIGNDATA", signString));
            sb.append("<eor>\n");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 签名

    /** 中国省份 → ADIF CN_PROVINCE 代码；优先取台站 state，缺失时按呼号推断。 */
    static String chinaProvinceCode(StationInfo s) {
        if (s == null || s.dxcc() == null || s.dxcc() != 318) {
            return null;
        }
        String code = ChinaProvinces.adifCode(s.state());
        if (code == null) {
            code = ChinaProvinces.adifCode(ChinaProvinces.of(s.callsign()));
        }
        return code;
    }

    /**
     * 构造签名串。字段顺序严格照搬 wavelog，拼接后整体转大写。
     * 少一个字段或多一个字段都会导致 LoTW 校验失败。
     */
    static String signString(StationInfo s, Contact c) {
        StringBuilder b = new StringBuilder();
        Integer dxcc = s.dxcc();
        String state = hasText(s.state()) ? upper(s.state()) : null;
        if (dxcc != null && dxcc == 318) {
            String code = chinaProvinceCode(s);
            if (code != null) {
                state = code;
            }
        }
        String county = hasText(s.county()) ? upper(s.county()) : null;

        if (dxcc != null && state != null) {
            switch (dxcc) {
                case 150, 1, 318, 5, 224 -> b.append(state);
                default -> {
                }
            }
        }
        if (s.cqZone() != null) {
            b.append(s.cqZone());
        }
        if (hasText(s.grid())) {
            b.append(upper(s.grid()));
        }
        if (hasText(s.iota())) {
            b.append(upper(s.iota()));
        }
        if (s.ituZone() != null) {
            b.append(s.ituZone());
        }
        if (dxcc != null && dxcc == 339) {
            if (county != null) {
                b.append(county);
            }
            if (state != null) {
                b.append(state);
            }
        }
        if (dxcc != null) {
            switch (dxcc) {
                case 15, 54, 61, 125, 151 -> {
                    if (state != null) {
                        b.append(state);
                    }
                }
                default -> {
                }
            }
        }
        if (dxcc != null) {
            switch (dxcc) {
                case 6, 110, 291 -> {
                    if (county != null) {
                        b.append(county);
                    }
                    if (state != null) {
                        b.append(state);
                    }
                }
                default -> {
                }
            }
        }
        if (hasText(c.band())) {
            b.append(upper(c.band()));
        }
        if (hasText(c.bandRx())) {
            b.append(upper(c.bandRx()));
        }
        if (hasText(c.call())) {
            b.append(upper(c.call()));
        }
        if (c.freqMhz() != null && c.freqMhz().signum() > 0) {
            b.append(mhz(c.freqMhz()));
        }
        if (c.freqRxMhz() != null && c.freqRxMhz().signum() > 0) {
            b.append(mhz(c.freqRxMhz()));
        }
        if (hasText(c.mode())) {
            b.append(lotwMode(c.mode(), c.submode()));
        }
        String propMode = lotwPropMode(c);
        if (hasText(propMode)) {
            b.append(propMode);
        }
        b.append(c.qsoTimeUtc().format(QSO_DATE));
        b.append(c.qsoTimeUtc().format(QSO_TIME)).append('Z');
        if (hasText(c.satName())) {
            b.append(xyz.mlxkj.gbqlog.util.SatelliteNames.canonical(upper(c.satName())));
        }
        return b.toString().toUpperCase(Locale.ROOT);
    }

    /** SHA1withRSA + Base64，与 TQSL 的 signlog 一致 */
    static String sign(PrivateKey key, String signString) {
        try {
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(key);
            sig.update(signString.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(sig.sign()) + "\n";
        } catch (Exception e) {
            throw new IllegalStateException("LoTW 签名失败：" + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ 工具

    /** 每 64 字符断行，长度含换行符 */
    private static String wrapped(String base64WithNewline) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < base64WithNewline.length(); i += 64) {
            sb.append(base64WithNewline, i, Math.min(i + 64, base64WithNewline.length())).append('\n');
        }
        return sb.toString();
    }

    private static int wrappedLength(String base64WithNewline) {
        return wrapped(base64WithNewline).length();
    }

    /** 频率统一成 MHz 的十进制字符串（14.074 而不是 14.074000） */
    static String mhz(BigDecimal mhz) {
        BigDecimal v = mhz.stripTrailingZeros();
        if (v.scale() < 0) {
            v = v.setScale(0);
        }
        return v.toPlainString();
    }

    /**
     * TQSL 只认固定的模式枚举，个别 ADIF 模式需要映射。
     * 与 wavelog 的 mode_map 对齐，未命中时原样返回。
     */
    /** ARRL：填了卫星名就是卫星 QSO，PROP_MODE 必须为 SAT。 */
    static String lotwPropMode(Contact c) {
        if (c != null && hasText(c.propMode())) {
            return upper(c.propMode());
        }
        return c != null && hasText(c.satName()) ? "SAT" : null;
    }

    static String lotwMode(String mode, String submode) {
        String m = upper(mode);
        String sm = upper(submode);
        if (m == null) {
            return "";
        }
        return switch (m) {
            case "PKT" -> "PACKET";
            case "MFSK" -> switch (orEmpty(sm)) {
                case "FT4" -> "FT4";
                case "FST4" -> "FST4";
                case "MFSK16" -> "MFSK16";
                case "MFSK8" -> "MFSK8";
                case "Q65" -> "Q65";
                default -> "DATA";
            };
            case "PSK" -> switch (orEmpty(sm)) {
                case "PSK31", "BPSK31", "FSK31" -> "PSK31";
                case "PSK63", "BPSK63" -> "PSK63";
                case "PSK125", "BPSK125" -> "PSK125";
                default -> "PSK";
            };
            default -> m;
        };
    }

    private static String line(String tag, String value) {
        return tag(tag, value) + "\n";
    }

    private static String tag(String name, String value) {
        return "<" + name + ":" + value.getBytes(StandardCharsets.UTF_8).length + ">" + value;
    }

    private static byte[] gzip(byte[] data) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
                gz.write(data);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("压缩 tQ8 失败", e);
        }
    }

    /** 供测试构造联系人列表 */
    public static List<Contact> listOf(Contact... c) {
        List<Contact> l = new ArrayList<>();
        for (Contact x : c) {
            l.add(x);
        }
        return l;
    }

    /** 日期辅助（测试用） */
    public static LocalDate day(int y, int m, int d) {
        return LocalDate.of(y, m, d);
    }
}
