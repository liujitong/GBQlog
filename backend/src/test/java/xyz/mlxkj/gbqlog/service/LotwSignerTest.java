package xyz.mlxkj.gbqlog.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LoTW tQ8 构造测试。
 *
 * <p>核心手段：用私钥签出的结果再用**公钥验签**。只要字段顺序、编码、
 * 分隔符任何一处与 TQSL 不一致，验签都会失败 —— 这比只比对字符串可靠得多。</p>
 */
class LotwSignerTest {

    private static final Pattern SIGN = Pattern.compile("<SIGN_LOTW_V2\\.0:(\\d+):6>");
    private static final Pattern SIGNDATA = Pattern.compile("<SIGNDATA:(\\d+)>");

    private KeyPair keyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    /** 证书正文内容与签名无关，用一段固定 base64 代表即可 */
    private static String fakeCertPem() {
        String body = Base64.getEncoder().encodeToString("gbqlog-test-cert".getBytes(StandardCharsets.UTF_8));
        return "-----BEGIN CERTIFICATE-----\n" + body + "\n-----END CERTIFICATE-----\n";
    }

    private static LotwSigner.Contact contact() {
        return new LotwSigner.Contact(
                "BG8TFN", "15m", null, "FT8", null, null, null,
                new BigDecimal("21.074"), null,
                LocalDateTime.of(2026, 10, 18, 5, 53, 30));
    }

