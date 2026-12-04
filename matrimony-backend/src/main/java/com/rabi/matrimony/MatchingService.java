package com.rabi.matrimony;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
class MatchingService {
    private static final String VISIBLE_PROFILE = ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER
            + " AND " + MemberSafetyService.visiblePair(":viewer", "p.id");
    private final JdbcClient jdbc;
    private final ApprovedMemberProfiles approved;
    private final JsonMapper json;
    private final BillingService billing;

    MatchingService(JdbcClient jdbc, ApprovedMemberProfiles approved, JsonMapper json, BillingService billing) {
        this.jdbc = jdbc;
        this.approved = approved;
        this.json = json;
        this.billing = billing;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(UUID accountId) {
        UUID viewer = approved.requireViewer(accountId);
        var shortlist = visibleShortlist(viewer);
        var visitors = jdbc.sql("""
                SELECT p.id AS profile_id, p.full_name, p.city, v.viewed_at
                FROM profile_visits v JOIN profiles p ON p.id = v.visitor_profile_id
                JOIN accounts a ON a.id = p.account_id
                JOIN matching_settings settings ON settings.profile_id = p.id AND settings.share_visits
                WHERE v.visited_profile_id = :viewer AND
                """ + VISIBLE_PROFILE + " ORDER BY v.viewed_at DESC, p.id")
                .param("viewer", viewer).query(Visitor.class).list();
        var searches = jdbc.sql("""
                SELECT id, name, filters::text AS filters, saved_at FROM saved_profile_searches
                WHERE account_id = :account ORDER BY saved_at DESC, id
                """).param("account", accountId).query((rs, row) -> new SavedSearch(
                        rs.getObject("id", UUID.class), rs.getString("name"),
                        json.readValue(rs.getString("filters"), ProfileSearchRequest.class),
                        rs.getObject("saved_at", OffsetDateTime.class))).list();
        return new Dashboard(settings(viewer), shortlist, searches, visitors, billing.hasPlus(accountId));
    }

    List<SavedProfile> shortlistForExport(UUID accountId) {
        return visibleShortlist(approved.requireViewer(accountId));
    }

    private List<SavedProfile> visibleShortlist(UUID viewer) {
        return jdbc.sql("""
                SELECT p.id AS profile_id, p.full_name, p.city, s.saved_at
                FROM shortlisted_profiles s JOIN profiles p ON p.id = s.target_profile_id
                JOIN accounts a ON a.id = p.account_id
                WHERE s.owner_profile_id = :viewer AND
                """ + VISIBLE_PROFILE + " ORDER BY s.saved_at DESC, p.id")
                .param("viewer", viewer).query(SavedProfile.class).list();
    }

    @Transactional
    public void saveSettings(UUID accountId, Settings settings) {
        UUID viewer = approved.requireViewer(accountId);
        jdbc.sql("""
                INSERT INTO matching_settings (profile_id, birth_star, birth_pada, share_visits)
                VALUES (:profile, :star, :pada, :share)
                ON CONFLICT (profile_id) DO UPDATE SET birth_star = EXCLUDED.birth_star, birth_pada = EXCLUDED.birth_pada,
                    share_visits = EXCLUDED.share_visits
                """).param("profile", viewer).param("star", settings.birthStar())
                .param("pada", settings.birthPada()).param("share", settings.shareVisits()).update();
        if (!settings.shareVisits()) {
            jdbc.sql("DELETE FROM profile_visits WHERE visitor_profile_id = :profile").param("profile", viewer).update();
        }
    }

    Settings settings(UUID profile) {
        return jdbc.sql("SELECT birth_star, birth_pada, share_visits FROM matching_settings WHERE profile_id = :profile")
                .param("profile", profile).query(Settings.class).optional().orElse(new Settings(null, null, false));
    }

    @Transactional
    public void shortlist(UUID accountId, UUID target) {
        UUID viewer = approved.requireViewer(accountId);
        boolean eligible = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                    WHERE p.id = :target AND p.id <> :viewer AND
                """ + VISIBLE_PROFILE + ")")
                .param("target", target).param("viewer", viewer).query(Boolean.class).single();
        if (!eligible) throw ApprovedMemberProfiles.unavailable();
        jdbc.sql("""
                INSERT INTO shortlisted_profiles (owner_profile_id, target_profile_id)
                VALUES (:viewer, :target) ON CONFLICT DO NOTHING
                """).param("viewer", viewer).param("target", target).update();
    }

    boolean isShortlisted(UUID viewer, UUID target) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM shortlisted_profiles
                    WHERE owner_profile_id = :viewer AND target_profile_id = :target)
                """).param("viewer", viewer).param("target", target).query(Boolean.class).single();
    }

    void removeShortlist(UUID accountId, UUID target) {
        UUID viewer = approved.requireViewer(accountId);
        jdbc.sql("DELETE FROM shortlisted_profiles WHERE owner_profile_id = :viewer AND target_profile_id = :target")
                .param("viewer", viewer).param("target", target).update();
    }

    void saveSearch(UUID accountId, String name, ProfileSearchRequest filters) {
        approved.requireViewer(accountId);
        var saved = filters.withoutPagination();
        ProfileSearchService.validate(saved);
        jdbc.sql("""
                INSERT INTO saved_profile_searches (id, account_id, name, filters)
                VALUES (:id, :account, :name, CAST(:filters AS jsonb))
                ON CONFLICT (account_id, name) DO UPDATE SET filters = EXCLUDED.filters, saved_at = now()
                """).param("id", UUID.randomUUID()).param("account", accountId).param("name", name.strip())
                .param("filters", json.writeValueAsString(saved)).update();
    }

    void removeSearch(UUID accountId, UUID id) {
        approved.requireViewer(accountId);
        jdbc.sql("DELETE FROM saved_profile_searches WHERE id = :id AND account_id = :account")
                .param("id", id).param("account", accountId).update();
    }

    // The detail endpoint has already checked approval and visibility for this pair.
    void recordVisit(UUID viewer, UUID target) {
        jdbc.sql("""
                INSERT INTO profile_visits (visitor_profile_id, visited_profile_id)
                SELECT profile_id, :target
                FROM matching_settings WHERE profile_id = :viewer AND share_visits FOR SHARE
                ON CONFLICT (visitor_profile_id, visited_profile_id) DO UPDATE SET viewed_at = now()
                """).param("viewer", viewer).param("target", target).update();
    }

    record Settings(@Min(1) @Max(27) Integer birthStar, @Min(1) @Max(4) Integer birthPada, boolean shareVisits) {
        @AssertTrue(message = "Choose both the birth star and its pada, or clear both.")
        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean isBirthDetailsComplete() {
            return (birthStar == null) == (birthPada == null);
        }
    }
    record SavedProfile(UUID profileId, String fullName, String city, OffsetDateTime savedAt) {}
    record Visitor(UUID profileId, String fullName, String city, OffsetDateTime viewedAt) {}
    record SavedSearch(UUID id, String name, ProfileSearchRequest filters, OffsetDateTime savedAt) {}
    record Dashboard(Settings settings, List<SavedProfile> shortlist, List<SavedSearch> savedSearches, List<Visitor> visitors,
                     boolean shortlistExportAvailable) {}
}
