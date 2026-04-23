package com.echo.emitter.handler;

import com.echo.emitter.cache.CacheFallbackMatcher;
import com.echo.emitter.cache.CachedExchange;
import com.echo.emitter.cache.LiveResponseCache;
import com.echo.emitter.cache.RequestSignature;
import com.echo.emitter.client.WireMockForwardClient;
import com.echo.emitter.config.EmitterProperties;
import com.echo.emitter.upstream.UpstreamClient;
import com.echo.emitter.upstream.UpstreamResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Component
public class EmitterHandler {

    private static final String EMITTER_PREFIX = "/echo/emitter";
    private static final String BACKEND_DOWN_MESSAGE = "Backend is down: no recorded response for this request";

    private final WireMockForwardClient wireMockForwardClient;
    private final EmitterProperties properties;
    private final ObjectProvider<UpstreamClient> upstreamClient;
    private final LiveResponseCache liveResponseCache;
    private final ObjectMapper objectMapper;

    private CacheFallbackMatcher fallbackMatcher;

    public EmitterHandler(
            WireMockForwardClient wireMockForwardClient,
            EmitterProperties properties,
            ObjectProvider<UpstreamClient> upstreamClient,
            LiveResponseCache liveResponseCache,
            ObjectMapper objectMapper
    ) {
        this.wireMockForwardClient = wireMockForwardClient;
        this.properties = properties;
        this.upstreamClient = upstreamClient;
        this.liveResponseCache = liveResponseCache;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void initFallbackMatcher() {
        this.fallbackMatcher = CacheFallbackMatcher.parse(
            properties.cacheFallbackOnTransport(),
            properties.cacheFallbackHttpStatuses()
        );
    }

    public Mono<ServerResponse> replay(ServerRequest request) {
        String path = request.path();
        if (!path.startsWith(EMITTER_PREFIX)) {
            return ServerResponse.status(HttpStatus.BAD_REQUEST).build();
        }
        String stubPath = path.substring(EMITTER_PREFIX.length());
        if (stubPath.isEmpty()) {
            stubPath = "/";
        }
        String query = request.uri().getRawQuery();
        String pathWithQuery = query != null && !query.isBlank() ? stubPath + "?" + query : stubPath;
        HttpMethod method = request.method();
        HttpHeaders headers = request.headers().asHttpHeaders();
        var body = request.bodyToFlux(DataBuffer.class);

        if (Boolean.TRUE.equals(properties.liveWithCacheEnabled())) {
            if (properties.upstreamBaseUrl() == null || properties.upstreamBaseUrl().isBlank()) {
                return ServerResponse.status(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue("echo.emitter.upstream-base-url is required when echo.emitter.live-with-cache-enabled is true.");
            }
            UpstreamClient client = upstreamClient.getIfAvailable();
            if (client == null) {
                return ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.TEXT_PLAIN)
                    .bodyValue("Upstream client is not available; check echo.emitter.upstream-base-url and live-with-cache-enabled.");
            }
            return replayLive(client, method, pathWithQuery, headers, body);
        }

        return wireMockForwardClient.forward(method, pathWithQuery, headers, body)
            .flatMap(response -> {
                if (response.statusCode() == HttpStatus.NOT_FOUND) {
                    return ServerResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.TEXT_PLAIN)
                        .bodyValue(BACKEND_DOWN_MESSAGE);
                }
                var resp = ServerResponse.status(response.statusCode())
                    .headers(h -> response.headers().asHttpHeaders().forEach((name, values) -> {
                        if (!isHopByHop(name)) {
                            h.addAll(name, values);
                        }
                    }));
                return response.bodyToMono(byte[].class)
                    .defaultIfEmpty(new byte[0])
                    .flatMap(bytes -> bytes.length > 0 ? resp.bodyValue(bytes) : resp.build());
            })
            .switchIfEmpty(ServerResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue(BACKEND_DOWN_MESSAGE))
            .onErrorResume(e -> ServerResponse.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue(BACKEND_DOWN_MESSAGE));
    }

