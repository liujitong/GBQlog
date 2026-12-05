package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.util.ChinaProvinces;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChinaProvincesTest {

    @Test
    void adifProvinceCodes() {
        assertEquals("JX", ChinaProvinces.adifCode("江西省"));
        assertEquals("JX", ChinaProvinces.adifCode("江西"));
        assertEquals("HE", ChinaProvinces.adifCode("河北省"));
        assertEquals("HE", ChinaProvinces.adifCode("Hebei"));
        assertEquals("BJ", ChinaProvinces.adifCode("北京"));
        assertEquals("HK", ChinaProvinces.adifCode("中国香港"));
        assertEquals(24, ChinaProvinces.chinaCqZone());
        assertEquals(44, ChinaProvinces.chinaItuZone());
    }
}