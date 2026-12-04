package com.rabi.matrimony;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = "app.payments.mode=demo")
@Transactional
class PrivateApiAccessIntegrationTest {

    private static final Set<String> PUBLIC = Set.of(
            "GET /api/auth/csrf", "POST /api/auth/signup", "POST /api/auth/resend-otp",
            "POST /api/auth/verify-otp", "POST /api/auth/login", "POST /api/auth/login/verify-otp",
            "POST /api/auth/admin/verify-totp");

    private static final List<String> MEMBERS = """
            GET /api/profiles/me
            POST /api/profiles/me
            PUT /api/profiles/me
            POST /api/profiles/me/submit
            POST /api/profiles/me/confirm-review
            GET /api/preferences/me
            PUT /api/preferences/me
            GET /api/account/verification
            POST /api/account/verification/phone/send
            POST /api/account/verification/phone/check
            POST /api/account/verification/identity/start
            POST /api/account/verification/identity/refresh
            GET /api/account/me/contact-number
            PUT /api/account/me/contact-number
            GET /api/photos
            POST /api/photos
            GET /api/search
            GET /api/billing
            POST /api/billing/orders
            POST /api/billing/orders/{id}/checkout
            POST /api/billing/orders/{id}/test-payment
            POST /api/billing/orders/{id}/refresh
            POST /api/billing/orders/{id}/refund
            GET /api/billing/orders/{id}/invoice
            GET /api/billing/orders/{id}/credit-note
            GET /api/billing/shortlist.csv
            GET /api/matching
            PUT /api/matching/settings
            PUT /api/matching/shortlist/{profileId}
            DELETE /api/matching/shortlist/{profileId}
            POST /api/matching/searches
            DELETE /api/matching/searches/{id}
            GET /api/profiles/{profileId}
            GET /api/profiles/{profileId}/contact-sharing
            PUT /api/profiles/{profileId}/contact-sharing
            DELETE /api/profiles/{profileId}/contact-sharing
            GET /api/profiles/{profileId}/contact-sharing/number
            GET /api/profiles/{profileId}/contact-sharing/email
            PUT /api/profiles/{profileId}/contact-sharing/email
            DELETE /api/profiles/{profileId}/contact-sharing/email
            GET /api/interests/received
            GET /api/interests/sent
            POST /api/interests
            PATCH /api/interests/{id}
            GET /api/chats
            GET /api/chats/{chatId}/messages
            GET /api/chats/{chatId}/call-config
            POST /api/chats/{chatId}/messages
            POST /api/blocks
            POST /api/reports
            """.lines().toList();

    private static final List<String> ADMINS = """
            GET /api/admin/session
            GET /api/admin/photos/pending
            PATCH /api/admin/photos/{id}
            GET /api/admin/profiles/pending
            PATCH /api/admin/profiles/{id}
            GET /api/admin/audit
            GET /api/admin/reports
            GET /api/admin/reports/{id}
            PATCH /api/admin/reports/{id}
            """.lines().toList();

    private static final List<String> BOTH = List.of(
            "GET /api/auth/session", "GET /api/photo-content/{id}", "DELETE /api/account/me", "GET /api/account/me/export");

    private static final String PROFILE = "/api/profiles/me";
    private static final String PREFERENCES = "/api/preferences/me";
    private static final String CONTACT = "/api/account/me/contact-number";
    private static final String PHOTOS = "/api/photos";

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired EmailCryptoService crypto;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;
    @MockitoBean PhotoObjectStorage storage;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void everyMappedApiIsClassifiedAndEveryPrivateRouteRejectsSignedOutRequests() throws Exception {
        var declared = new TreeSet<>(PUBLIC);
        declared.addAll(MEMBERS);
        declared.addAll(ADMINS);
        declared.addAll(BOTH);
        Set<String> actual = new TreeSet<>();
        for (var mapping : mappings.getHandlerMethods().keySet()) {
            for (String path : mapping.getPatternValues()) {
                if (path.startsWith("/api/")) {
                    assertFalse(mapping.getMethodsCondition().getMethods().isEmpty(), path);
                    mapping.getMethodsCondition().getMethods().forEach(method -> actual.add(method.name() + " " + path));
                }
            }
        }
        assertEquals(declared, actual, "Classify and test new API methods when adding routes");

        var privateRoutes = new TreeSet<>(declared);
        privateRoutes.removeAll(PUBLIC);
        UUID example = UUID.randomUUID();
        for (String route : privateRoutes) {
            var response = mvc.perform(route(route, example).with(csrf().asHeader())).andReturn().getResponse();
            assertEquals(401, response.getStatus(), route);
        }

        // Logout is handled by Spring Security outside the controller mappings.
        mvc.perform(post(LoginController.LOGOUT_PATH)).andExpect(status().isForbidden());
        mvc.perform(post(LoginController.LOGOUT_PATH).with(csrf().asHeader())).andExpect(status().isNoContent());
    }

