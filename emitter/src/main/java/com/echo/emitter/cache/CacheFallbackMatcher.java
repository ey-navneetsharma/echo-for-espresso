package com.echo.emitter.cache;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntPredicate;

/**
 * Decides whether an upstream HTTP status or transport failure should trigger a cache lookup.
 */
public final class CacheFallbackMatcher {

    private final boolean fallbackOnTransport;
    private final List<IntPredicate> statusPredicates;

    private CacheFallbackMatcher(boolean fallbackOnTransport, List<IntPredicate> statusPredicates) {
        this.fallbackOnTransport = fallbackOnTransport;
        this.statusPredicates = List.copyOf(statusPredicates);
    }

    public static CacheFallbackMatcher parse(boolean fallbackOnTransport, String statusSpec) {
        List<IntPredicate> predicates = new ArrayList<>();
        if (statusSpec != null && !statusSpec.isBlank()) {
            for (String raw : statusSpec.split(",")) {
                String token = raw.trim().toLowerCase(Locale.ROOT);
                if (token.isEmpty()) {
                    continue;
                }
                switch (token) {
                    case "5xx" -> predicates.add(code -> code >= 500 && code <= 599);
                    case "4xx" -> predicates.add(code -> code >= 400 && code <= 499);
                    case "non-2xx" -> predicates.add(code -> code < 200 || code >= 300);
                    case "non-3xx" -> predicates.add(code -> code < 300 || code >= 400);
                    default -> {
                        try {
                            int exact = Integer.parseInt(token);
                            predicates.add(code -> code == exact);
                        } catch (NumberFormatException ignored) {
                            // skip unknown token
                        }
                    }
                }
            }
        }
        return new CacheFallbackMatcher(fallbackOnTransport, predicates);
    }

    public boolean fallbackOnTransport() {
        return fallbackOnTransport;
    }

    public boolean matchesHttpStatus(int statusCode) {
        return statusPredicates.stream().anyMatch(p -> p.test(statusCode));
    }
}
