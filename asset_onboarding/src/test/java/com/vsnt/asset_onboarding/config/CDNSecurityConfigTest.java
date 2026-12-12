package com.vsnt.asset_onboarding.config;

import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CDNSecurityConfigTest {

    @Test
    void joinsBaseUrlAndPathWithASingleSlash() {
        assertEquals(
                "https://cdn.example.com/keys/6802_.key",
                CDNSecurityConfig.joinResourceUrl("https://cdn.example.com/", "keys/6802_.key")
        );
        assertEquals(
                "https://cdn.example.com/keys/6802_.key",
                CDNSecurityConfig.joinResourceUrl("https://cdn.example.com", "keys/6802_.key")
        );
        assertEquals(
                "https://cdn.example.com/keys/6802_.key",
                CDNSecurityConfig.joinResourceUrl("https://cdn.example.com", "/keys/6802_.key")
        );
    }

    @Test
    void rejectsMissingBaseUrlInsteadOfProducingARelativeUrl() {
        InternalServerError nullBase =
                assertThrows(InternalServerError.class,
                        () -> CDNSecurityConfig.joinResourceUrl(null, "keys/6802_.key"));
        InternalServerError blankBase =
                assertThrows(InternalServerError.class,
                        () -> CDNSecurityConfig.joinResourceUrl("  ", "keys/6802_.key"));

        assertTrue(nullBase.getMessage().contains("CDN_RESOURCE_URL"), nullBase.getMessage());
        assertTrue(blankBase.getMessage().contains("CDN_RESOURCE_URL"), blankBase.getMessage());
    }
}
