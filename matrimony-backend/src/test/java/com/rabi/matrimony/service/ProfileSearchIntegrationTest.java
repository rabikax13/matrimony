package com.rabi.matrimony.service;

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
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
@Transactional
class ProfileSearchIntegrationTest {

    private static final String PATH = "/api/search";
    private static final OffsetDateTime CREATED_AT = OffsetDateTime.parse("2026-01-01T10:00:00.123456Z");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ObjectMapper json;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void requiresAnActiveApprovedMember() throws Exception {
        UUID noProfile = account("MEMBER", "ACTIVE");
        UUID draft = account("MEMBER", "ACTIVE");
        defaultProfile(draft, "DRAFT", "Draft");
        UUID inactive = account("MEMBER", "PENDING");
        defaultProfile(inactive, "APPROVED", "Inactive");
        UUID admin = account("ADMIN", "ACTIVE");
        defaultProfile(admin, "APPROVED", "Admin");

        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).with(user(admin.toString()).roles("ADMIN"))).andExpect(status().isForbidden());
        for (UUID id : new UUID[]{noProfile, draft, inactive, admin}) {
            mvc.perform(get(PATH).with(signedIn(id))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PROFILE_APPROVAL_REQUIRED"));
        }
    }

    @Test
    void filtersOnlyOtherActiveApprovedMembersAndReturnsPublicFields() throws Exception {
        var viewer = approvedMember("Viewer");
        var today = LocalDate.now(ProfileService.AGE_ZONE);
        var match = candidate("Matching profile", "FEMALE", today.minusYears(25), 160,
                "Chennai", "Bachelor's", "Never married");
        candidate("Too old", "FEMALE", today.minusYears(26), 160, "Chennai", "Bachelor's", "Never married");
        candidate("Too young", "FEMALE", today.minusYears(25).plusDays(1), 160,
                "Chennai", "Bachelor's", "Never married");
        candidate("Too short", "FEMALE", today.minusYears(25), 159, "Chennai", "Bachelor's", "Never married");
        candidate("Too tall", "FEMALE", today.minusYears(25), 171, "Chennai", "Bachelor's", "Never married");
        candidate("Other gender", "MALE", today.minusYears(25), 160, "Chennai", "Bachelor's", "Never married");
        candidate("Other city", "FEMALE", today.minusYears(25), 160, "Madurai", "Bachelor's", "Never married");
        candidate("Other education", "FEMALE", today.minusYears(25), 160, "Chennai", "Master's", "Never married");
        candidate("Other status", "FEMALE", today.minusYears(25), 160, "Chennai", "Bachelor's", "Widowed");
        defaultProfile(account("MEMBER", "ACTIVE"), "DRAFT", "Draft");
        defaultProfile(account("MEMBER", "ACTIVE"), "PENDING", "Pending");
        defaultProfile(account("MEMBER", "ACTIVE"), "REJECTED", "Rejected");
        defaultProfile(account("MEMBER", "PENDING"), "APPROVED", "Inactive");
        defaultProfile(account("ADMIN", "ACTIVE"), "APPROVED", "Admin");

        mvc.perform(get(PATH).with(signedIn(viewer))
                        .param("gender", "FEMALE").param("minAge", "25").param("maxAge", "25")
                        .param("minHeightCm", "160").param("maxHeightCm", "170").param("city", " chENNAI ")
                        .param("education", "Bachelor's").param("maritalStatus", "NEVER MARRIED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles.length()").value(1))
                .andExpect(jsonPath("$.profiles[0].id").value(match.toString()))
                .andExpect(jsonPath("$.profiles[0].age").value(25))
                .andExpect(jsonPath("$.profiles[0].dateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.profiles[0].accountId").doesNotExist())
                .andExpect(jsonPath("$.profiles[0].email").doesNotExist())
                .andExpect(jsonPath("$.profiles[0].annualIncome").doesNotExist())
                .andExpect(jsonPath("$.profiles[0].approvalStatus").doesNotExist())
                .andExpect(jsonPath("$.nextCursor").doesNotExist());

        mvc.perform(get(PATH).with(signedIn(viewer)).param("city", "No matching city"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profiles").isEmpty());
    }

    @Test
    void paginatesProfilesThatShareACreationTimestamp() throws Exception {
        var viewer = approvedMember("Viewer");
        UUID first = UUID.fromString("10000000-0000-0000-0000-000000000002");
        UUID second = UUID.fromString("10000000-0000-0000-0000-000000000001");
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        profile(first, account("MEMBER", "ACTIVE"), "APPROVED", "First", "FEMALE",
                birthDate, 160, "Chennai", "Bachelor's", "Never married");
        profile(second, account("MEMBER", "ACTIVE"), "APPROVED", "Second", "FEMALE",
                birthDate, 160, "Chennai", "Bachelor's", "Never married");

        var page = mvc.perform(get(PATH).with(signedIn(viewer)).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles.length()").value(1))
                .andExpect(jsonPath("$.profiles[0].id").value(first.toString()))
                .andExpect(jsonPath("$.nextCursor").isString())
                .andReturn().getResponse();
        String cursor = json.readTree(page.getContentAsString()).get("nextCursor").stringValue();

        mvc.perform(get(PATH).with(signedIn(viewer)).param("size", "1").param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles.length()").value(1))
                .andExpect(jsonPath("$.profiles[0].id").value(second.toString()))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    @Test
    void usesFieldErrorsForInvalidFiltersAndCursors() throws Exception {
        var viewer = approvedMember("Viewer");

        mvc.perform(get(PATH).with(signedIn(viewer)).param("minAge", "35").param("maxAge", "25")
                        .param("minHeightCm", "180").param("maxHeightCm", "160").param("cursor", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.maxAge[0]").exists())
                .andExpect(jsonPath("$.fieldErrors.maxHeightCm[0]").exists())
                .andExpect(jsonPath("$.fieldErrors.cursor[0]").exists());
        mvc.perform(get(PATH).with(signedIn(viewer)).param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.size[0]").exists());
        mvc.perform(get(PATH).with(signedIn(viewer)).param("gender", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.gender[0]").exists());
    }

    @Test
    void scoresSearchResultsAgainstOnlyTheViewersSavedPreferences() throws Exception {
        var viewer = approvedMember("Viewer");
        var candidateAccount = account("MEMBER", "ACTIVE");
        var candidateId = UUID.randomUUID();
        var birthDate = LocalDate.now(ProfileService.AGE_ZONE).minusYears(25);
        profile(candidateId, candidateAccount, "APPROVED", "Match candidate", "FEMALE", birthDate, 160,
                "Match Test City", "Bachelor's", "Never married");

        mvc.perform(put("/api/preferences/me").with(signedIn(candidateAccount)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"preferredGender":"MALE"}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get(PATH).with(signedIn(viewer)).param("city", "Match Test City"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles[0].id").value(candidateId.toString()))
                .andExpect(jsonPath("$.profiles[0].matchScore").doesNotExist());

        mvc.perform(put("/api/preferences/me").with(signedIn(viewer)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"preferredCity":"match test city","minAge":25,"maxAge":30,"maxHeightCm":150}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get(PATH).with(signedIn(viewer)).param("city", "Match Test City"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles[0].id").value(candidateId.toString()))
                .andExpect(jsonPath("$.profiles[0].matchScore").value(67));
    }

    private UUID approvedMember(String name) {
        UUID id = account("MEMBER", "ACTIVE");
        defaultProfile(id, "APPROVED", name);
        return id;
    }

    private UUID account(String role, String status) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, :role, :status)")
                .param("id", id).param("role", role).param("status", status).update();
        return id;
    }

    private void defaultProfile(UUID accountId, String approval, String name) {
        profile(UUID.randomUUID(), accountId, approval, name, "FEMALE", LocalDate.now(ProfileService.AGE_ZONE)
                .minusYears(25), 160, "Chennai", "Bachelor's", "Never married");
    }

    private UUID candidate(String name, String gender, LocalDate birthDate, int height, String city,
                           String education, String maritalStatus) {
        UUID id = UUID.randomUUID();
        profile(id, account("MEMBER", "ACTIVE"), "APPROVED", name, gender, birthDate, height, city, education, maritalStatus);
        return id;
    }

    private void profile(UUID id, UUID accountId, String approval, String name, String gender, LocalDate birthDate,
                         int height, String city, String education, String maritalStatus) {
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, approval_status, review_confirmed, full_name, gender, date_of_birth, height_cm,
                                      city, education, marital_status, occupation, annual_income, created_at)
                VALUES (:id, :accountId, :approval, :reviewConfirmed, :name, :gender, :birthDate, :height,
                        :city, :education, :maritalStatus, 'Engineer', 500000, :createdAt)
                """).param("id", id).param("accountId", accountId).param("approval", approval)
                .param("reviewConfirmed", "APPROVED".equals(approval)).param("name", name)
                .param("gender", gender).param("birthDate", birthDate).param("height", height).param("city", city)
                .param("education", education).param("maritalStatus", maritalStatus).param("createdAt", CREATED_AT).update();
    }

    private static RequestPostProcessor signedIn(UUID id) {
        return user(id.toString()).roles("MEMBER");
    }
}
