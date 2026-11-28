package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DemoCatalogCoordsTest {

    @Test
    public void knownCityReturnsItsCoordinates() {
        assertArrayEquals(new double[]{35.6762, 139.6503}, DemoCatalog.coordsOrNull("Tokyo"), 0.0);
    }

    @Test
    public void lookupIgnoresCaseAndSurroundingWhitespace() {
        assertArrayEquals(new double[]{14.5995, 120.9842}, DemoCatalog.coordsOrNull("  manila "), 0.0);
        assertNotNull(DemoCatalog.coordsOrNull("TOKYO"));
    }

    @Test
    public void unknownBlankOrNullCityReturnsNull() {
        assertNull(DemoCatalog.coordsOrNull("Atlantis"));
        assertNull(DemoCatalog.coordsOrNull(""));
        assertNull(DemoCatalog.coordsOrNull("   "));
        assertNull(DemoCatalog.coordsOrNull(null));
    }

    @Test
    public void existingLatLngStillFallBackToManila() {
        assertEquals(DemoCatalog.City.MANILA.lat, DemoCatalog.lat("Atlantis"), 0.0);
        assertEquals(DemoCatalog.City.MANILA.lng, DemoCatalog.lng("Atlantis"), 0.0);
    }
}
