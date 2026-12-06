package com.rabi.matrimony.integration;

import com.rabi.matrimony.service.PhotoSanitizer;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PhotoObjectStorageTest {

    @Test
    void sendsASignedPutWithNoPublicPermissionOrOriginalMetadata() throws Exception {
        var captured = new AtomicReference<Put>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                captured.set(new Put(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                        headers.getFirst("Authorization"), headers.getFirst("x-amz-acl"),
                        headers.getFirst("Content-Type"), headers.getFirst("Cache-Control"),
                        exchange.getRequestBody().readAllBytes()));
                exchange.sendResponseHeaders(200, -1);
            }
        });
        server.start();

        byte[] payload = {1, 2, 3};
        var storage = new PhotoObjectStorage(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "private-test", "us-east-1", "test-access", "test-secret");
        try {
            storage.put("profiles/photo.jpg", new PhotoSanitizer.CleanPhoto(payload, "image/jpeg", ".jpg"));
            Put sent = captured.get();
            assertNotNull(sent);
            assertEquals("PUT", sent.method());
            assertEquals("/private-test/profiles/photo.jpg", sent.path());
            assertTrue(sent.authorization().startsWith("AWS4-HMAC-SHA256 "));
            assertNull(sent.acl());
            assertEquals("image/jpeg", sent.contentType());
            assertEquals("private, no-store", sent.cacheControl());
            assertArrayEquals(payload, sent.content());
        } finally {
            storage.close();
            server.stop(0);
        }
    }

    private record Put(String method, String path, String authorization, String acl, String contentType,
                       String cacheControl, byte[] content) {
    }
}
