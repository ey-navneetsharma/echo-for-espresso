package com.echo.emitter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "echo.emitter")
public record EmitterProperties(
    String capturesDir,
    /**
     * TCP port for embedded WireMock. Default 8090. Use {@code 0} for a dynamic free port (e.g. tests).
     */
    Integer wireMockPort,
    /**
     * When true, {@code /echo/emitter/**} calls the real upstream first, persists 2xx responses under {@code captures/live-cache/},
     * and on configured failures returns the last matching cached response.
     */
    Boolean liveWithCacheEnabled,
    /**
     * Base URL of the real API (scheme + host + optional path prefix). Concatenated with the path after {@code /echo/emitter}.
     */
    String upstreamBaseUrl,
    /**
     * Dev only: trust any TLS certificate for the upstream (same idea as {@code CAPTURE_INSECURE_SSL} on capture).
     */
    Boolean upstreamInsecureSsl,
    /**
     * When true, transport/TLS/DNS/timeout failures consult the live cache.
     */
    Boolean cacheFallbackOnTransport,
    /**
     * Comma-separated HTTP status rules for cache fallback, e.g. {@code 5xx}, {@code non-2xx}, {@code 500,502}.
     */
    String cacheFallbackHttpStatuses,
    /**
     * Header names (case-insensitive) excluded from the cache signature (e.g. {@code authorization}).
     */
    List<String> cacheMatchHeaderExcludes,
    /**
     * When non-empty, only these header names (case-insensitive) participate in the cache signature.
     */
    List<String> cacheMatchHeaderIncludes
) {
    public EmitterProperties {
        if (capturesDir == null || capturesDir.isBlank()) {
            capturesDir = "captures";
        }
        if (wireMockPort == null) {
            wireMockPort = 8090;
        }
        if (liveWithCacheEnabled == null) {
            liveWithCacheEnabled = false;
        }
        if (upstreamInsecureSsl == null) {
            upstreamInsecureSsl = false;
        }
        if (cacheFallbackOnTransport == null) {
            cacheFallbackOnTransport = true;
        }
        if (cacheFallbackHttpStatuses == null || cacheFallbackHttpStatuses.isBlank()) {
            cacheFallbackHttpStatuses = "5xx";
        }
        if (upstreamBaseUrl == null) {
            upstreamBaseUrl = "";
        }
        if (cacheMatchHeaderExcludes == null) {
            cacheMatchHeaderExcludes = List.of();
        }
        if (cacheMatchHeaderIncludes == null) {
            cacheMatchHeaderIncludes = List.of();
        }
    }
}
