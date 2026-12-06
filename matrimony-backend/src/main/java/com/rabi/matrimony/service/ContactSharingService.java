package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.ContactAgreement;
import com.rabi.matrimony.dto.response.ContactSharingResponse;
import com.rabi.matrimony.constants.ContactChannel;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.ProfileRepository;
import com.rabi.matrimony.security.EmailCryptoService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.nullable;
import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class ContactSharingService {
    private static final String EXCHANGE = """
            WITH pair AS (
                SELECT i.id AS interest_id, a.phone_verified_at AS phone_version, own_phone.email_hash AS email_version,
                       CASE WHEN :channel = 'EMAIL' THEN own_phone.email_encrypted IS NOT NULL AND own_phone.email_hash IS NOT NULL
                       ELSE a.phone_verified_at IS NOT NULL AND own_phone.verified_phone_encrypted IS NOT NULL
                           AND (a.phone_verification_method = 'TWILIO' OR :demo) END AS your_ready,
                       CASE WHEN :channel = 'EMAIL' THEN other_phone.email_encrypted IS NOT NULL AND other_phone.email_hash IS NOT NULL
                       ELSE b.phone_verified_at IS NOT NULL AND other_phone.verified_phone_encrypted IS NOT NULL
                           AND (b.phone_verification_method = 'TWILIO' OR :demo) END AS their_ready,
                       own_consent.profile_id IS NOT NULL AS you_agreed,
                       other_consent.profile_id IS NOT NULL AS they_agreed,
                       CASE WHEN :channel = 'EMAIL' THEN other_phone.email_encrypted
                            ELSE other_phone.verified_phone_encrypted END AS encrypted_contact
                FROM interests i
                JOIN profiles p ON p.id = :viewer JOIN accounts a ON a.id = p.account_id
                JOIN profiles other ON other.id = :other JOIN accounts b ON b.id = other.account_id
                LEFT JOIN account_private own_phone ON own_phone.account_id = a.id
                LEFT JOIN account_private other_phone ON other_phone.account_id = b.id
                LEFT JOIN contact_sharing_consents own_consent ON own_consent.interest_id = i.id
                    AND own_consent.profile_id = p.id AND own_consent.channel = :channel
                    AND (own_consent.phone_verified_at = a.phone_verified_at OR own_consent.email_hash = own_phone.email_hash)
                LEFT JOIN contact_sharing_consents other_consent ON other_consent.interest_id = i.id
                    AND other_consent.profile_id = other.id AND other_consent.channel = :channel
                    AND (other_consent.phone_verified_at = b.phone_verified_at OR other_consent.email_hash = other_phone.email_hash)
                WHERE LEAST(i.sender_profile_id, i.receiver_profile_id) = LEAST(:viewer, :other)
                  AND GREATEST(i.sender_profile_id, i.receiver_profile_id) = GREATEST(:viewer, :other)
                  AND i.status = 'ACCEPTED'
                  AND %s AND other.approval_status = 'APPROVED' AND b.status = 'ACTIVE' AND b.role = 'MEMBER'
                  AND %s
            )
            SELECT interest_id, phone_version, email_version, your_ready, their_ready,
                   your_ready AND you_agreed AS you_agreed,
                   their_ready AND they_agreed AS they_agreed,
                   CASE WHEN :reveal AND your_ready AND their_ready AND you_agreed AND they_agreed
                       THEN encrypted_contact END AS encrypted_contact
            FROM pair
            """.formatted(ProfileRepository.APPROVED_ACTIVE_MEMBER,
                    MemberSafetyService.visiblePair(":viewer", ":other"));

    private final NativeQueries queries;
    private final ApprovedMemberProfiles profiles;
    private final EmailCryptoService crypto;
    private final TrustVerificationService trust;
    private final BillingService billing;

    ContactSharingService(NativeQueries queries, ApprovedMemberProfiles profiles, EmailCryptoService crypto,
                          TrustVerificationService trust, BillingService billing) {
        this.queries = queries;
        this.profiles = profiles;
        this.crypto = crypto;
        this.trust = trust;
        this.billing = billing;
    }

    @Transactional(readOnly = true)
    public ContactSharingResponse state(UUID other) {
        UUID account = SecurityUtil.getCurrentAccountId();
        UUID viewer = profiles.requireViewer(account);
        var phone = exchange(viewer, other, ContactChannel.PHONE, false);
        var email = exchange(viewer, other, ContactChannel.EMAIL, false);
        return new ContactSharingResponse(phone.yourReady(), phone.theirReady(), phone.youAgreed(), phone.theyAgreed(),
                new ContactAgreement(email.yourReady(), email.theirReady(), email.youAgreed(), email.theyAgreed()),
                billing.hasPlus(account));
    }

    @Transactional
    public void agree(UUID other, ContactChannel channel) {
        UUID account = SecurityUtil.getCurrentAccountId();
        UUID viewer = profiles.requireViewer(account);
        MemberSafetyService.lockPair(queries, viewer, other);
        var exchange = exchange(viewer, other, channel, false);
        if (!(exchange.yourReady() && exchange.theirReady())) {
            throw MemberSafetyService.failure(HttpStatus.CONFLICT, channel == ContactChannel.PHONE
                            ? "VERIFIED_PHONE_REQUIRED" : "VERIFIED_EMAIL_REQUIRED",
                    "Both members need a verified " + channel.label() + " before sharing.");
        }
        queries.update("""
                INSERT INTO contact_sharing_consents (interest_id, profile_id, phone_verified_at, email_hash, channel)
                VALUES (:interest, :viewer, :phoneVersion, :emailVersion, :channel)
                ON CONFLICT (interest_id, profile_id, channel) DO UPDATE
                    SET phone_verified_at = EXCLUDED.phone_verified_at, email_hash = EXCLUDED.email_hash, agreed_at = now()
                    WHERE contact_sharing_consents.phone_verified_at IS DISTINCT FROM EXCLUDED.phone_verified_at
                       OR contact_sharing_consents.email_hash IS DISTINCT FROM EXCLUDED.email_hash
                """, params("interest", exchange.interestId(),
                        "viewer", viewer, "channel", channel.name(),
                        "phoneVersion", nullable(channel == ContactChannel.PHONE ? exchange.phoneVersion() : null, OffsetDateTime.class),
                        "emailVersion", nullable(channel == ContactChannel.EMAIL ? exchange.emailVersion() : null, String.class)));
    }

    @Transactional
    public void withdraw(UUID other, ContactChannel channel) {
        UUID account = SecurityUtil.getCurrentAccountId();
        UUID viewer = profiles.requireViewer(account);
        MemberSafetyService.lockPair(queries, viewer, other);
        UUID interest = exchange(viewer, other, channel, false).interestId();
        queries.update("DELETE FROM contact_sharing_consents WHERE interest_id = :interest AND profile_id = :viewer AND channel = :channel", params("interest", interest, "viewer", viewer, "channel", channel.name()));
    }

    public String reveal(UUID other, ContactChannel channel) {
        UUID account = SecurityUtil.getCurrentAccountId();
        var exchange = exchange(profiles.requireViewer(account), other, channel, true);
        if (!billing.hasPlus(account)) {
            throw BillingService.plusRequired("Matrimony Plus unlocks access to mutually shared contact details.");
        }
        if (exchange.encryptedContact() == null) {
            throw MemberSafetyService.failure(HttpStatus.FORBIDDEN, "MUTUAL_CONSENT_REQUIRED",
                    "Both members must agree to share their verified " + channel.label() + ".");
        }
        return crypto.decrypt(exchange.encryptedContact());
    }

    private Exchange exchange(UUID viewer, UUID other, ContactChannel channel, boolean reveal) {
        return queries.one(Exchange.class, EXCHANGE, params("viewer", viewer, "other", other, "reveal", reveal, "channel", channel.name(),
                        "demo", trust.demoEnabled()))
                .orElseThrow(() -> MemberSafetyService.failure(HttpStatus.NOT_FOUND, "CONTACT_SHARING_UNAVAILABLE",
                        "Contact sharing is available between members with an accepted interest."));
    }


    private record Exchange(UUID interestId, OffsetDateTime phoneVersion, String emailVersion, boolean yourReady,
                            boolean theirReady, boolean youAgreed, boolean theyAgreed, String encryptedContact) {}
}
