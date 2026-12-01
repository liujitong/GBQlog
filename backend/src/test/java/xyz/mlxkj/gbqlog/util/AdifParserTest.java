package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ADIF 解析器测试。
 *
 * <p>回归重点：现实中存在长度声明错误的导出器（TX-5DR 把频率声明成 9 字节），
 * 解析器必须容错，否则频率与波段会整列丢失。</p>
 */
class AdifParserTest {

    @Test
    @DisplayName("表头被跳过，只返回记录")
    void skipsHeader() {
        String adif = "TX-5DR Log File\n"
                + "<ADIF_VER:5>3.1.4\n"
                + "<PROGRAMID:6>TX-5DR\n"
                + "<EOH>\n\n"
                + "<CALL:6>BG8TFN<QSO_DATE:8>20261018<TIME_ON:6>055330<EOR>\n";
        List<Map<String, String>> rows = AdifParser.parse(adif);
        assertEquals(1, rows.size());
        assertEquals("BG8TFN", rows.get(0).get("CALL"));
        assertEquals("20261018", rows.get(0).get("QSO_DATE"));
        assertEquals("055330", rows.get(0).get("TIME_ON"));
    }

    @Test
    @DisplayName("长度声明偏大时不应吞掉后续标签（TX-5DR 的 FREQ:9）")
    void toleratesOverstatedLength() {
        String adif = "<EOH>\n\n"
                + "<CALL:6>BG8TFN<FREQ:9>21.074<BAND:3>15m<MODE:3>FT8<EOR>\n";
        Map<String, String> r = AdifParser.parse(adif).get(0);

        // 关键断言：频率必须解析出来，而不是变成 "21.074<BA"
        assertEquals("21.074", r.get("FREQ"));
        // 关键断言：紧随其后的 BAND 不能被吃掉
        assertEquals("15m", r.get("BAND"));
        assertEquals("FT8", r.get("MODE"));
        assertEquals("BG8TFN", r.get("CALL"));
        // 不应产生 "ND" 这类被截断出来的伪标签
        assertFalse(r.containsKey("ND"), "不应出现被截断的伪标签 ND");
    }

    @Test
    @DisplayName("长度声明偏小时只读取声明长度，余下内容被跳过")
    void toleratesUnderstatedLength() {
        String adif = "<EOH>\n\n<CALL:6>BG8TFN<NAME:3>ABCDEF<EOR>\n";
        Map<String, String> r = AdifParser.parse(adif).get(0);
        assertEquals("ABC", r.get("NAME"));
        assertEquals("BG8TFN", r.get("CALL"));
    }

    @Test
    @DisplayName("多字节字符按字节长度截取")
    void handlesMultibyteValues() {
        // "良好" = 6 字节
        String adif = "<EOH>\n\n<CALL:5>JA1AB<COMMENT:6>良好<BAND:3>20m<EOR>\n";
        Map<String, String> r = AdifParser.parse(adif).get(0);
        assertEquals("良好", r.get("COMMENT"));
        assertEquals("20m", r.get("BAND"));
    }

    @Test
    @DisplayName("多条记录按 EOR 正确切分")
    void parsesMultipleRecords() {
        String adif = "<EOH>\n\n"
                + "<CALL:5>JA1AB<BAND:3>20m<EOR>\n"
                + "<CALL:6>BG8TFN<BAND:3>15m<EOR>\n";
        List<Map<String, String>> rows = AdifParser.parse(adif);
        assertEquals(2, rows.size());
        assertEquals("JA1AB", rows.get(0).get("CALL"));
        assertEquals("BG8TFN", rows.get(1).get("CALL"));
    }

    @Test
    @DisplayName("没有 <EOH> 的裸记录也要解析出来")
    void parsesRecordsWithoutHeader() {
        // WLGate / 手写 curl / 部分手机 App 会直接发字段，不写 <EOH>。
        // 若把 EOR 之前的字段一律当表头丢弃，会出现「导入成功但 0 条入库」。
        String adif = "<CALL:6>JA1ABC <QSO_DATE:8>20261022 <TIME_ON:6>052500 "
                + "<BAND:3>20m <MODE:3>FT8 <EOR>";
        List<Map<String, String>> rows = AdifParser.parse(adif);
        assertEquals(1, rows.size(), "无 EOH 的裸记录必须算一条");
        assertEquals("JA1ABC", rows.get(0).get("CALL"));
        assertEquals("20261022", rows.get(0).get("QSO_DATE"));
        assertEquals("20m", rows.get(0).get("BAND"));

        // 多条裸记录：靠 EOR 切分
        String multi = "<CALL:6>JA1ABC<BAND:3>20m<EOR><CALL:6>BG8TFN<BAND:3>15m<EOR>";
        List<Map<String, String>> many = AdifParser.parse(multi);
        assertEquals(2, many.size());
        assertEquals("BG8TFN", many.get(1).get("CALL"));
    }

    @Test
    @DisplayName("长度越界或末尾残缺时不抛异常")
    void doesNotThrowOnTruncatedInput() {
        String adif = "<EOH>\n\n<CALL:6>BG8TFN<COMMENT:9999>tail";
        List<Map<String, String>> rows = AdifParser.parse(adif);
        assertEquals(1, rows.size());
        assertEquals("BG8TFN", rows.get(0).get("CALL"));
        assertTrue(rows.get(0).containsKey("COMMENT"));
    }
}
