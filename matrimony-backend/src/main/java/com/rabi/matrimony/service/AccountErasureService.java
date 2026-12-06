package com.rabi.matrimony.service;

import org.springframework.context.ApplicationEventPublisher;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class AccountErasureService {

    private final NativeQueries queries;
    private final ApplicationEventPublisher events;

    AccountErasureService(NativeQueries queries, ApplicationEventPublisher events) {
        this.queries = queries;
        this.events = events;
    }

    @Transactional
    public void erase(UUID accountId) {
        if (queries.one(UUID.class, "SELECT id FROM accounts WHERE id = :id FOR UPDATE",
                params("id", accountId)).isEmpty()) {
            return;
        }

        var profile = queries.one(UUID.class, "SELECT id FROM profiles WHERE account_id = :id FOR UPDATE",
                params("id", accountId));
        var auditTargets = new ArrayList<UUID>();
        auditTargets.add(accountId);
        if (profile.isPresent()) {
            auditTargets.addAll(prepareProfileErasure(profile.get()));
        }

        queries.update("DELETE FROM admin_audit_log WHERE admin_account_id = :account AND target_id IS NULL",
                params("account", accountId));
        queries.update("""
                INSERT INTO identity_erasure_queue (session_id)
                SELECT provider_session_id FROM identity_verifications
                WHERE account_id = :account AND provider_session_id IS NOT NULL
                ON CONFLICT DO NOTHING
                """,
                params("account", accountId));
        queries.update("DELETE FROM accounts WHERE id = :id",
                params("id", accountId));
        queries.update("DELETE FROM admin_audit_log WHERE target_id IN (:targets)",
                params("targets", auditTargets));
    }

    private List<UUID> prepareProfileErasure(UUID profile) {
        var chats = queries.rows(UUID.class, """
                SELECT id FROM interests
                WHERE status = 'ACCEPTED' AND (sender_profile_id = :profile OR receiver_profile_id = :profile)
                """,
                params("profile", profile));
        if (!chats.isEmpty()) {
            events.publishEvent(new ChatsErased(chats));
        }

        queries.update("""
                INSERT INTO photo_erasure_queue (profile_id) VALUES (:profile)
                ON CONFLICT DO NOTHING
                """,
                params("profile", profile));
        return queries.rows(UUID.class, """
                SELECT id FROM profiles WHERE id = :profile
                UNION ALL SELECT id FROM photos WHERE profile_id = :profile
                UNION ALL SELECT id FROM reports WHERE reporter_profile_id = :profile OR reported_profile_id = :profile
                """,
                params("profile", profile));
    }

    public record ChatsErased(List<UUID> chatIds) {}
}
