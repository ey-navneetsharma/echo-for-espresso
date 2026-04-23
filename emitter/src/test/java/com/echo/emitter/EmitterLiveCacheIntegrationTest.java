package com.echo.emitter;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EmitterLiveCacheIntegrationTest {

    static final MockWebServer MOCK_UPSTREAM = new MockWebServer();
    static Path capturesDir;

    static {
        try {
            MOCK_UPSTREAM.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @AfterAll
    static void tearDown() throws IOException {
        MOCK_UPSTREAM.shutdown();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws IOException {
        if (capturesDir == null) {
            capturesDir = Files.createTempDirectory("echo-emitter-live-cache");
            Files.createDirectories(capturesDir.resolve("mappings"));
            Files.createDirectories(capturesDir.resolve("live-cache"));
        }
        registry.add("echo.emitter.captures-dir", () -> capturesDir.toAbsolutePath().toString());
        registry.add("echo.emitter.wire-mock-port", () -> 0);
        registry.add("echo.emitter.live-with-cache-enabled", () -> true);
        registry.add("echo.emitter.upstream-base-url", () -> "http://127.0.0.1:" + MOCK_UPSTREAM.getPort());
        registry.add("echo.emitter.cache-fallback-http-statuses", () -> "5xx");
        registry.add("echo.emitter.cache-fallback-on-transport", () -> true);
    }

    @Autowired
    WebTestClient webTestClient;

    @Test
    @Order(1)
    void cachesSuccessfulUpstreamThenReturnsCacheOn503() throws IOException {
        MOCK_UPSTREAM.enqueue(new MockResponse().setBody("live-ok").setResponseCode(200)
            .addHeader("Content-Type", "text/plain"));
        webTestClient
            .get()
            .uri("/echo/emitter/api/widget")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class).isEqualTo("live-ok");

        MOCK_UPSTREAM.enqueue(new MockResponse().setResponseCode(503).setBody("upstream-down"));
        webTestClient
            .get()
            .uri("/echo/emitter/api/widget")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class).isEqualTo("live-ok");

        try (Stream<Path> cacheFiles = Files.list(capturesDir.resolve("live-cache"))) {
            assertThat(cacheFiles).anyMatch(p -> p.toString().endsWith(".json"));
        }
    }

    @Test
    @Order(2)
    void differentRequestBodyDoesNotHitCacheOn503() {
        MOCK_UPSTREAM.enqueue(new MockResponse().setBody("a").setResponseCode(200));
        webTestClient
            .post()
            .uri("/echo/emitter/api/post")
            .contentType(MediaType.TEXT_PLAIN)
            .bodyValue("one")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class).isEqualTo("a");

        MOCK_UPSTREAM.enqueue(new MockResponse().setResponseCode(503).setBody("fail"));
        webTestClient
            .post()
            .uri("/echo/emitter/api/post")
            .contentType(MediaType.TEXT_PLAIN)
            .bodyValue("two")
            .exchange()
            .expectStatus().isEqualTo(503)
            .expectBody(String.class).isEqualTo("fail");
    }

    @Test
    @Order(3)
    void differentHeaderBreaksSignatureSo503NotServedFromCache() {
        MOCK_UPSTREAM.enqueue(new MockResponse().setBody("x").setResponseCode(200));
        webTestClient
            .get()
            .uri("/echo/emitter/api/hdr")
            .header("X-Echo-Token", "alpha")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class).isEqualTo("x");

        MOCK_UPSTREAM.enqueue(new MockResponse().setResponseCode(503).setBody("nope"));
        webTestClient
            .get()
            .uri("/echo/emitter/api/hdr")
            .header("X-Echo-Token", "beta")
            .exchange()
            .expectStatus().isEqualTo(503)
            .expectBody(String.class).isEqualTo("nope");
    }
}