    @Test
    void membersAndAdministratorsCannotUseEachOthersRoleRoutes() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        var admin = account("ADMIN");
        UUID example = UUID.randomUUID();
        for (String route : ADMINS) {
            for (var member : List.of(first, second)) {
                assertEquals(403, perform(route(route, example), member, null).andReturn().getResponse().getStatus(), route);
            }
        }
        for (String route : MEMBERS) {
            assertEquals(403, perform(route(route, example), admin, null).andReturn().getResponse().getStatus(), route);
        }
    }

    @Test
    void profilePreferencesContactAndPhotosFollowTheCurrentSession() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        UUID firstProfile = UUID.fromString(body(perform(post(PROFILE), first, profile("Anu Test", second.id()))
                .andExpect(status().isCreated())).path("id").asString());
        perform(get(PROFILE), second, null).andExpect(status().isNotFound());
        UUID secondProfile = UUID.fromString(body(perform(post(PROFILE), second, profile("Dev Test", first.id()))
                .andExpect(status().isCreated())).path("id").asString());
        assertNotEquals(firstProfile, secondProfile);
        perform(put(PROFILE), second, profile("Dev Updated", first.id())).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(secondProfile.toString()));
        perform(get(PROFILE), first, null).andExpect(jsonPath("$.fullName").value("Anu Test"));

        byte[] png = image();
        when(storage.read(anyString())).thenReturn(png);
        upload(first, png);
        perform(get(PHOTOS), second, null).andExpect(jsonPath("$.length()").value(0));
        URI firstPreview = URI.create(body(perform(get(PHOTOS), first, null).andExpect(status().isOk()))
                .get(0).path("previewUrl").asString());
        perform(get(firstPreview), first, null).andExpect(status().isOk());
        perform(get(firstPreview), second, null).andExpect(status().isForbidden());

        upload(second, png);
        perform(get(PHOTOS), first, null).andExpect(jsonPath("$.length()").value(1));
        perform(get(PHOTOS), second, null).andExpect(jsonPath("$.length()").value(1));
        perform(post(PROFILE + "/submit"), second, "{\"accountId\":\"" + first.id() + "\"}")
                .andExpect(status().isNoContent());
        perform(get(PROFILE), first, null).andExpect(jsonPath("$.approvalStatus").value("DRAFT"));
        perform(post(PROFILE + "/confirm-review"), second, "{\"accountId\":\"" + first.id() + "\"}")
                .andExpect(status().isNoContent());
        perform(get(PROFILE), first, null).andExpect(jsonPath("$.reviewConfirmed").value(false));
        perform(get(PROFILE), second, null).andExpect(jsonPath("$.reviewConfirmed").value(true));
        perform(post(PROFILE + "/submit"), first, null).andExpect(status().isNoContent());
        perform(post(PROFILE + "/confirm-review"), first, null).andExpect(status().isNoContent());

        perform(put(PREFERENCES), first, "{\"preferredCity\":\"Chennai\"}").andExpect(status().isOk());
        perform(get(PREFERENCES), second, null).andExpect(status().isNotFound());
        perform(put(PREFERENCES), second, "{\"preferredCity\":\"Kochi\",\"accountId\":\"" + first.id() + "\"}")
                .andExpect(status().isOk());
        perform(get(PREFERENCES), first, null).andExpect(jsonPath("$.preferredCity").value("Chennai"));
        perform(get(PREFERENCES), second, null).andExpect(jsonPath("$.preferredCity").value("Kochi"));

        addPrivateEmail(first);
        addPrivateEmail(second);
        perform(put(CONTACT), first, "{\"contactNumber\":\"+919876543210\"}").andExpect(status().isNoContent());
        perform(get(CONTACT), second, null).andExpect(jsonPath("$.hasContactNumber").value(false));
        String before = encryptedNumber(first);
        perform(put(CONTACT), second, "{\"contactNumber\":\"+919123456789\",\"accountId\":\"" + first.id() + "\"}")
                .andExpect(status().isNoContent());
        perform(get(CONTACT), second, null).andExpect(jsonPath("$.hasContactNumber").value(true))
                .andExpect(jsonPath("$.contactNumber").doesNotExist());
        assertEquals(before, encryptedNumber(first));
    }

    @Test
    void discoveryPhotoPreviewsRequireAnApprovedPhotoAndVisiblePair() throws Exception {
        var viewer = account("MEMBER");
        var owner = account("MEMBER");
        var other = account("MEMBER");
        UUID viewerProfile = seedProfile(viewer, "Photo Viewer", "APPROVED");
        UUID ownerProfile = seedProfile(owner, "Photo Owner", "APPROVED");
        seedProfile(other, "Other Viewer", "APPROVED");

        byte[] png = image();
        when(storage.read(anyString())).thenReturn(png);
        UUID photo = upload(owner, png);
        String detail = "/api/profiles/" + ownerProfile;
        assertTrue(body(perform(get(detail), viewer, null).andExpect(status().isOk()))
                .path("profile").path("previewUrl").isNull());
        jdbc.sql("UPDATE photos SET approval_status = 'APPROVED' WHERE id = :id").param("id", photo).update();
        var freeView = body(perform(get(detail), viewer, null).andExpect(status().isOk())).path("profile");
        assertTrue(freeView.path("photoReviewed").asBoolean());
        assertTrue(freeView.path("previewUrl").isNull());
        String paidOrder = purchasePlus(viewer);

        JsonNode results = body(perform(get("/api/search"), viewer, null).andExpect(status().isOk()));
        var result = results.path("profiles").valueStream()
                .filter(profile -> profile.path("id").asString().equals(ownerProfile.toString()))
                .findFirst().orElseThrow();
        URI preview = URI.create(result.path("previewUrl").asString());
        assertEquals(PhotoDelivery.CONTENT_PATH + "/" + photo, preview.getPath());
        assertTrue(preview.getQuery().startsWith("variant=BLURRED&"));
        URI detailPreview = URI.create(body(perform(get(detail), viewer, null).andExpect(status().isOk()))
                .path("profile").path("previewUrl").asString());
        assertEquals(preview.getPath(), detailPreview.getPath());
        perform(get(preview), viewer, null).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG));
        mvc.perform(get(preview)).andExpect(status().isUnauthorized());
        perform(get(preview), other, null).andExpect(status().isForbidden());
        perform(post(paidOrder + "/refund"), viewer, null).andExpect(status().isOk());
        perform(get(preview), viewer, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLUS_REQUIRED"));
        purchasePlus(viewer);

        jdbc.sql("UPDATE photos SET approval_status = 'REJECTED' WHERE id = :id").param("id", photo).update();
        perform(get(preview), viewer, null).andExpect(status().isNotFound());
        jdbc.sql("UPDATE photos SET approval_status = 'APPROVED' WHERE id = :id").param("id", photo).update();
        perform(post("/api/blocks"), owner, target(viewerProfile)).andExpect(status().isNoContent());
        perform(get(preview), viewer, null).andExpect(status().isNotFound());
    }

    @Test
    void discoveryInterestsChatBlocksAndReportsRespectThePair() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        var outsider = account("MEMBER");
        UUID firstProfile = seedProfile(first, "Anu Test", "APPROVED");
        UUID secondProfile = seedProfile(second, "Dev Test", "APPROVED");
        UUID outsiderProfile = seedProfile(outsider, "Other Test", "APPROVED");

        for (var viewer : List.of(first, second)) {
            UUID otherProfile = viewer == first ? secondProfile : firstProfile;
            JsonNode results = body(perform(get("/api/search?city=Chennai"), viewer, null).andExpect(status().isOk()));
            assertTrue(results.path("profiles").valueStream().anyMatch(p -> p.path("id").asString().equals(otherProfile.toString())));
            perform(get("/api/profiles/" + otherProfile), viewer, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.profile.id").value(otherProfile.toString()))
                    .andExpect(jsonPath("$.profile.accountId").doesNotExist())
                    .andExpect(jsonPath("$.profile.dateOfBirth").doesNotExist())
                    .andExpect(jsonPath("$.profile.annualIncome").doesNotExist())
                    .andExpect(jsonPath("$.profile.contactNumber").doesNotExist());
        }

        JsonNode sent = body(perform(post("/api/interests"), first,
                "{\"profileId\":\"" + secondProfile + "\",\"senderProfileId\":\"" + outsiderProfile + "\"}")
                .andExpect(status().isCreated()));
        String interest = sent.path("id").asString();
        String decision = "{\"status\":\"ACCEPTED\"}";
        String messages = "/api/chats/" + interest + "/messages";
        String callConfig = "/api/chats/" + interest + "/call-config";
        perform(get(callConfig), first, null).andExpect(status().isNotFound());
        perform(get("/api/interests/sent"), first, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/interests/sent"), second, null).andExpect(jsonPath("$.length()").value(0));
        perform(get("/api/interests/received"), second, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/interests/received"), outsider, null).andExpect(jsonPath("$.length()").value(0));
        perform(patch("/api/interests/" + interest), first, decision).andExpect(status().isNotFound());
        perform(patch("/api/interests/" + interest), outsider, decision).andExpect(status().isNotFound());
        perform(get(messages), first, null).andExpect(status().isNotFound());
        perform(patch("/api/interests/" + interest), second, decision).andExpect(status().isOk());
        perform(get(messages), first, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLUS_REQUIRED"));
        purchasePlus(first);
        perform(get(callConfig), first, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PAIR_PLUS_REQUIRED"));
        String secondOrder = purchasePlus(second);

        perform(get("/api/chats"), first, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/chats"), second, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/chats"), outsider, null).andExpect(jsonPath("$.length()").value(0));
        String message = "{\"id\":\"" + UUID.randomUUID() + "\",\"text\":\"Hello from Anu\"}";
        perform(post(messages), first, message).andExpect(status().isCreated());
        perform(get(messages), second, null).andExpect(jsonPath("$.messages[0].text").value("Hello from Anu"));
        perform(get(callConfig), first, null).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.iceServers").isArray());
        perform(get(callConfig), second, null).andExpect(status().isOk());
        perform(get(callConfig), outsider, null).andExpect(status().isNotFound());
        perform(get(messages), outsider, null).andExpect(status().isNotFound());
        perform(post(messages), outsider, message).andExpect(status().isNotFound());

        perform(post(secondOrder + "/refund"), second, null).andExpect(status().isOk());
        perform(get(messages), first, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PAIR_PLUS_REQUIRED"));
        perform(post(messages), second, message).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLUS_REQUIRED"));
        perform(get(callConfig), first, null).andExpect(status().isForbidden());

        var report = "{\"profileId\":\"" + secondProfile + "\",\"reason\":\"SPAM\",\"reporterProfileId\":\""
                + outsiderProfile + "\"}";
        perform(post("/api/reports"), first, report).andExpect(status().isCreated());
        assertEquals(firstProfile, jdbc.sql("SELECT reporter_profile_id FROM reports WHERE reported_profile_id = :target")
                .param("target", secondProfile).query(UUID.class).single());
        perform(post("/api/blocks"), second, target(firstProfile)).andExpect(status().isNoContent());
        assertEquals(secondProfile, jdbc.sql("SELECT blocker_profile_id FROM blocks WHERE blocked_profile_id = :target")
                .param("target", firstProfile).query(UUID.class).single());
        perform(get("/api/profiles/" + secondProfile), first, null).andExpect(status().isNotFound());
        perform(get("/api/chats"), second, null).andExpect(jsonPath("$.length()").value(0));
        perform(get(messages), first, null).andExpect(status().isNotFound());
        perform(get(callConfig), first, null).andExpect(status().isNotFound());
        perform(get(callConfig), second, null).andExpect(status().isNotFound());
    }

    @Test
    void testBillingEnforcesOwnershipAndReversesAConfirmedPayment() throws Exception {
        var member = account("MEMBER");
        var other = account("MEMBER");
        seedProfile(member, "Billing Member", "APPROVED");
        UUID target = seedProfile(other, "=sample exported name", "APPROVED");
        perform(put("/api/matching/shortlist/" + target), member, null).andExpect(status().isNoContent());
        String base = "/api/billing";
        String purchase = "{\"placeOfSupply\":\"TAMIL_NADU\"}";
        String success = "{\"success\":true}";
        perform(get(base + "/shortlist.csv"), member, null).andExpect(status().isForbidden());
        mvc.perform(post(base + "/orders").session(member.session()).contentType(MediaType.APPLICATION_JSON).content(purchase))
                .andExpect(status().isForbidden());
        String id = body(perform(post(base + "/orders"), member, purchase)
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPaise").value(35282))).path("id").asString();
        String order = base + "/orders/" + id;
        perform(post(base + "/orders"), member, purchase).andExpect(jsonPath("$.id").value(id));
        perform(post(order + "/test-payment"), other, success).andExpect(status().isNotFound());
        perform(get(order + "/invoice"), member, null).andExpect(status().isNotFound());
        perform(post(order + "/refund"), member, null).andExpect(status().isConflict());
        perform(post(order + "/test-payment"), member, "{\"success\":false}")
                .andExpect(jsonPath("$.state").value("FAILED"));
        perform(get(base + "/shortlist.csv"), member, null).andExpect(status().isForbidden());

        String paidId = body(perform(post(base + "/orders"), member, purchase).andExpect(status().isOk())).path("id").asString();
        String paid = base + "/orders/" + paidId;
        assertNotEquals(id, paidId);
        var confirmed = body(perform(post(paid + "/test-payment"), member, success)
                .andExpect(jsonPath("$.state").value("PAID")));
        perform(post(paid + "/test-payment"), member, success)
                .andExpect(jsonPath("$.paidAt").value(confirmed.path("paidAt").asString()));
        perform(get(base), member, null).andExpect(jsonPath("$.plusActive").value(true));
        perform(get(base), other, null).andExpect(jsonPath("$.plusActive").value(false));
        perform(get(base + "/shortlist.csv"), member, null).andExpect(status().isOk())
                .andExpect(content().string(containsString("'=sample exported name")))
                .andExpect(header().string("Cache-Control", "no-store"));
        perform(get(base + "/shortlist.csv"), other, null).andExpect(status().isForbidden());
        perform(get(paid + "/invoice"), member, null).andExpect(status().isOk())
                .andExpect(content().string(containsString("Sample GST invoice")))
                .andExpect(content().string(containsString("CGST (9%)")))
                .andExpect(content().string(containsString("SGST (9%)")));
        perform(get(paid + "/invoice"), other, null).andExpect(status().isNotFound());
        perform(post(paid + "/refund"), other, null).andExpect(status().isNotFound());
        var refunded = body(perform(post(paid + "/refund"), member, null).andExpect(jsonPath("$.state").value("REFUNDED")));
        perform(post(paid + "/refund"), member, null)
                .andExpect(jsonPath("$.refundedAt").value(refunded.path("refundedAt").asString()));
        perform(get(base), member, null).andExpect(jsonPath("$.plusActive").value(false));
        perform(get(base + "/shortlist.csv"), member, null).andExpect(status().isForbidden());
        perform(get(paid + "/credit-note"), member, null).andExpect(status().isOk())
                .andExpect(content().string(containsString("TINV-" + paidId)));
    }

    @Test
    void matchingKeepsPrivateListsAndSharesOnlyOptedInVisibleVisits() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        UUID firstProfile = seedProfile(first, "First Match", "APPROVED");
        UUID secondProfile = seedProfile(second, "Second Match", "APPROVED");
        jdbc.sql("UPDATE profiles SET gender = 'MALE' WHERE id = :id").param("id", secondProfile).update();

        String dashboard = "/api/matching";
        String settings = dashboard + "/settings";
        String detail = "/api/profiles/" + secondProfile;
        String shortlist = dashboard + "/shortlist/";
        String searches = dashboard + "/searches";
        perform(get(detail), first, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.porutham.status").value("DETAILS_REQUIRED"));
        perform(get(dashboard), second, null).andExpect(jsonPath("$.visitors.length()").value(0));

        perform(put(settings), first, """
                {"birthStar":1,"birthPada":1,"shareVisits":true}
                """).andExpect(status().isNoContent());
        perform(put(settings), second, """
                {"birthStar":3,"birthPada":2,"shareVisits":false}
                """).andExpect(status().isNoContent());
        perform(put(settings), first, """
                {"birthStar":1,"shareVisits":true}
                """).andExpect(status().isBadRequest());

        perform(put(shortlist + firstProfile), first, null).andExpect(status().isNotFound());
        perform(put(shortlist + secondProfile), first, null).andExpect(status().isNoContent());
        perform(put(shortlist + secondProfile), first, null).andExpect(status().isNoContent());
        var result = body(perform(get(detail), first, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.shortlisted").value(true))
                .andExpect(jsonPath("$.porutham.checks.length()").value(10)));
        var reciprocal = body(perform(get("/api/profiles/" + firstProfile), second, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.shortlisted").value(false)));
        assertEquals(result.path("porutham"), reciprocal.path("porutham"));
        perform(get(detail), first, null).andExpect(status().isOk());
        perform(get(dashboard), second, null)
                .andExpect(jsonPath("$.visitors.length()").value(1))
                .andExpect(jsonPath("$.visitors[0].profileId").value(firstProfile.toString()))
                .andExpect(jsonPath("$.shortlist.length()").value(0));
        perform(get(dashboard), first, null)
                .andExpect(jsonPath("$.visitors.length()").value(0))
                .andExpect(jsonPath("$.shortlist.length()").value(1));

        perform(post(searches), first, """
                {"name":"Chennai","filters":{"city":"Chennai","minAge":25,"size":5}}
                """).andExpect(status().isNoContent());
        String saved = body(perform(get(dashboard), first, null)
                .andExpect(jsonPath("$.savedSearches[0].filters.city").value("Chennai"))
                .andExpect(jsonPath("$.savedSearches[0].filters.size").doesNotExist()))
                .path("savedSearches").get(0).path("id").asString();
        perform(delete(searches + "/" + saved), second, null).andExpect(status().isNoContent());
        perform(get(dashboard), second, null).andExpect(jsonPath("$.savedSearches.length()").value(0));
        perform(get(dashboard), first, null).andExpect(jsonPath("$.savedSearches.length()").value(1));
        perform(delete(searches + "/" + saved), first, null).andExpect(status().isNoContent());
        perform(get(dashboard), first, null).andExpect(jsonPath("$.savedSearches.length()").value(0));

        perform(put(settings), first, """
                {"birthStar":1,"birthPada":1,"shareVisits":false}
                """).andExpect(status().isNoContent());
        perform(get(dashboard), second, null).andExpect(jsonPath("$.visitors.length()").value(0));
        perform(put(settings), first, """
                {"birthStar":1,"birthPada":1,"shareVisits":true}
                """).andExpect(status().isNoContent());
        perform(get(dashboard), second, null).andExpect(jsonPath("$.visitors.length()").value(0));
        perform(get(detail), first, null).andExpect(status().isOk());
        perform(post("/api/blocks"), second, target(firstProfile)).andExpect(status().isNoContent());
        perform(get(detail), first, null).andExpect(status().isNotFound());
        perform(get(dashboard), first, null).andExpect(jsonPath("$.shortlist.length()").value(0));
        perform(get(dashboard), second, null).andExpect(jsonPath("$.visitors.length()").value(0));
    }

    @Test
    void verifiedContactIsOnlyRevealedToTheOtherMemberAfterMutualConsent() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        var outsider = account("MEMBER");
        UUID firstProfile = seedProfile(first, "Contact Sender", "APPROVED");
        UUID secondProfile = seedProfile(second, "Contact Recipient", "APPROVED");
        seedProfile(outsider, "Unrelated Member", "APPROVED");
        addPrivateEmail(first);
        addPrivateEmail(second);
        String firstPhone = "+12025550141";
        String secondPhone = "+12025550142";
        String privateNumber = "+12025550143";
        markVerifiedPhone(first, firstPhone, "TWILIO");
        markVerifiedPhone(second, secondPhone, "DEMO");
        perform(put(CONTACT), first, """
                {"contactNumber":"%s"}
                """.formatted(privateNumber)).andExpect(status().isNoContent());
        String firstDetail = "/api/profiles/" + firstProfile;
        String secondDetail = "/api/profiles/" + secondProfile;
        String firstSharing = firstDetail + "/contact-sharing";
        String secondSharing = secondDetail + "/contact-sharing";

        perform(get(firstDetail), second, null).andExpect(jsonPath("$.profile.verificationBadge").value("PHONE_VERIFIED"));
        perform(get(secondDetail), first, null).andExpect(jsonPath("$.profile.verificationBadge").value("NONE"));
        jdbc.sql("""
                INSERT INTO identity_verifications (id, account_id, status, consent_version)
                VALUES (:id, :account, 'VERIFIED', 'identity-v1')
                """).param("id", UUID.randomUUID()).param("account", first.id()).update();
        perform(get(firstDetail), second, null).andExpect(jsonPath("$.profile.verificationBadge").value("IDENTITY_VERIFIED"));
        perform(get("/api/search"), first, null)
                .andExpect(content().string(not(containsString(secondPhone))));
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isNotFound());

        String interest = body(perform(post("/api/interests"), first, target(secondProfile))
                .andExpect(status().isCreated())).path("id").asString();
        perform(put(secondSharing), first, null).andExpect(status().isNotFound());
        perform(patch("/api/interests/" + interest), second, """
                {"status":"ACCEPTED"}
                """).andExpect(status().isOk());
        perform(put(secondSharing), first, null).andExpect(status().isConflict());
        markVerifiedPhone(second, secondPhone, "TWILIO");

        mvc.perform(put(secondSharing).session(first.session())).andExpect(status().isForbidden());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden());
        perform(put(secondSharing), outsider, null).andExpect(status().isNotFound());
        perform(put(secondSharing), first, null).andExpect(status().isNoContent());
        perform(get(secondSharing), first, null).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.youAgreed").value(true)).andExpect(jsonPath("$.theyAgreed").value(false))
                .andExpect(content().string(not(containsString(secondPhone))));
        perform(get(firstSharing + "/number"), second, null).andExpect(status().isForbidden());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden());
        perform(put(firstSharing), second, null).andExpect(status().isNoContent());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLUS_REQUIRED"));
        String firstOrder = purchasePlus(first);
        purchasePlus(second);
        perform(get(secondSharing + "/email"), first, null).andExpect(status().isForbidden());
        perform(put(secondSharing + "/email"), first, null).andExpect(status().isNoContent());
        perform(get(secondSharing + "/email"), first, null).andExpect(status().isForbidden());
        perform(put(firstSharing + "/email"), second, null).andExpect(status().isNoContent());
        perform(get(secondSharing + "/email"), first, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(fixtureEmail(second)));
        perform(delete(firstSharing + "/email"), second, null).andExpect(status().isNoContent());
        perform(get(secondSharing + "/email"), first, null).andExpect(status().isForbidden());

        perform(get(secondSharing + "/number"), first, null).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.number").value(secondPhone));
        perform(get(firstSharing + "/number"), second, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(firstPhone))
                .andExpect(content().string(not(containsString(privateNumber))));
        perform(get(firstDetail), second, null).andExpect(content().string(not(containsString(firstPhone))));
        perform(get(firstSharing + "/number"), outsider, null).andExpect(status().isNotFound());

        perform(delete(firstSharing), second, null).andExpect(status().isNoContent());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden());
        perform(put(firstSharing), second, null).andExpect(status().isNoContent());
        jdbc.sql("UPDATE accounts SET phone_verified_at = phone_verified_at + interval '1 minute' WHERE id = :id")
                .param("id", second.id()).update();
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden());
        perform(get(firstSharing), second, null).andExpect(jsonPath("$.youAgreed").value(false));
        perform(put(firstSharing), second, null).andExpect(status().isNoContent());
        perform(post(firstOrder + "/refund"), first, null).andExpect(status().isOk());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLUS_REQUIRED"));
        perform(post("/api/blocks"), first, target(secondProfile)).andExpect(status().isNoContent());
        perform(get(secondSharing + "/number"), first, null).andExpect(status().isNotFound());
        perform(get(firstSharing + "/number"), second, null).andExpect(status().isNotFound());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM contact_sharing_consents WHERE interest_id = :id")
                .param("id", UUID.fromString(interest)).query(Long.class).single());
    }

    private void markVerifiedPhone(Actor owner, String number, String method) {
        jdbc.sql("UPDATE accounts SET phone_verified_at = now(), phone_verification_method = :method WHERE id = :id")
                .param("id", owner.id()).param("method", method).update();
        jdbc.sql("UPDATE account_private SET verified_phone_encrypted = :phone WHERE account_id = :id")
                .param("id", owner.id()).param("phone", crypto.encryptContactNumber(number)).update();
    }

    @Test
    void onlyAnAdminCanReviewTheFixtures() throws Exception {
        var reporter = account("MEMBER");
        var candidate = account("MEMBER");
        var admin = account("ADMIN");
        UUID firstProfile = seedProfile(reporter, "Anu Test", "APPROVED");
        UUID pending = seedProfile(candidate, "anu  TEST", "PENDING");
        UUID report = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO reports (id, reporter_profile_id, reported_profile_id, reason)
                VALUES (:id, :first, :second, 'SPAM')
                """).param("id", report).param("first", firstProfile).param("second", pending).update();
        UUID photo = upload(candidate, image());
        perform(put(PREFERENCES), candidate, "{\"preferredCity\":\"Chennai\"}").andExpect(status().isOk());
        String approved = """
                {"status":"APPROVED","reason":"Checked that the two accounts belong to different members."}
                """;
        perform(get("/api/admin/session"), admin, null).andExpect(jsonPath("$.role").value("ADMIN"));
        perform(get("/api/admin/photos/pending"), admin, null)
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(photo)).isNotEmpty());
        perform(get("/api/admin/profiles/pending"), admin, null)
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(pending)).isNotEmpty());
        perform(patch("/api/admin/photos/" + photo), admin, """
                {"status":"APPROVED","photoChecksConfirmed":true}
                """).andExpect(status().isNoContent());
        perform(patch("/api/admin/profiles/" + pending), admin, approved).andExpect(status().isNoContent());
        perform(get("/api/admin/audit"), admin, null)
                .andExpect(jsonPath("$[?(@.targetId == '%s')]".formatted(pending)).isNotEmpty());
        perform(get("/api/admin/reports"), admin, null)
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(report)).isNotEmpty());
        perform(get("/api/admin/reports/" + report), admin, null).andExpect(jsonPath("$.status").value("OPEN"));
        perform(patch("/api/admin/reports/" + report), admin, null).andExpect(jsonPath("$.status").value("REVIEWED"));
    }

    @Test
    void logoutAndDeletionAffectOnlyTheActingAccount() throws Exception {
        var first = account("MEMBER");
        var second = account("MEMBER");
        perform(get(LoginController.SESSION_PATH), first, null).andExpect(jsonPath("$.accountId").value(first.id().toString()));
        perform(get(LoginController.SESSION_PATH), second, null).andExpect(jsonPath("$.accountId").value(second.id().toString()));
        perform(post(LoginController.LOGOUT_PATH), second, null).andExpect(status().isNoContent());
        assertTrue(second.session().isInvalid());
        perform(get(LoginController.SESSION_PATH), first, null).andExpect(status().isOk());

        var secondAgain = new Actor(second.id(), session(second.id(), "MEMBER"));
        perform(delete("/api/account/me"), secondAgain,
                "{\"confirmation\":\"DELETE\",\"accountId\":\"" + first.id() + "\"}")
                .andExpect(status().isNoContent());
        perform(get(LoginController.SESSION_PATH), first, null).andExpect(jsonPath("$.accountId").value(first.id().toString()));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM accounts WHERE id = :id")
                .param("id", second.id()).query(Integer.class).single());
    }

    private ResultActions perform(AbstractMockHttpServletRequestBuilder<?> request, Actor member, String payload) throws Exception {
        if (payload != null) request.contentType(MediaType.APPLICATION_JSON).content(payload);
        return mvc.perform(request.session(member.session()).with(csrf().asHeader()));
    }

    private MockHttpServletRequestBuilder route(String declaration, UUID example) {
        String[] parts = declaration.split(" ", 2);
        return request(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{[^}]+}", example.toString()));
    }

    private JsonNode body(ResultActions response) {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private UUID upload(Actor member, byte[] png) throws Exception {
        var file = new MockMultipartFile("file", "synthetic.png", "image/png", png);
        return UUID.fromString(body(perform(multipart(PHOTOS).file(file), member, null)
                .andExpect(status().isCreated())).path("id").asString());
    }

    private static byte[] image() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }

    private String profile(String name, UUID attemptedOwner) {
        return """
                {"fullName":"%s","gender":"FEMALE","dateOfBirth":"1995-08-20","maritalStatus":"Never married",
                 "heightCm":165,"city":"Chennai","education":"College","occupation":"Engineer","accountId":"%s"}
                """.formatted(name, attemptedOwner);
    }

    private String target(UUID profile) {
        return "{\"profileId\":\"" + profile + "\"}";
    }

    private Actor account(String role) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, :role, 'ACTIVE')")
                .param("id", id).param("role", role).update();
        return new Actor(id, session(id, role));
    }

    private MockHttpSession session(UUID id, String role) {
        var session = new MockHttpSession(context.getServletContext());
        var auth = UsernamePasswordAuthenticationToken.authenticated(
                id.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        return session;
    }

    private UUID seedProfile(Actor owner, String name, String status) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                    height_cm, city, education, occupation, approval_status, review_confirmed)
                VALUES (:id, :account, :name, 'FEMALE', '1995-08-20', 'Never married',
                    165, 'Chennai', 'College', 'Engineer', :status, true)
                """).param("id", id).param("account", owner.id()).param("name", name).param("status", status).update();
        return id;
    }

    private String purchasePlus(Actor member) throws Exception {
        String orders = "/api/billing/orders";
        String id = body(perform(post(orders), member, "{\"placeOfSupply\":\"TAMIL_NADU\"}")
                .andExpect(status().isOk())).path("id").asString();
        String order = orders + "/" + id;
        perform(post(order + "/test-payment"), member, "{\"success\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PAID"));
        return order;
    }

    private void addPrivateEmail(Actor member) {
        String email = fixtureEmail(member);
        jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash)
                VALUES (:id, :email, :hash)
                """).param("id", member.id()).param("email", crypto.encrypt(email))
                .param("hash", crypto.hashForLookup(email)).update();
    }

    private String fixtureEmail(Actor member) {
        return member.id() + "@example.test";
    }

    private String encryptedNumber(Actor member) {
        return jdbc.sql("SELECT contact_number_encrypted FROM account_private WHERE account_id = :id")
                .param("id", member.id()).query(String.class).single();
    }

    private record Actor(UUID id, MockHttpSession session) {}
}
