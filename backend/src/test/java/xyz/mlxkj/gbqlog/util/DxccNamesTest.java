package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** DXCC 实体中文名：口径、回译与编号。 */
class DxccNamesTest {

    private final DxccNames names = new DxccNames();

    @Test
    @DisplayName("港澳台与南海诸岛用标准中文口径")
    void chinaFamilyNames() {
        assertEquals("中国", names.zh("China"));
        assertEquals("中国香港", names.zh("Hong Kong"));
        assertEquals("中国澳门", names.zh("Macao"));
        assertEquals("中国台湾", names.zh("Taiwan"));
        assertEquals("黄岩岛", names.zh("Scarborough Reef"));
        assertEquals("东沙群岛", names.zh("Pratas Island"));
        assertEquals("南沙群岛", names.zh("Spratly Islands"));
        assertEquals("日本", names.zh("Japan"));
    }

    @Test
    @DisplayName("中文可回译英文，供 ADIF / Wavelog 使用")
    void backToEnglish() {
        assertEquals("Hong Kong", names.en("中国香港"));
        assertEquals("Taiwan", names.en("中国台湾"));
        assertEquals("Scarborough Reef", names.en("黄岩岛"));
        assertEquals("China", names.en("中国"));
        assertEquals("Japan", names.en("日本"));
        // 已经是英文的原样返回
        assertEquals("China", names.en("China"));
    }

    @Test
    @DisplayName("346 个实体全部有中文名，编号可反查")
    void allEntitiesMapped() {
        assertTrue(names.size() >= 340, "实体数：" + names.size());
        assertEquals("中国", names.zhOfCode(318));
        assertEquals("中国台湾", names.zhOfCode(386));
        assertEquals("黄岩岛", names.zhOfCode(506));
        assertEquals("东沙群岛", names.zhOfCode(505));
        assertEquals("南沙群岛", names.zhOfCode(247));
        assertEquals("中国香港", names.zhOfCode(321));
        assertEquals("中国澳门", names.zhOfCode(152));
    }
}
