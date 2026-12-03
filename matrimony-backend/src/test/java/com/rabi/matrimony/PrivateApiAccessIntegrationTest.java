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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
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
            GET /api/account/me/contact-number
            PUT /api/account/me/contact-number
            GET /api/photos
            POST /api/photos
            GET /api/search
            GET /api/profiles/{profileId}
            GET /api/interests/received
            GET /api/interests/sent
            POST /api/interests
            PATCH /api/interests/{id}
            GET /api/chats
            GET /api/chats/{chatId}/messages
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
            "GET /api/auth/session", "GET /api/photo-content/{id}", "DELETE /api/account/me");

    private static final String PROFILE = "/api/profiles/me";
    private static final String PREFERENCES = "/api/preferences/me";
    private static final String CONTACT = "/api/account/me/contact-number";
    private static final String PHOTOS = "/api/photos";

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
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
        perform(get("/api/interests/sent"), first, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/interests/sent"), second, null).andExpect(jsonPath("$.length()").value(0));
        perform(get("/api/interests/received"), second, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/interests/received"), outsider, null).andExpect(jsonPath("$.length()").value(0));
        perform(patch("/api/interests/" + interest), first, decision).andExpect(status().isNotFound());
        perform(patch("/api/interests/" + interest), outsider, decision).andExpect(status().isNotFound());
        perform(get(messages), first, null).andExpect(status().isNotFound());
        perform(patch("/api/interests/" + interest), second, decision).andExpect(status().isOk());

        perform(get("/api/chats"), first, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/chats"), second, null).andExpect(jsonPath("$[0].id").value(interest));
        perform(get("/api/chats"), outsider, null).andExpect(jsonPath("$.length()").value(0));
        String message = "{\"id\":\"" + UUID.randomUUID() + "\",\"text\":\"Hello from Anu\"}";
        perform(post(messages), first, message).andExpect(status().isCreated());
        perform(get(messages), second, null).andExpect(jsonPath("$.messages[0].text").value("Hello from Anu"));
        perform(get(messages), outsider, null).andExpect(status().isNotFound());
        perform(post(messages), outsider, message).andExpect(status().isNotFound());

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
    }

    @Test
    void onlyAnAdminCanReviewTheFixtures() throws Exception {
        var reporter = account("MEMBER");
        var candidate = account("MEMBER");
        var admin = account("ADMIN");
        UUID firstProfile = seedProfile(reporter, "Anu Test", "APPROVED");
        UUID pending = seedProfile(candidate, "Dev Test", "PENDING");
        UUID report = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO reports (id, reporter_profile_id, reported_profile_id, reason)
                VALUES (:id, :first, :second, 'SPAM')
                """).param("id", report).param("first", firstProfile).param("second", pending).update();
        perform(put(PREFERENCES), candidate, "{\"preferredCity\":\"Chennai\"}").andExpect(status().isOk());
        UUID photo = upload(candidate, image());
        String approved = "{\"status\":\"APPROVED\"}";
        perform(get("/api/admin/session"), admin, null).andExpect(jsonPath("$.role").value("ADMIN"));
        perform(get("/api/admin/photos/pending"), admin, null)
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(photo)).isNotEmpty());
        perform(get("/api/admin/profiles/pending"), admin, null)
                .andExpect(jsonPath("$[?(@.id == '%s')]".formatted(pending)).isNotEmpty());
        perform(patch("/api/admin/photos/" + photo), admin, approved).andExpect(status().isNoContent());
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

    private void addPrivateEmail(Actor member) {
        jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash)
                VALUES (:id, 'fixture-encrypted-email', :hash)
                """).param("id", member.id()).param("hash", member.id().toString()).update();
    }

    private String encryptedNumber(Actor member) {
        return jdbc.sql("SELECT contact_number_encrypted FROM account_private WHERE account_id = :id")
                .param("id", member.id()).query(String.class).single();
    }

    private record Actor(UUID id, MockHttpSession session) {}
}
