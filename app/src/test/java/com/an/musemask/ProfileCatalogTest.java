package com.an.musemask;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Test;

public class ProfileCatalogTest {

    /** Every carrier ICCID must carry a valid Luhn check digit. */
    @Test
    public void allCarrierIccidsPassLuhn() {
        for (ProfileCatalog.Carrier c : ProfileCatalog.CARRIERS) {
            assertTrue(c.name + " ICCID " + c.iccid + " fails Luhn",
                    ProfileCatalog.luhnValid(c.iccid));
            assertEquals(c.name + " ICCID length", 20, c.iccid.length());
            assertTrue(c.name + " ICCID prefix",
                    c.iccid.startsWith("89"));
        }
    }

    @Test
    public void luhnRejectsBadInput() {
        assertFalse(ProfileCatalog.luhnValid(null));
        assertFalse(ProfileCatalog.luhnValid(""));
        assertFalse(ProfileCatalog.luhnValid("8985400123456789012a"));
        // The pre-v1.0.8 CSL value had a wrong check digit.
        assertFalse(ProfileCatalog.luhnValid("89854001234567890124"));
        assertTrue(ProfileCatalog.luhnValid("89854001234567890122"));
    }

    /**
     * Corrupt assignment JSON must parse to null so callers
     * fall back to the seed assignments; a valid empty object
     * is respected as an empty map.
     */
    @Test
    public void corruptAppProfilesFallBackToSeed() {
        assertNull(ProfileCatalog.parseAppProfiles(null));
        assertNull(ProfileCatalog.parseAppProfiles("{not json"));
        assertNull(ProfileCatalog.parseAppProfiles("[1,2]"));
        Map<String, String> empty = ProfileCatalog.parseAppProfiles("{}");
        assertNotNull(empty);
        assertTrue(empty.isEmpty());

        // Non-US default so seed-vs-default is distinguishable.
        ProfileCatalog.Profile def = ProfileCatalog.HK_HONG_KONG;
        // Corrupt -> seed: Claude and dual-open stay on US.
        assertEquals(ProfileCatalog.US_LOS_ANGELES.id,
                ProfileCatalog.resolveProfile(def, null,
                        0, "com.anthropic.claude").id);
        assertEquals(ProfileCatalog.US_LOS_ANGELES.id,
                ProfileCatalog.resolveProfile(def, null,
                        999, "com.facebook.aura").id);
        // Valid empty map -> default profile wins.
        assertEquals(def.id,
                ProfileCatalog.resolveProfile(def, empty,
                        0, "com.anthropic.claude").id);
    }
}