    private Mono<ServerResponse> replayLive(
            UpstreamClient upstream,
            HttpMethod method,
            String pathWithQuery,
            HttpHeaders headers,
            Flux<DataBuffer> bodyFlux
    ) {
        List<String> includes = properties.cacheMatchHeaderIncludes().stream()
            .filter(Objects::nonNull)
            .map(s -> s.toLowerCase(Locale.ROOT))
            .toList();
        List<String> excludes = properties.cacheMatchHeaderExcludes().stream()
            .filter(Objects::nonNull)
            .map(s -> s.toLowerCase(Locale.ROOT))
            .toList();

        return bodyFlux.collectList()
            .flatMap(buffers -> {
                byte[] bodyBytes = mergeBuffers(buffers);
                String signatureHex = RequestSignature.hexDigest(method, pathWithQuery, bodyBytes, headers, includes, excludes);
                String base = properties.upstreamBaseUrl().trim();
                if (base.endsWith("/") && pathWithQuery.startsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }
                String absoluteUrl = base + pathWithQuery;
                return upstream.exchange(method, absoluteUrl, headers, bodyBytes)
                    .flatMap(result -> handleUpstreamResult(signatureHex, method, pathWithQuery, headers, bodyBytes, result));
            });
    }

    private Mono<ServerResponse> handleUpstreamResult(
            String signatureHex,
            HttpMethod method,
            String pathWithQuery,
            HttpHeaders requestHeaders,
            byte[] requestBody,
            UpstreamResult result
    ) {
        if (result instanceof UpstreamResult.TransportFailure tf) {
            if (!fallbackMatcher.fallbackOnTransport()) {
                return transportErrorResponse(tf);
            }
            return Mono.fromCallable(() -> {
                    try {
                        return liveResponseCache.get(signatureHex);
                    } catch (IOException e) {
                        return null;
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(cached -> cached != null ? fromCached(cached) : transportErrorResponse(tf));
        }
        UpstreamResult.HttpResponse hr = (UpstreamResult.HttpResponse) result;
        int statusCode = hr.status();
        if (statusCode >= 200 && statusCode <= 299) {
            return Mono.fromRunnable(() -> {
                    try {
                        liveResponseCache.put(
                            signatureHex,
                            method,
                            pathWithQuery,
                            requestHeaders,
                            requestBody,
                            hr.status(),
                            hr.headers(),
                            hr.body()
                        );
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .then(fromUpstream(hr))
                .onErrorResume(e -> fromUpstream(hr));
        }
        if (fallbackMatcher.matchesHttpStatus(hr.status())) {
            return Mono.fromCallable(() -> {
                    try {
                        return liveResponseCache.get(signatureHex);
                    } catch (IOException e) {
                        return null;
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(cached -> cached != null ? fromCached(cached) : fromUpstream(hr));
        }
        return fromUpstream(hr);
    }

    private Mono<ServerResponse> fromUpstream(UpstreamResult.HttpResponse hr) {
        var resp = ServerResponse.status(hr.status())
            .headers(h -> hr.headers().forEach((name, values) -> {
                if (!isHopByHop(name)) {
                    h.addAll(name, values);
                }
            }));
        byte[] body = hr.body();
        return body.length > 0 ? resp.bodyValue(body) : resp.build();
    }

    private Mono<ServerResponse> fromCached(CachedExchange cached) {
        var resp = ServerResponse.status(cached.responseStatus())
            .headers(h -> cached.responseHeadersAsHttpHeaders().forEach((name, values) -> {
                if (!isHopByHop(name)) {
                    h.addAll(name, values);
                }
            }));
        byte[] body = cached.responseBodyBytes();
        return body.length > 0 ? resp.bodyValue(body) : resp.build();
    }

    private Mono<ServerResponse> transportErrorResponse(UpstreamResult.TransportFailure tf) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("error", "UPSTREAM_TRANSPORT_ERROR");
        root.put("message", tf.message());
        try {
            byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
            return ServerResponse.status(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(bytes);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return ServerResponse.status(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("UPSTREAM_TRANSPORT_ERROR: " + tf.message());
        }
    }

    private static byte[] mergeBuffers(List<DataBuffer> buffers) {
        if (buffers == null || buffers.isEmpty()) {
            return new byte[0];
        }
        byte[] acc = new byte[0];
        for (DataBuffer buf : buffers) {
            byte[] chunk = new byte[buf.readableByteCount()];
            buf.read(chunk);
            acc = concat(acc, chunk);
        }
        return acc;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] c = new byte[a.length + b.length];
        System.arraycopy(a, 0, c, 0, a.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    private static boolean isHopByHop(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return "connection".equals(lower) || "keep-alive".equals(lower)
            || "transfer-encoding".equals(lower);
    }
}
