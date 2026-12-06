package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.integration.PhotoObjectStorage;
import com.rabi.matrimony.security.EmailCryptoService;

import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import jakarta.persistence.Tuple;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class AccountExportService {

    private final NativeQueries queries;
    private final EmailCryptoService crypto;
    private final PhotoObjectStorage storage;
    private final JsonMapper json;

    AccountExportService(NativeQueries queries, EmailCryptoService crypto, PhotoObjectStorage storage, JsonMapper json) {
        this.queries = queries;
        this.crypto = crypto;
        this.storage = storage;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var accounts = rows(accountId, """
                SELECT id, role, status, created_at, signup_ip::text AS signup_ip,
                       phone_verified_at, phone_verification_method
                FROM accounts WHERE id = :account
                """);
        if (accounts.isEmpty()) {
            throw new TrustFailure(HttpStatus.NOT_FOUND, "ACCOUNT_UNAVAILABLE", "This account is unavailable.");
        }
        var data = new LinkedHashMap<String, Object>();
        data.put("exportedAt", Instant.now());
        data.put("account", accounts.getFirst());
        data.put("privateDetails", rows(accountId, """
                SELECT email_encrypted, login_mobile_encrypted, contact_number_encrypted, verified_phone_encrypted
                FROM account_private WHERE account_id = :account
                """).stream().map(row -> {
                    var details = new LinkedHashMap<String, String>();
                    details.put("email", decrypt(row.get("email_encrypted")));
                    details.put("loginMobile", decrypt(row.get("login_mobile_encrypted")));
                    details.put("contactNumber", decrypt(row.get("contact_number_encrypted")));
                    details.put("verifiedPhone", decrypt(row.get("verified_phone_encrypted")));
                    return details;
                }).findFirst().orElse(null));
        data.put("consent", rows(accountId, """
                SELECT consent_version, consent_accepted, marriage_intent_confirmed, accepted_at
                FROM consents WHERE account_id = :account
                """));
        data.put("identityVerification", rows(accountId, """
                SELECT status, consent_version, consented_at, decided_at
                FROM identity_verifications WHERE account_id = :account ORDER BY consented_at
                """));
        data.put("profile", rows(accountId, """
                SELECT id, full_name, gender, date_of_birth, marital_status, height_cm, city, education,
                       occupation, annual_income, about_me, approval_status, review_confirmed, created_at, updated_at
                FROM profiles WHERE account_id = :account
                """).stream().findFirst().orElse(null));
        data.put("partnerPreferences", rows(accountId, """
                SELECT pref.preferred_gender, pref.min_age, pref.max_age, pref.min_height_cm, pref.max_height_cm,
                       pref.preferred_city, pref.preferred_education, pref.preferred_marital_status
                FROM partner_preferences pref JOIN profiles p ON p.id = pref.profile_id WHERE p.account_id = :account
                """).stream().findFirst().orElse(null));
        data.put("matchingSettings", rows(accountId, """
                SELECT s.birth_star, s.birth_pada, s.share_visits
                FROM matching_settings s JOIN profiles p ON p.id = s.profile_id WHERE p.account_id = :account
                """).stream().findFirst().orElse(null));
        data.put("shortlist", rows(accountId, """
                SELECT s.target_profile_id, s.saved_at
                FROM shortlisted_profiles s JOIN profiles p ON p.id = s.owner_profile_id
                WHERE p.account_id = :account ORDER BY s.saved_at
                """));
        var searches = queries.rows(ExportSearch.class, """
                SELECT id, name, CAST(filters AS text) AS filters, saved_at
                FROM saved_profile_searches WHERE account_id = :account ORDER BY saved_at
                """, params("account", accountId));
        data.put("savedSearches", searches.stream().map(search -> Map.of(
                "id", search.id(), "name", search.name(), "filters", json.readTree(search.filters()),
                "savedAt", search.savedAt())).toList());
        data.put("sharedProfileVisits", rows(accountId, """
                SELECT v.visited_profile_id, v.viewed_at
                FROM profile_visits v JOIN profiles p ON p.id = v.visitor_profile_id
                WHERE p.account_id = :account ORDER BY v.viewed_at
                """));
        data.put("contactSharingConsents", rows(accountId, """
                SELECT c.interest_id, c.channel, c.agreed_at, c.phone_verified_at
                FROM contact_sharing_consents c JOIN profiles p ON p.id = c.profile_id
                WHERE p.account_id = :account ORDER BY c.agreed_at
                """));
        data.put("testBilling", rows(accountId, """
                SELECT id, provider, state, place_of_supply, subtotal_paise, cgst_paise, sgst_paise, igst_paise,
                       total_paise, created_at, paid_at, access_until, refunded_at
                FROM billing_orders WHERE account_id = :account ORDER BY created_at
                """));
        data.put("interests", rows(accountId, """
                SELECT i.id, CASE WHEN i.sender_profile_id = p.id THEN 'SENT' ELSE 'RECEIVED' END AS direction,
                       i.status, i.created_at, i.responded_at
                FROM profiles p JOIN interests i ON p.id IN (i.sender_profile_id, i.receiver_profile_id)
                WHERE p.account_id = :account ORDER BY i.created_at
                """));
        data.put("sentMessages", rows(accountId, """
                SELECT m.id, m.interest_id, m.message_text, m.created_at
                FROM chat_messages m JOIN profiles p ON p.id = m.sender_profile_id
                WHERE p.account_id = :account ORDER BY m.created_at
                """));
        data.put("blocks", rows(accountId, """
                SELECT b.blocked_profile_id, b.created_at
                FROM blocks b JOIN profiles p ON p.id = b.blocker_profile_id WHERE p.account_id = :account
                """));
        data.put("reportsFiled", rows(accountId, """
                SELECT r.id, r.reason, r.description, r.status, r.created_at, r.reviewed_at
                FROM reports r JOIN profiles p ON p.id = r.reporter_profile_id WHERE p.account_id = :account
                """));
        var photos = queries.rows(ExportPhoto.class, """
                SELECT ph.id, ph.storage_key, ph.photo_type, ph.approval_status, ph.uploaded_at
                FROM photos ph JOIN profiles p ON p.id = ph.profile_id
                WHERE p.account_id = :account ORDER BY ph.uploaded_at, ph.id
                """,
                params("account", accountId));
        data.put("photos", photos.stream()
                .map(photo -> new PhotoDetails(photo.id(), photo.filename(), photo.photoType(),
                        photo.approvalStatus(), photo.uploadedAt())).toList());
        return new Snapshot(data, photos);
    }

    public void write(Snapshot snapshot, OutputStream output) throws IOException {
        try (var zip = new ZipOutputStream(output)) {
            writeEntry(zip, "account.json", json.writerWithDefaultPrettyPrinter().writeValueAsBytes(snapshot.data()));
            var unavailable = new ArrayList<String>();
            for (var photo : snapshot.photos()) {
                byte[] bytes;
                try {
                    bytes = storage.read(photo.storageKey());
                } catch (PhotoUploadException failure) {
                    unavailable.add(photo.filename());
                    continue;
                }
                writeEntry(zip, photo.filename(), bytes);
            }
            if (!unavailable.isEmpty()) {
                writeEntry(zip, "photos-unavailable.txt", ("Request a new export for these unavailable photos:\n"
                        + String.join("\n", unavailable)).getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private List<Map<String, Object>> rows(UUID account, String sql) {
        return queries.rows(Tuple.class, sql, params("account", account)).stream()
                .<Map<String, Object>>map(tuple -> {
                    var row = new LinkedHashMap<String, Object>();
                    tuple.getElements().forEach(column -> row.put(column.getAlias(), tuple.get(column)));
                    return row;
                }).toList();
    }

    private String decrypt(Object encrypted) {
        return encrypted instanceof String value ? crypto.decrypt(value) : null;
    }

    private record ExportSearch(UUID id, String name, String filters, OffsetDateTime savedAt) {}

    public record Snapshot(Map<String, Object> data, List<ExportPhoto> photos) {}
    record ExportPhoto(UUID id, String storageKey, String photoType, String approvalStatus, OffsetDateTime uploadedAt) {
        String filename() {
            return "photos/" + id + ("image/png".equals(photoType) ? ".png" : ".jpg");
        }
    }
    record PhotoDetails(UUID id, String file, String contentType, String approvalStatus, OffsetDateTime uploadedAt) {}
}
