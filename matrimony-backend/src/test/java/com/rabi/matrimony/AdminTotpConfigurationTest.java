package com.rabi.matrimony;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AdminTotpConfigurationTest {

    @Test
    void invalidAccountPlaceholderLeavesAdminSignInDisabled() {
        var id = UUID.randomUUID();
        var jdbc = mock(JdbcClient.class);
        var audit = mock(AdminAudit.class);
        String testSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertFalse(new AdminTotp("ACCOUNT_UUID=" + testSecret, jdbc, audit).configured(id));
        assertTrue(new AdminTotp(id + "=" + testSecret, jdbc, audit).configured(id));
    }
}
