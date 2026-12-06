package com.rabi.matrimony.service;

import com.rabi.matrimony.controller.ContactNumberController;
import com.rabi.matrimony.controller.ProfileController;
import com.rabi.matrimony.utils.ProfileHeight;
import com.rabi.matrimony.security.EmailCryptoService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
@Transactional
class ProfileIntegrationTest {

    private static final String PATH = "/api/profiles/me";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EmailCryptoService crypto;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void enforcesBothAgeBoundariesOnCreationAndUpdate() throws Exception {
        var woman = member();
        var man = member();
        var today = LocalDate.now(ProfileService.AGE_ZONE);
        var femaleCutoff = today.minusYears(18);
        var maleCutoff = today.minusYears(21);

        mvc.perform(post(PATH).with(woman).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika", "FEMALE", femaleCutoff.plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.dateOfBirth[0]").value("You must be at least 18 years old."));
        mvc.perform(post(PATH).with(man).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", maleCutoff.plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.dateOfBirth[0]").value("You must be at least 21 years old."));

        mvc.perform(post(PATH).with(woman).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika", "FEMALE", femaleCutoff)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", PATH))
                .andExpect(jsonPath("$.dateOfBirth").value(femaleCutoff.toString()));
        mvc.perform(post(PATH).with(man).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", maleCutoff)))
                .andExpect(status().isCreated());

        mvc.perform(put(PATH).with(woman).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika", "MALE", femaleCutoff)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.dateOfBirth[0]").value("You must be at least 21 years old."));
        mvc.perform(put(PATH).with(man).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", today.plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.dateOfBirth[0]").exists());
        mvc.perform(get(PATH).with(woman)).andExpect(jsonPath("$.gender").value("FEMALE"));
    }

    @Test
    void requiresSessionAndCsrfAndRestrictsWritesToTheCurrentAccount() throws Exception {
        var first = member();
        var second = member();
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        var firstProfile = profile("Anika", "FEMALE", birthDate);

        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).with(first).contentType(MediaType.APPLICATION_JSON).content(firstProfile))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(firstProfile))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").doesNotExist())
                .andExpect(jsonPath("$.approvalStatus").value("DRAFT"))
                .andExpect(jsonPath("$.reviewConfirmed").value(false));
        mvc.perform(post(PATH).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(firstProfile))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROFILE_ALREADY_EXISTS"));

        mvc.perform(get(PATH).with(second)).andExpect(status().isNotFound());
        mvc.perform(put(PATH).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", birthDate)))
                .andExpect(status().isNotFound());
        mvc.perform(put(PATH).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika N", "FEMALE", birthDate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Anika N"));
        mvc.perform(get(PATH).with(first)).andExpect(jsonPath("$.fullName").value("Anika N"));
    }

    @Test
    void savesAndUpdatesOnlyTheMembersOwnPreferences() throws Exception {
        String preferences = "/api/preferences/me";
        UUID firstId = privateAccount();
        UUID secondId = privateAccount();
        var first = user(firstId.toString()).roles("MEMBER");
        var second = user(secondId.toString()).roles("MEMBER");
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        var valid = """
                {"preferredGender":"MALE","minAge":25,"maxAge":35,"preferredCity":" Chennai "}
                """;

        mvc.perform(get(preferences)).andExpect(status().isUnauthorized());
        mvc.perform(put(preferences).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        mvc.perform(post(PATH).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika", "FEMALE", birthDate)))
                .andExpect(status().isCreated());
        mvc.perform(post(PATH).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", birthDate)))
                .andExpect(status().isCreated());

        mvc.perform(get(preferences).with(first)).andExpect(status().isNotFound());
        mvc.perform(put(preferences).with(first).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(put(preferences).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"minAge":30,"maxAge":25,"minHeightCm":180,"maxHeightCm":170}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.maxAge[0]").exists())
                .andExpect(jsonPath("$.fieldErrors.maxHeightCm[0]").exists());

        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(first).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_REVIEW_REQUIRED"));
        mvc.perform(put(preferences).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_REVIEW_REQUIRED"));
        seedReviewPhoto(firstId);
        mvc.perform(post(ProfileController.SUBMIT_PATH).with(first).with(csrf())).andExpect(status().isNoContent());
        jdbc.sql("""
                UPDATE photos SET approval_status = 'REJECTED'
                WHERE profile_id = (SELECT id FROM profiles WHERE account_id = :account)
                """).param("account", firstId).update();
        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(first).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_PHOTO_REQUIRED"));
        seedReviewPhoto(firstId);
        mvc.perform(put(preferences).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_REVIEW_REQUIRED"));
        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(first)).andExpect(status().isForbidden());
        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(first).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(PATH).with(first)).andExpect(jsonPath("$.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.reviewConfirmed").value(true));

        mvc.perform(put(preferences).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredGender").value("MALE"))
                .andExpect(jsonPath("$.preferredCity").value("Chennai"));
        mvc.perform(get(preferences).with(second)).andExpect(status().isNotFound());
        seedReviewPhoto(secondId);
        mvc.perform(post(ProfileController.SUBMIT_PATH).with(second).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(second).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put(preferences).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"preferredCity":"Madurai"}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get(preferences).with(first)).andExpect(jsonPath("$.preferredCity").value("Chennai"));
        mvc.perform(put(preferences).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredCity").doesNotExist());
        mvc.perform(get(preferences).with(second)).andExpect(jsonPath("$.preferredCity").value("Madurai"));
        mvc.perform(put(PATH).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Arun", "MALE", birthDate)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("DRAFT"))
                .andExpect(jsonPath("$.reviewConfirmed").value(false));
        mvc.perform(get(preferences).with(second)).andExpect(jsonPath("$.preferredCity").value("Madurai"));
        mvc.perform(put(preferences).with(second).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PROFILE_REVIEW_REQUIRED"));
    }

    @Test
    void rejectsContactDetailsWithoutSavingTheProfile() throws Exception {
        var member = member();
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        var safeProfile = profile("Anika", "FEMALE", birthDate);

        mvc.perform(post(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(safeProfile.replace("I enjoy gardening.", "Call me at 98765 43210")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.aboutMe[0]").exists());
        mvc.perform(get(PATH).with(member)).andExpect(status().isNotFound());
        mvc.perform(post(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(safeProfile))
                .andExpect(status().isCreated());
        mvc.perform(put(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(safeProfile.replace("Anika", "demo@example.com")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.fullName[0]").exists());
        mvc.perform(get(PATH).with(member)).andExpect(jsonPath("$.fullName").value("Anika"));
    }

    @Test
    void rejectsOutOfRangeHeightsAndAcceptsBothBoundaries() throws Exception {
        UUID accountId = privateAccount();
        var member = user(accountId.toString()).roles("MEMBER");
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        String profile = profile("Anika", "FEMALE", birthDate);

        for (int height : new int[]{5, 49, 276, 300}) {
            mvc.perform(post(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(profile.replace("\"heightCm\": 168", "\"heightCm\": " + height)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.heightCm[0]").value(ProfileHeight.ERROR));
        }

        mvc.perform(post(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile.replace("\"heightCm\": 168", "\"heightCm\": 50")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.heightCm").value(50));
        mvc.perform(put(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile.replace("\"heightCm\": 168", "\"heightCm\": 275")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.heightCm").value(275));

        mvc.perform(put(PATH).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile.replace("\"heightCm\": 168", "\"heightCm\": 275.5")))
                .andExpect(status().isBadRequest());
        String preferences = "/api/preferences/me";
        mvc.perform(put(preferences).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maxHeightCm":275.5}
                                """))
                .andExpect(status().isBadRequest());
        mvc.perform(put(preferences).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"minHeightCm":5,"maxHeightCm":276}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.minHeightCm[0]").value(ProfileHeight.ERROR))
                .andExpect(jsonPath("$.fieldErrors.maxHeightCm[0]").value(ProfileHeight.ERROR));
        seedReviewPhoto(accountId);
        mvc.perform(post(ProfileController.SUBMIT_PATH).with(member).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(ProfileController.CONFIRM_REVIEW_PATH).with(member).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put(preferences).with(member).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"minHeightCm":50,"maxHeightCm":275}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minHeightCm").value(50))
                .andExpect(jsonPath("$.maxHeightCm").value(275));
    }

    @Test
    void storesTheContactNumberPrivatelyForTheSignedInMember() throws Exception {
        String path = ContactNumberController.PATH;
        UUID firstId = privateAccount();
        UUID secondId = privateAccount();
        var first = user(firstId.toString()).roles("MEMBER");
        var second = user(secondId.toString()).roles("MEMBER");
        String valid = """
                {"contactNumber":"90000 00001"}
                """;

        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user(firstId.toString()).roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasContactNumber").value(false));
        mvc.perform(put(path).with(first).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contactNumber":"123"}
                                """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.contactNumber[0]").exists());

        mvc.perform(put(path).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isNoContent());
        String encrypted = jdbc.sql("SELECT contact_number_encrypted FROM account_private WHERE account_id = :id")
                .param("id", firstId).query(String.class).single();
        assertNotEquals("+919000000001", encrypted);
        assertEquals("+919000000001", crypto.decrypt(encrypted));

        mvc.perform(get(path).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasContactNumber").value(true))
                .andExpect(jsonPath("$.contactNumber").doesNotExist());
        mvc.perform(get(path).with(second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasContactNumber").value(false));

        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        mvc.perform(post(PATH).with(first).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(profile("Anika", "FEMALE", birthDate)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.contactNumber").doesNotExist());
    }

    private UUID privateAccount() {
        var id = UUID.randomUUID();
        String email = id + "@example.com";
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')")
                .param("id", id).update();
        jdbc.sql("INSERT INTO account_private (account_id, email_encrypted, email_hash) VALUES (:id, :email, :hash)")
                .param("id", id).param("email", crypto.encrypt(email)).param("hash", crypto.hashForLookup(email)).update();
        return id;
    }

    private void seedReviewPhoto(UUID accountId) {
        UUID photoId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type)
                SELECT :id, id, :key, 'image/jpeg' FROM profiles WHERE account_id = :account
                """).param("id", photoId).param("key", photoId + ".jpg").param("account", accountId).update();
    }

    private RequestPostProcessor member() {
        var id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')")
                .param("id", id).update();
        return user(id.toString()).roles("MEMBER");
    }

    private String profile(String name, String gender, LocalDate birthDate) {
        return """
                {
                  "fullName": "%s", "gender": "%s", "dateOfBirth": "%s",
                  "maritalStatus": "Never married", "heightCm": 168,
                  "city": "Chennai", "education": "Bachelor's", "occupation": "Engineer",
                  "annualIncome": 520000.25, "aboutMe": "I enjoy gardening."
                }
                """.formatted(name, gender, birthDate);
    }
}
