package com.rabi.matrimony;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
class AccountErasureService {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    AccountErasureService(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public void erase(UUID accountId) {
        if (jdbc.sql("SELECT id FROM accounts WHERE id = :id FOR UPDATE").param("id", accountId)
                .query(UUID.class).optional().isEmpty()) {
            return;
        }

        var profile = jdbc.sql("SELECT id FROM profiles WHERE account_id = :id FOR UPDATE")
                .param("id", accountId).query(UUID.class).optional();
        var auditTargets = new ArrayList<UUID>();
        auditTargets.add(accountId);
        if (profile.isPresent()) {
            auditTargets.addAll(prepareProfileErasure(profile.get()));
        }

        jdbc.sql("DELETE FROM admin_audit_log WHERE admin_account_id = :account AND target_id IS NULL")
                .param("account", accountId).update();
        jdbc.sql("""
                INSERT INTO identity_erasure_queue (session_id)
                SELECT provider_session_id FROM identity_verifications
                WHERE account_id = :account AND provider_session_id IS NOT NULL
                ON CONFLICT DO NOTHING
                """).param("account", accountId).update();
        jdbc.sql("DELETE FROM accounts WHERE id = :id").param("id", accountId).update();
        jdbc.sql("DELETE FROM admin_audit_log WHERE target_id IN (:targets)")
                .param("targets", auditTargets).update();
    }

    private List<UUID> prepareProfileErasure(UUID profile) {
        var chats = jdbc.sql("""
                SELECT id FROM interests
                WHERE status = 'ACCEPTED' AND (sender_profile_id = :profile OR receiver_profile_id = :profile)
                """).param("profile", profile).query(UUID.class).list();
        if (!chats.isEmpty()) {
            events.publishEvent(new ChatsErased(chats));
        }

        jdbc.sql("""
                INSERT INTO photo_erasure_queue (profile_id) VALUES (:profile)
                ON CONFLICT DO NOTHING
                """).param("profile", profile).update();
        return jdbc.sql("""
                SELECT id FROM profiles WHERE id = :profile
                UNION ALL SELECT id FROM photos WHERE profile_id = :profile
                UNION ALL SELECT id FROM reports WHERE reporter_profile_id = :profile OR reported_profile_id = :profile
                """).param("profile", profile).query(UUID.class).list();
    }

    record ChatsErased(List<UUID> chatIds) {}
}
