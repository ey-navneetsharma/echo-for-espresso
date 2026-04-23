package com.echo.emitter.cache;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CacheFallbackMatcherTest {

    @Test
    void parses5xxAndTransportDefaults() {
        CacheFallbackMatcher m = CacheFallbackMatcher.parse(true, "5xx");
        assertThat(m.fallbackOnTransport()).isTrue();
        assertThat(m.matchesHttpStatus(503)).isTrue();
        assertThat(m.matchesHttpStatus(404)).isFalse();
    }

    @Test
    void parsesNon2xx() {
        CacheFallbackMatcher m = CacheFallbackMatcher.parse(false, "non-2xx");
        assertThat(m.matchesHttpStatus(404)).isTrue();
        assertThat(m.matchesHttpStatus(200)).isFalse();
    }

    @Test
    void parsesExplicitCodes() {
        CacheFallbackMatcher m = CacheFallbackMatcher.parse(false, "502, 418");
        assertThat(m.matchesHttpStatus(502)).isTrue();
        assertThat(m.matchesHttpStatus(418)).isTrue();
        assertThat(m.matchesHttpStatus(500)).isFalse();
    }
}
