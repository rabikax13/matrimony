package com.rabi.matrimony;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
@Transactional
class AdminModerationIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired EmailCryptoService crypto;
    @MockitoBean PhotoObjectStorage storage;

    @Test
    void reviewIsOwnerScopedAuditedAndUsesExpiringVariants() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        UUID memberId = account("MEMBER");
        UUID otherId = account("MEMBER");
        UUID adminId = account("ADMIN");
        var member = user(memberId.toString()).roles("MEMBER");
        var other = user(otherId.toString()).roles("MEMBER");
        var admin = user(adminId.toString()).roles("ADMIN");
        UUID profileId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();
        UUID rejectedPhotoId = UUID.randomUUID();

        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                    height_cm, city, education, occupation)
                VALUES (:id, :account, 'Test Member', 'FEMALE', '1995-01-01', 'Single', 165, 'Chennai', 'College', 'Engineer')
                """).param("id", profileId).param("account", memberId).update();
        mvc.perform(post("/api/profiles/me/submit").with(member).with(csrf())).andExpect(status().isConflict());
        jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type, variants_ready)
                VALUES (:id, :profile, 'mock-original.jpg', 'image/jpeg', true)
                """).param("id", photoId).param("profile", profileId).update();
        jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type)
                VALUES (:id, :profile, 'another-original.jpg', 'image/jpeg')
                """).param("id", rejectedPhotoId).param("profile", profileId).update();
        mvc.perform(post("/api/profiles/me/submit").with(member).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/api/profiles/me/submit").with(member).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/profiles/me").with(member)).andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.reviewConfirmed").value(false));
        mvc.perform(get("/api/admin/profiles/pending").with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].preferencesReady").value(false));

        mvc.perform(get("/api/admin/photos/pending").with(member)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/profiles/pending")).andExpect(status().isUnauthorized());
        String ownerList = mvc.perform(get("/api/photos").with(member)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String ownerLink = linkFor(ownerList, photoId, true);

        when(storage.read("mock-original.jpg.blurred.jpg")).thenReturn(new byte[] {1});
        when(storage.read("mock-original.jpg.watermarked.jpg")).thenReturn(new byte[] {2});
        mvc.perform(get(URI.create(ownerLink)).with(member))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(new byte[] {1}));
        mvc.perform(get(URI.create(ownerLink)).with(other)).andExpect(status().isForbidden());

        long expired = Instant.now().getEpochSecond() - 1;
        String signature = crypto.signPhotoLink(memberId + ":" + photoId + ":BLURRED:" + expired);
        mvc.perform(get("/api/photo-content/" + photoId).param("variant", "BLURRED")
                        .param("expires", Long.toString(expired)).param("signature", signature).with(member))
                .andExpect(status().isForbidden());
        String adminList = mvc.perform(get("/api/admin/photos/pending").with(admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String adminLink = linkFor(adminList, photoId, false);
        mvc.perform(get(URI.create(adminLink)).with(admin)).andExpect(status().isOk())
                .andExpect(content().bytes(new byte[] {2}));
        mvc.perform(get(URI.create(adminLink)).with(member)).andExpect(status().isForbidden());
        verify(storage, never()).read("mock-original.jpg");

        String approval = "{\"status\":\"APPROVED\"}";
        mvc.perform(patch("/api/admin/profiles/" + profileId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isConflict());
        mvc.perform(patch("/api/admin/photos/" + photoId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isNoContent());
        mvc.perform(patch("/api/admin/profiles/" + profileId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isConflict());
        mvc.perform(post("/api/profiles/me/confirm-review").with(member).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put("/api/preferences/me").with(member).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(patch("/api/admin/photos/" + rejectedPhotoId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"REJECTED\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/admin/photos/" + rejectedPhotoId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REJECTED\",\"reason\":\"Unclear image\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(patch("/api/admin/profiles/" + profileId).with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/audit").with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("PROFILE_APPROVED"))
                .andExpect(jsonPath("$[1].reason").value("Unclear image"));
    }

    private UUID account(String role) {
        var id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, :role, 'ACTIVE')")
                .param("id", id).param("role", role).update();
        return id;
    }

    private String linkFor(String response, UUID photo, boolean nested) {
        for (var row : JsonMapper.builder().build().readTree(response)) {
            if (photo.toString().equals((nested ? row.path("photo") : row).path("id").asString())) {
                return row.path("previewUrl").asString();
            }
        }
        throw new AssertionError("Missing preview for photo " + photo);
    }
}
