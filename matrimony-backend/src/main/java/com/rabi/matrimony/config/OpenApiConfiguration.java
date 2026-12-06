package com.rabi.matrimony.config;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.security.AuthCookies;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
class OpenApiConfiguration {

    private static final String SAMPLE_ID = "11111111-1111-4111-8111-111111111111";
    private static final String SOCKET = "/api/chats/{chatId}/socket";
    private static final String SESSION = "SessionCookie";

    @Bean
    OpenAPI matrimonyApi() {
        return new OpenAPI()
                .info(new Info().title("Matrimony API").version("2").description("""
                        Expand an endpoint and select **Try it out**. The examples are editable.
                        Sign up or log in under **Authentication**, then verify the fresh code from Mailpit.
                        The browser keeps the access cookie and Swagger UI supplies CSRF tokens automatically.
                        Admin sign-in also needs the code from your authenticator.

                        Use demo accounts for writes. Replace sample UUIDs with IDs returned by Search,
                        Interests, Chats, Billing, or the admin queues. Upload requests need a JPEG or PNG file.
                        """))
                .servers(List.of(new Server().url("/").description("Current Matrimony server")));
    }

    @Bean
    OpenApiCustomizer matrimonyOperationNotes(JsonMapper json, AuthCookies cookies) throws IOException {
        Map<String, Notes> notes;
        try (var stream = new ClassPathResource("swagger-operations.json").getInputStream()) {
            notes = json.readValue(stream, new TypeReference<>() {});
        }
        return api -> {
            api.getComponents().addSecuritySchemes(SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                    .in(SecurityScheme.In.COOKIE).name(cookies.name(AppConstants.ACCESS_COOKIE))
                    .description("Signed JWT set by a successful signup or login. The browser sends the cookie automatically."));
            // Spring WebSocket registers this route outside MVC.
            api.path(SOCKET, new PathItem().get(new Operation().operationId("chatSocket")
                    .addParametersItem(new Parameter().in("path").name("chatId").required(true)
                            .schema(new StringSchema().format("uuid")))));
            api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                Notes note = notes.get(method.name() + " " + path);
                if (note != null) describe(path, method, operation, note);
            }));
        };
    }

    private void describe(String path, PathItem.HttpMethod method, Operation operation, Notes note) {
        operation.tags(List.of(note.tag())).summary(note.summary())
                .description("**Access** · " + note.access() + (note.notes().isBlank() ? "" : "\n\n" + note.notes()))
                .security(note.access().equals("Public") ? List.of() : List.of(new SecurityRequirement().addList(SESSION)));
        if (operation.getParameters() != null) {
            operation.getParameters().forEach(parameter -> {
                if ("path".equals(parameter.getIn()) && parameter.getExample() == null) parameter.setExample(SAMPLE_ID);
                if (path.equals("/api/search") && "city".equals(parameter.getName())) parameter.setExample("Chennai");
                if (path.equals("/api/search") && "size".equals(parameter.getName())) parameter.setExample(10);
            });
        }
        if (note.examples() != null) {
            var media = operation.getRequestBody().getContent().get("application/json");
            note.examples().forEach((name, body) -> media.addExamples(name, new Example().summary(name).value(body)));
        }

        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.responses(responses);
        }
        String code = Integer.toString(note.status());
        ApiResponse inferredOk = note.status() == 200 ? null : responses.remove("200");
        ApiResponse success = responses.get(code);
        if (success == null) success = inferredOk != null ? inferredOk : new ApiResponse();
        success.description(HttpStatus.valueOf(note.status()).getReasonPhrase());
        if (note.status() == 204 || note.status() == 202) success.setContent(null);
        mediaForDownloads(path, success);
        responses.addApiResponse(code, success);
        if (path.equals("/api/auth/login/verify-otp")) {
            responses.addApiResponse("202", new ApiResponse().description("Admin authenticator step required")
                    .content(new Content().addMediaType("application/json",
                            new MediaType().example(Map.of("next", "ADMIN_TOTP")))));
        }
        if (!note.access().equals("Public")) {
            responses.putIfAbsent("401", new ApiResponse().description("Sign in first"));
        }
        if (method != PathItem.HttpMethod.GET || !note.access().equals("Public")) {
            responses.putIfAbsent("403", new ApiResponse().description("Access denied or invalid CSRF token"));
        }
    }

    private void mediaForDownloads(String path, ApiResponse success) {
        if (path.startsWith("/api/photo-content/")) {
            success.content(new Content().addMediaType("image/jpeg", new MediaType().schema(new StringSchema().format("binary"))));
        } else if (path.endsWith("/export")) {
            success.content(new Content().addMediaType("application/zip", new MediaType().schema(new StringSchema().format("binary"))));
        } else if (path.endsWith("/invoice") || path.endsWith("/credit-note")) {
            success.content(new Content().addMediaType("text/html", new MediaType().schema(new StringSchema())));
        } else if (path.endsWith(".csv")) {
            success.content(new Content().addMediaType("text/csv", new MediaType().schema(new StringSchema())));
        }
    }

    record Notes(String tag, String access, String summary, int status, String notes, Map<String, Object> examples) {}
}
