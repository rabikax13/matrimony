package com.rabi.matrimony.service;

import org.springframework.transaction.annotation.Isolation;
import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.MatchingDashboard;
import com.rabi.matrimony.dto.response.SavedSearch;
import com.rabi.matrimony.dto.response.ProfileVisit;
import com.rabi.matrimony.dto.response.SavedProfile;
import com.rabi.matrimony.dto.response.MatchingSettings;
import com.rabi.matrimony.dto.request.MatchingSettingsRequest;
import com.rabi.matrimony.dto.request.ProfileSearchRequest;
import com.rabi.matrimony.repository.MatchingSettingsRepository;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.ProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.nullable;
import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class MatchingService {
    private static final String VISIBLE_PROFILE = ProfileRepository.APPROVED_ACTIVE_MEMBER
            + " AND " + MemberSafetyService.visiblePair(":viewer", "p.id");
    private final NativeQueries queries;
    private final ApprovedMemberProfiles approved;
    private final JsonMapper json;
    private final BillingService billing;
    private final MatchingSettingsRepository matchingSettings;

    MatchingService(NativeQueries queries, ApprovedMemberProfiles approved, JsonMapper json, BillingService billing,
                    MatchingSettingsRepository matchingSettings) {
        this.queries = queries;
        this.approved = approved;
        this.json = json;
        this.billing = billing;
        this.matchingSettings = matchingSettings;
    }

    @Transactional(readOnly = true)
    public MatchingDashboard dashboard() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = approved.requireViewer(accountId);
        var shortlist = visibleShortlist(viewer);
        var visitors = queries.rows(ProfileVisit.class, """
                SELECT p.id AS profile_id, p.full_name, p.city, v.viewed_at
                FROM profile_visits v JOIN profiles p ON p.id = v.visitor_profile_id
                JOIN accounts a ON a.id = p.account_id
                JOIN matching_settings settings ON settings.profile_id = p.id AND settings.share_visits
                WHERE v.visited_profile_id = :viewer AND
                """ + VISIBLE_PROFILE + " ORDER BY v.viewed_at DESC, p.id", params("viewer", viewer));
        var searches = queries.rows(SavedSearchRow.class, """
                SELECT id, name, CAST(filters AS text) AS filters, saved_at FROM saved_profile_searches
                WHERE account_id = :account ORDER BY saved_at DESC, id
                """, params("account", accountId)).stream()
                .map(row -> new SavedSearch(row.id(), row.name(),
                        json.readValue(row.filters(), ProfileSearchRequest.class), row.savedAt()))
                .toList();
        return new MatchingDashboard(settings(viewer), shortlist, searches, visitors, billing.hasPlus(accountId));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<SavedProfile> shortlistForExport() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        if (!billing.hasPlus(accountId)) {
            throw BillingService.plusRequired("Shortlist export requires active Plus access.");
        }
        return visibleShortlist(approved.requireViewer(accountId));
    }

    private List<SavedProfile> visibleShortlist(UUID viewer) {
        return queries.rows(SavedProfile.class, """
                SELECT p.id AS profile_id, p.full_name, p.city, s.saved_at
                FROM shortlisted_profiles s JOIN profiles p ON p.id = s.target_profile_id
                JOIN accounts a ON a.id = p.account_id
                WHERE s.owner_profile_id = :viewer AND
                """ + VISIBLE_PROFILE + " ORDER BY s.saved_at DESC, p.id", params("viewer", viewer));
    }

    @Transactional
    public void saveSettings(MatchingSettingsRequest settings) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = approved.requireViewer(accountId);
        queries.update("""
                INSERT INTO matching_settings (profile_id, birth_star, birth_pada, share_visits)
                VALUES (:profile, :star, :pada, :share)
                ON CONFLICT (profile_id) DO UPDATE SET birth_star = EXCLUDED.birth_star, birth_pada = EXCLUDED.birth_pada,
                    share_visits = EXCLUDED.share_visits
                """, params("profile", viewer, "star", nullable(settings.birthStar(), Integer.class),
                        "pada", nullable(settings.birthPada(), Integer.class),
                        "share", settings.shareVisits()));
        if (!settings.shareVisits()) {
            queries.update("DELETE FROM profile_visits WHERE visitor_profile_id = :profile", params("profile", viewer));
        }
    }

    public MatchingSettings settings(UUID profile) {
        return matchingSettings.findValues(profile)
                .map(value -> new MatchingSettings(value.getBirthStar() == null ? null : value.getBirthStar().intValue(),
                        value.getBirthPada() == null ? null : value.getBirthPada().intValue(), value.getShareVisits()))
                .orElse(new MatchingSettings(null, null, false));
    }

    @Transactional
    public void shortlist(UUID target) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = approved.requireViewer(accountId);
        boolean eligible = queries.one(Boolean.class, """
                SELECT EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                    WHERE p.id = :target AND p.id <> :viewer AND
                """ + VISIBLE_PROFILE + ")", params("target", target, "viewer", viewer)).orElseThrow();
        if (!eligible) throw ApprovedMemberProfiles.unavailable();
        queries.update("""
                INSERT INTO shortlisted_profiles (owner_profile_id, target_profile_id)
                VALUES (:viewer, :target) ON CONFLICT DO NOTHING
                """, params("viewer", viewer, "target", target));
    }

    public boolean isShortlisted(UUID viewer, UUID target) {
        return queries.one(Boolean.class, """
                SELECT EXISTS (SELECT 1 FROM shortlisted_profiles
                    WHERE owner_profile_id = :viewer AND target_profile_id = :target)
                """, params("viewer", viewer, "target", target)).orElseThrow();
    }

    @Transactional
    public void removeShortlist(UUID target) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = approved.requireViewer(accountId);
        queries.update("DELETE FROM shortlisted_profiles WHERE owner_profile_id = :viewer AND target_profile_id = :target", params("viewer", viewer, "target", target));
    }

    @Transactional
    public void saveSearch(String name, ProfileSearchRequest filters) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        approved.requireViewer(accountId);
        var saved = filters.withoutPagination();
        ProfileSearchService.validate(saved);
        queries.update("""
                INSERT INTO saved_profile_searches (id, account_id, name, filters)
                VALUES (:id, :account, :name, CAST(:filters AS jsonb))
                ON CONFLICT (account_id, name) DO UPDATE SET filters = EXCLUDED.filters, saved_at = now()
                """, params("id", UUID.randomUUID(),
                        "account", accountId, "name", name.strip(),
                        "filters", json.writeValueAsString(saved)));
    }

    @Transactional
    public void removeSearch(UUID id) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        approved.requireViewer(accountId);
        queries.update("DELETE FROM saved_profile_searches WHERE id = :id AND account_id = :account", params("id", id, "account", accountId));
    }

    // The detail endpoint has already checked approval and visibility for this pair.
    @Transactional
    public void recordVisit(UUID viewer, UUID target) {
        queries.update("""
                INSERT INTO profile_visits (visitor_profile_id, visited_profile_id)
                SELECT profile_id, :target
                FROM matching_settings WHERE profile_id = :viewer AND share_visits FOR SHARE
                ON CONFLICT (visitor_profile_id, visited_profile_id) DO UPDATE SET viewed_at = now()
                """, params("viewer", viewer, "target", target));
    }

    private record SavedSearchRow(UUID id, String name, String filters, OffsetDateTime savedAt) {}
}
