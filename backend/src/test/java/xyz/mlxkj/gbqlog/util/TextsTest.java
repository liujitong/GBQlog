package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 字符串工具。
 *
 * <p>语义刻意不对称：{@code upper/lower/trim} 遇到空白返回 <b>null</b>（便于落库统一成 NULL），
 * {@code orEmpty} 返回空串（便于拼字符号）。混用会导致 DB 里同时出现 {@code ''} 和 {@code NULL}
 * 两种"没有值"，从而使 {@code WHERE band = ''} 之类的查询漏数据，所以这里用断言钉死。</p>
 */
class TextsTest {

    @Test
    @DisplayName("空白判定")
    void hasText() {
        assertTrue(Texts.hasText("a"));
        assertTrue(Texts.hasText(" BG2ABC "));
        assertFalse(Texts.hasText(null));
        assertFalse(Texts.hasText(""));
        assertFalse(Texts.hasText("   "));
        assertFalse(Texts.hasText("\t\n"));
    }

    @Test
    @DisplayName("规范化后空白转 null")
    void normalizeToNull() {
        assertEquals("BG2ABC", Texts.upper(" bg2abc "));
        assertEquals("ft8", Texts.lower(" FT8 "));
        assertEquals("示例城市", Texts.trim("  示例城市  "));
        assertNull(Texts.upper("  "));
        assertNull(Texts.lower(null));
        assertNull(Texts.trim(""));
    }

    @Test
    @DisplayName("土耳其语 I 问题：必须用 Locale.ROOT")
    void localeIndependent() {
        // 用默认 Locale 在土耳其环境下 "i".toUpperCase() 会得到 'İ'，破坏呼号与波段匹配
        assertEquals("I", Texts.upper("i"));
        assertEquals("DIGI", Texts.upper("digi"));
    }

    @Test
    @DisplayName("默认值与空串")
    void defaults() {
        assertEquals("", Texts.orEmpty(null));
        assertEquals("x", Texts.orEmpty("x"));
        assertEquals("N/A", Texts.nvl(null, "N/A"));
        assertEquals("N/A", Texts.nvl("  ", "N/A"));
        assertEquals("40m", Texts.nvl("40m", "N/A"));
    }

    @Test
    @DisplayName("按列宽截断")
    void truncate() {
        assertEquals("abc", Texts.truncate("abc", 5));
        assertEquals("abcde", Texts.truncate("abcdefgh", 5));
        assertEquals("", Texts.truncate("abc", 0));
        assertNull(Texts.truncate(null, 5));
        // trimTo：先 trim 再截断，空白整体返回 null
        assertEquals("abc", Texts.trimTo("  abcdef  ", 3));
        assertNull(Texts.trimTo("   ", 3));
    }

    @Test
    @DisplayName("前后缀规范化：自动补斜杠、大小写统一")
    void affixNormalize() {
        assertEquals("5/", Texts.normalizePrefix("5"));
        assertEquals("5/", Texts.normalizePrefix("5/"));
        assertEquals("BG/", Texts.normalizePrefix(" bg "));
        assertNull(Texts.normalizePrefix(null));
        assertNull(Texts.normalizePrefix("  "));

        assertEquals("/5", Texts.normalizeSuffix("5"));
        assertEquals("/5", Texts.normalizeSuffix("/5"));
        assertEquals("/P", Texts.normalizeSuffix(" p "));
        assertNull(Texts.normalizeSuffix(null));
    }

    @Test
    @DisplayName("拼完整呼号：只有本体时不加任何符号")
    void composeCallsign() {
        // 关键回归点：日志簿名就是呼号本体，不能多出斜杠
        assertEquals("BG2ABC", Texts.composeCallsign("bg2abc", null, null));
        assertEquals("BG2ABC", Texts.composeCallsign("bg2abc", "", "  "));
        assertEquals("BG2ABC/5", Texts.composeCallsign("bg2abc", null, "5"));
        assertEquals("5/BG2ABC", Texts.composeCallsign("bg2abc", "5", null));
        assertEquals("5/BG2ABC/P", Texts.composeCallsign("bg2abc", "5", "p"));
    }

    @Test
    @DisplayName("从完整呼号剥出本体与后缀")
    void splitFullCallsign() {
        assertEquals("BG2ABC", Texts.baseCallsign("BG2ABC/5"));
        assertEquals("/5", Texts.suffixOf("BG2ABC/5"));
        assertEquals("BG2ABC", Texts.baseCallsign("bg2abc"));
        assertNull(Texts.suffixOf("BG2ABC"));
        assertNull(Texts.baseCallsign(null));

        Callsigns.Affix affix = Callsigns.of("BG2ABC/5");
        assertEquals("BG2ABC", affix.base());
        assertEquals("/5", affix.suffix());
        assertEquals("BG2ABC/5", affix.full());
    }
}
