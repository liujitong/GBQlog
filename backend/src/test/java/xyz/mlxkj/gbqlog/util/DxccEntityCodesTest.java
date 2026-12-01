package xyz.mlxkj.gbqlog.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DXCC 实体编号表。
 *
 * <p>这张表存在的理由：{@code cty.dat} <b>没有</b> DXCC 编号，而 ADIF 的 {@code <DXCC>}、
 * LoTW 上传和 Wavelog 的 {@code dxcc_id} 都要 ARRL 编号。下面这些数字是硬事实，
 * 改动前先对一遍 ARRL 官方 DXCC 列表（改错了会让所有导出数据的奖状统计失真）。</p>
 */
class DxccEntityCodesTest {

    @Test
    @DisplayName("主要实体编号正确")
    void knownEntities() {
        assertEquals(339, DxccEntityCodes.of("Japan"));
        assertEquals(318, DxccEntityCodes.of("China"), "中国大陆全境只有 318 一个实体");
        assertEquals(386, DxccEntityCodes.of("Taiwan"));
        assertEquals(321, DxccEntityCodes.of("Hong Kong"));
        assertEquals(152, DxccEntityCodes.of("Macao"));
        assertEquals(291, DxccEntityCodes.of("United States"));
        assertEquals(15, DxccEntityCodes.of("Asiatic Russia"));
        assertEquals(223, DxccEntityCodes.of("England"));
        assertEquals(279, DxccEntityCodes.of("Scotland"));
        assertEquals(248, DxccEntityCodes.of("Italy"));
    }

    @Test
    @DisplayName("同一实体的分区变体映射到同一个编号")
    void zoneVariants() {
        // cty.dat 把 CQ 分区不同的同一 DXCC 实体单独列行，编号必须一致
        assertEquals(248, DxccEntityCodes.of("Sicily"), "Sicily 属 Italy 248");
        assertEquals(248, DxccEntityCodes.of("African Italy"));
        assertEquals(279, DxccEntityCodes.of("Shetland Islands"), "设得兰属 Scotland 279");
        // 俄罗期是三个独立实体，别写成一个：亚俄 15、欧俄 54、加里宁格勒 126
        assertEquals(54, DxccEntityCodes.of("European Russia"));
        assertEquals(126, DxccEntityCodes.of("Kaliningrad"));
    }

    @Test
    @DisplayName("南海三实体是独立 DXCC 编号，未被中国吞掉")
    void southChinaSeaEntities() {
        assertEquals(247, DxccEntityCodes.of("Spratly Islands"));
        assertEquals(505, DxccEntityCodes.of("Pratas Island"));
        assertEquals(506, DxccEntityCodes.of("Scarborough Reef"));
    }

    @Test
    @DisplayName("别名与大小写不敏感")
    void aliases() {
        assertEquals(318, DxccEntityCodes.of("中国"), "中文实体名要能查到");
        assertEquals(386, DxccEntityCodes.of("中国台湾"));
        assertEquals(152, DxccEntityCodes.of("Macau"), "历史数据里存在 Macau 写法");
        assertEquals(291, DxccEntityCodes.of("United States of America"));
        assertEquals(339, DxccEntityCodes.of("  japan  "));
    }

    @Test
    @DisplayName("未知实体返回 null，由调用方决定退化方式")
    void unknown() {
        assertNull(DxccEntityCodes.of("Atlantis"));
        assertNull(DxccEntityCodes.of(""));
        assertNull(DxccEntityCodes.of(null));
    }

    @Test
    @DisplayName("资源表装载完整")
    void tableLoaded() {
        assertTrue(DxccEntityCodes.size() >= 340,
                "ARRL DXCC 实体约 340 个，装载数明显偏少说明资源文件没打进包里");
        assertNotNull(DxccEntityCodes.of("Antarctica"));
    }
}
