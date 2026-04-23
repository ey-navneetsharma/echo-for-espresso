package com.echo.emitter.upstream;

import org.springframework.http.HttpHeaders;

/**
 * Outcome of calling the real upstream API.
 */
public sealed interface UpstreamResult {

    record HttpResponse(int status, HttpHeaders headers, byte[] body) implements UpstreamResult {
    }

    record TransportFailure(String message, Throwable cause) implements UpstreamResult {
    }
}
