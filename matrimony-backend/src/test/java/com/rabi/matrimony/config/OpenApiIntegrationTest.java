package com.rabi.matrimony.config;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.security.AuthCookies;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = "springdoc.api-docs.enabled=true")
class OpenApiIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JsonMapper json;
    @Autowired AuthCookies cookies;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    @Test
    void documentsEveryEndpointWithAnEditableExampleForEveryJsonBody() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/docs/index.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Swagger UI")));
        mvc.perform(get("/api/docs/assets/swagger-ui-bundle.js")).andExpect(status().isOk());
        mvc.perform(get("/api/docs/swagger-init.js")).andExpect(status().isOk());
        var response = mvc.perform(get("/api/openapi")).andExpect(status().isOk()).andReturn().getResponse();
        var document = json.readTree(response.getContentAsByteArray());
        var cookie = document.path("components").path("securitySchemes").path("SessionCookie");
        assertEquals(cookies.name(AppConstants.ACCESS_COOKIE), cookie.path("name").asText());
        var paths = document.path("paths");

        Set<String> expected = new TreeSet<>(Set.of("GET /api/chats/{chatId}/socket"));
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            if (handler.getBeanType().getPackageName().equals("com.rabi.matrimony.controller")) {
                mapping.getPatternValues().forEach(path -> mapping.getMethodsCondition().getMethods()
                        .forEach(method -> expected.add(method.name() + " " + path)));
            }
        });

        Set<String> documented = new TreeSet<>();
        paths.properties().forEach(path -> path.getValue().properties().forEach(operation -> {
            String key = operation.getKey().toUpperCase(java.util.Locale.ROOT) + " " + path.getKey();
            documented.add(key);
            assertFalse(operation.getValue().path("summary").asText("").isBlank(), key);
            assertTrue(operation.getValue().path("description").asText("").contains("**Access**"), key);
            var body = operation.getValue().path("requestBody").path("content").path("application/json");
            if (!body.isMissingNode()) assertFalse(body.path("examples").isEmpty(), key);
        }));
        assertEquals(expected, documented);
        var loginResponses = paths.path("/api/auth/login").path("post").path("responses");
        assertTrue(loginResponses.has("202"));
        assertFalse(loginResponses.has("200"));
        assertTrue(paths.path("/api/photos").path("post").path("requestBody")
                .path("content").has("multipart/form-data"));
    }
}
