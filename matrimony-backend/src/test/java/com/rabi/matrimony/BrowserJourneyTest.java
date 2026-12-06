package com.rabi.matrimony;

import com.rabi.matrimony.security.EmailCryptoService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfEnvironmentVariable(named = "MATRIMONY_E2E_ENABLED", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.jpa.show-sql=false"})
class BrowserJourneyTest {

    private static final String ADMIN_EMAIL = "browser-admin@example.test";

    @Autowired JdbcClient jdbc;
    @Autowired EmailCryptoService crypto;
    @LocalServerPort int port;
    @Value("${app.photos.endpoint}") URI storageEndpoint;
    @Value("${app.photos.bucket}") String bucket;
    @Value("${app.photos.access-key}") String accessKey;
    @Value("${app.photos.secret-key}") String secretKey;

    @Test
    void runsPlaywrightAgainstTheIsolatedApplication() throws Exception {
        assertEquals("matrimony_browser_test", jdbc.sql("SELECT current_database()").query(String.class).single());
        assertEquals("127.0.0.1", storageEndpoint.getHost());
        assertEquals("matrimony-browser-test", bucket);

        try (var storage = S3Client.builder().endpointOverride(storageEndpoint)
                .region(Region.US_EAST_1).forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .build()) {
            storage.createBucket(request -> request.bucket(bucket));
        }

        UUID admin = UUID.fromString(System.getenv("MATRIMONY_E2E_ADMIN_ID"));
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'ADMIN', 'ACTIVE')")
                .param("id", admin).update();
        jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash)
                VALUES (:id, :email, :hash)
                """).param("id", admin).param("email", crypto.encrypt(ADMIN_EMAIL))
                .param("hash", crypto.hashForLookup(ADMIN_EMAIL)).update();

        var process = new ProcessBuilder("npm", "run", "test:e2e:browser")
                .directory(Path.of("..", "frontend").toFile()).redirectErrorStream(true);
        process.environment().put("MATRIMONY_API_TARGET", "http://127.0.0.1:" + port);
        var playwright = process.start();
        try {
            try (var output = playwright.inputReader()) {
                output.lines().forEach(System.out::println);
            }
            assertEquals(0, playwright.waitFor(), "Playwright browser test suite");
        } finally {
            playwright.destroy();
        }
    }
}