    private static String gunzip(byte[] gz) throws Exception {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("生成的 tQ8 是合法 gzip，且包含证书/台站/通联三类记录")
    void buildsWellFormedTq8() throws Exception {
        KeyPair kp = keyPair();
        LotwSigner.StationInfo station =
                new LotwSigner.StationInfo("BG2ABC/5", 318, "OL78WS", 44, 24, null, "江西", null);

        byte[] tq8 = LotwSigner.buildTq8(fakeCertPem(), kp.getPrivate(), station, List.of(contact()));
        assertTrue(tq8.length > 2 && (tq8[0] & 0xFF) == 0x1f && (tq8[1] & 0xFF) == 0x8b, "应为 gzip 头");

        String body = gunzip(tq8);
        assertTrue(body.startsWith("<TQSL_IDENT:54>TQSL"), "应以 TQSL 标识行开头");
        assertTrue(body.contains("<Rec_Type:5>tCERT"));
        assertTrue(body.contains("<Rec_Type:8>tSTATION"));
        assertTrue(body.contains("<Rec_Type:8>tCONTACT"));
        assertTrue(body.contains("<CALL:6>BG8TFN"));
        assertTrue(body.contains("<BAND:3>15M"), "波段应大写");
        assertTrue(body.contains("<MODE:3>FT8"));
        assertTrue(body.contains("<FREQ:6>21.074"), "频率应为 21.074 而非长尾小数");
        assertTrue(body.contains("<CN_PROVINCE:2>JX"), "中国实体应带 ADIF 省份代码");
    }

    @Test
    @DisplayName("签名可用公钥验签（证明字段顺序与 TQSL 一致）")
    void signatureVerifiesWithPublicKey() throws Exception {
        KeyPair kp = keyPair();
        LotwSigner.StationInfo station =
                new LotwSigner.StationInfo("BG2ABC/5", 318, "OL78WS", 44, 24, null, "江西", null);

        String body = gunzip(LotwSigner.buildTq8(fakeCertPem(), kp.getPrivate(), station, List.of(contact())));

        Matcher sm = SIGN.matcher(body);
        assertTrue(sm.find(), "应存在 <SIGN_LOTW_V2.0> 标签");
        int signLen = Integer.parseInt(sm.group(1));
        String signBlock = body.substring(sm.end(), sm.end() + signLen);
        // 段内每行不超过 64 字符
        for (String l : signBlock.split("\n")) {
            assertTrue(l.length() <= 64, "签名块每行不应超过 64 字符");
        }
        String base64 = signBlock.replace("\n", "");

        Matcher dm = SIGNDATA.matcher(body);
        assertTrue(dm.find(), "应存在 <SIGNDATA> 标签");
        // SIGNDATA 是记录内的最后一个字段，直接切到 <eor> 之前；
        // 不用字节长度切，因为 Java 的 substring 按字符计，遇到中文会错位。
        int dataEnd = body.indexOf("<eor>", dm.end());
        assertTrue(dataEnd > 0, "SIGNDATA 之后应紧跟 <eor>");
        String signString = body.substring(dm.end(), dataEnd).replaceAll("\n+$", "");
        assertEquals(Integer.parseInt(dm.group(1)), signString.getBytes(StandardCharsets.UTF_8).length,
                "SIGNDATA 声明长度应等于实际字节数");

        Signature verifier = Signature.getInstance("SHA1withRSA");
        verifier.initVerify(kp.getPublic());
        verifier.update(signString.getBytes(StandardCharsets.UTF_8));
        assertTrue(verifier.verify(Base64.getDecoder().decode(base64)),
                "签名必须能通过公钥验证，否则 LoTW 会判为无效");
    }

    @Test
    @DisplayName("签名串字段顺序与内容符合 TQSL 约定")
    void signStringMatchesTqslOrder() throws Exception {
        KeyPair kp = keyPair();
        LotwSigner.StationInfo station =
                new LotwSigner.StationInfo("BG2ABC/5", 318, "OL78WS", 44, 24, null, "江西", null);

        String expected = "JX"        // CN 省份代码（DXCC 318）
                + "24"                // CQ 区
                + "OL78WS"            // 网格
                + "44"                // ITU 区
                + "15M"               // 波段
                + "BG8TFN"            // 对方呼号
                + "21.074"            // 频率
                + "FT8"               // 模式
                + "2026-10-18"        // 日期
                + "05:53:30Z";        // 时间
        assertEquals(expected.toUpperCase(), LotwSigner.signString(station, contact()));

        String body = gunzip(LotwSigner.buildTq8(fakeCertPem(), kp.getPrivate(), station, List.of(contact())));
        Matcher dm = SIGNDATA.matcher(body);
        assertTrue(dm.find());
        assertTrue(body.contains("<SIGNDATA:" + dm.group(1) + ">" + expected.toUpperCase()));
    }

    @Test
    @DisplayName("非中国 DXCC 不应写入 CN_PROVINCE")
    void omitsProvinceForOtherDxcc() throws Exception {
        KeyPair kp = keyPair();
        LotwSigner.StationInfo japan =
                new LotwSigner.StationInfo("JA1ABC", 339, "PM95", 45, 25, null, "13", null);

        String body = gunzip(LotwSigner.buildTq8(fakeCertPem(), kp.getPrivate(), japan, List.of(contact())));
        assertFalse(body.contains("CN_PROVINCE"));
        assertTrue(body.contains("<JA_PREFECTURE:2>13"));
        // 日本实体的签名串顺序：CQ 区 + 网格 + ITU 区 + 都道府县
        assertTrue(LotwSigner.signString(japan, contact()).startsWith("25PM954513"));
    }

    @Test
    @DisplayName("TQSL 需要的模式映射")
    void mapsModesForTqsl() {
        assertEquals("PACKET", LotwSigner.lotwMode("PKT", null));
        assertEquals("FT4", LotwSigner.lotwMode("MFSK", "FT4"));
        assertEquals("DATA", LotwSigner.lotwMode("MFSK", "SOMETHING"));
        assertEquals("PSK31", LotwSigner.lotwMode("PSK", "BPSK31"));
        assertEquals("SSB", LotwSigner.lotwMode("ssb", null));
    }

    @Test
    @DisplayName("频率去掉无意义的尾随零")
    void formatsFrequency() {
        assertEquals("14.074", LotwSigner.mhz(new BigDecimal("14.0740")));
        assertEquals("21.074", LotwSigner.mhz(new BigDecimal("21.074")));
        assertEquals("3.573", LotwSigner.mhz(new BigDecimal("3.573000")));
    }
}
