package xyz.mlxkj.gbqlog;

import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.util.SatelliteNames;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SatelliteNamesTest {

    @Test
    void mapsCelesTrakNamesToLotw() {
        assertEquals("ARISS", SatelliteNames.canonical("ISS (ZARYA)"));
        assertEquals("ARISS", SatelliteNames.canonical("ISS"));
        assertEquals("AO-73", SatelliteNames.canonical("FUNCUBE-1 (AO-73)"));
        assertEquals("SO-50", SatelliteNames.canonical("SAUDISAT 1C (SO-50)"));
        assertEquals("RS-44", SatelliteNames.canonical("RS-44 & BREEZE-KM R/B"));
        assertEquals("AO-91", SatelliteNames.canonical("RADFXSAT (FOX-1B)"));
        assertEquals("ARISS", SatelliteNames.canonical("ariss"));
        assertEquals("ARISS", SatelliteNames.canonical("ISS(ZARYA)"));
    }
}