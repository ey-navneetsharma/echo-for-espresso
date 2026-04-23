package com.echo.emitter.cache;

import com.echo.emitter.config.EmitterProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LiveResponseCache {

    private static final String LIVE_CACHE_SUBDIR = "live-cache";

    private final Path cacheDir;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, CachedExchange> memory = new ConcurrentHashMap<>();

    public LiveResponseCache(EmitterProperties properties, ObjectMapper objectMapper) {
        this.cacheDir = Path.of(properties.capturesDir()).toAbsolutePath().resolve(LIVE_CACHE_SUBDIR);
        this.objectMapper = objectMapper;
    }

    /**
     * Persists a successful upstream exchange for later fallback.
     */
    public void put(
            String signatureHex,
            HttpMethod method,
            String pathWithQuery,
            HttpHeaders requestHeaders,
            byte[] requestBody,
            int responseStatus,
            HttpHeaders responseHeaders,
            byte[] responseBody
    ) throws IOException {
        Files.createDirectories(cacheDir);
        CachedExchange entry = new CachedExchange(
            signatureHex,
            method.name(),
            pathWithQuery,
            headersToMap(requestHeaders),
            java.util.Base64.getEncoder().encodeToString(requestBody != null ? requestBody : new byte[0]),
            responseStatus,
            headersToMap(responseHeaders),
            java.util.Base64.getEncoder().encodeToString(responseBody != null ? responseBody : new byte[0])
        );
        Path target = cacheDir.resolve(signatureHex + ".json");
        Path tmp = cacheDir.resolve(signatureHex + ".json.tmp");
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), entry);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        memory.put(signatureHex, entry);
    }

    public CachedExchange get(String signatureHex) throws IOException {
        CachedExchange cached = memory.get(signatureHex);
        if (cached != null) {
            return cached;
        }
        Path file = cacheDir.resolve(signatureHex + ".json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        CachedExchange loaded = objectMapper.readValue(file.toFile(), CachedExchange.class);
        memory.put(signatureHex, loaded);
        return loaded;
    }

    private static Map<String, List<String>> headersToMap(HttpHeaders headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        headers.forEach((name, values) -> {
            if (name != null && values != null && !values.isEmpty() && !isHopByHop(name)) {
                map.put(name, new ArrayList<>(values));
            }
        });
        return map;
    }

    private static boolean isHopByHop(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return "connection".equals(lower) || "keep-alive".equals(lower)
            || "transfer-encoding".equals(lower) || "host".equals(lower);
    }
}
