package com.hmdp.utils;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Phase-2 delivery contract; runtime behaviour is covered by ShopCacheIntegrationTest. */
class ShopCacheDeliveryTest {
    @Test
    void durableCacheMigrationIsPackaged() {
        assertNotNull(getClass().getResource("/db/migration/V2__shop_cache_outbox.sql"),
                "shop changes need a durable outbox schema before cache delivery can run");
    }
}
