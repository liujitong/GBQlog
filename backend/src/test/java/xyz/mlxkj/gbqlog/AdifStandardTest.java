package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.util.AdifStandard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AdifStandardTest {

    @Test
    void normalizesEnumValues() {
        assertEquals("20m", AdifStandard.band(" 20M "));
        assertEquals("SSB", AdifStandard.mode("phone"));
        assertEquals("USB", AdifStandard.submode("usb"));
        assertEquals("Y", AdifStandard.qslStatus("yes", "N"));
        assertEquals("N", AdifStandard.qslStatus("no", "Y"));
        assertEquals("D", AdifStandard.via("H"));
        assertEquals("B", AdifStandard.via("bureau"));
        assertEquals("SAT", AdifStandard.propMode(null, "SO-50"));
        assertEquals("HE", AdifStandard.state("China", "河北省"));
        assertNull(AdifStandard.state("China", "中国香港"));
        assertEquals("ARISS", AdifStandard.satName("ISS (ZARYA)"));
    }
}