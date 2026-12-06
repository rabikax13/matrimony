package com.rabi.matrimony.security;

import com.rabi.matrimony.service.AdminAudit;

import org.junit.jupiter.api.Test;
import com.rabi.matrimony.repository.AdminTotpUsageRepository;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AdminTotpConfigurationTest {

    @Test
    void invalidAccountPlaceholderLeavesAdminSignInDisabled() {
        var id = UUID.randomUUID();
        var usage = mock(AdminTotpUsageRepository.class);
        var audit = mock(AdminAudit.class);
        String testSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertFalse(new AdminTotp("ACCOUNT_UUID=" + testSecret, usage, audit).configured(id));
        assertTrue(new AdminTotp(id + "=" + testSecret, usage, audit).configured(id));
    }
}
