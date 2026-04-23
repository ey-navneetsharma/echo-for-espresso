package com.echo.emitter.upstream;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

/**
 * Calls the configured real API (full absolute URL built by the caller).
 */
public class UpstreamClient {

    private final WebClient webClient;

    public UpstreamClient(WebClient upstreamWebClient) {
        this.webClient = upstreamWebClient;
    }

    public Mono<UpstreamResult> exchange(
            HttpMethod method,
            String absoluteUrl,
            HttpHeaders headers,
            byte[] body
    ) {
        WebClient.RequestBodySpec spec = webClient
            .method(method)
            .uri(absoluteUrl)
            .headers(h -> headers.forEach((name, values) -> {
                if (!isHopByHop(name)) {
                    h.addAll(name, values);
                }
            }));

        var retrieve = body != null && body.length > 0
            ? spec.bodyValue(body).retrieve()
            : spec.retrieve();

        return retrieve
            .onStatus(status -> true, clientResponse -> Mono.empty())
            .toEntity(byte[].class)
            .map(entity -> {
                HttpHeaders responseHeaders = new HttpHeaders();
                entity.getHeaders().forEach(responseHeaders::addAll);
                byte[] responseBody = entity.getBody() != null ? entity.getBody() : new byte[0];
                return (UpstreamResult) new UpstreamResult.HttpResponse(
                    entity.getStatusCode().value(),
                    responseHeaders,
                    responseBody
                );
            })
            .onErrorResume(WebClientResponseException.class, e -> Mono.fromCallable(() ->
                (UpstreamResult) new UpstreamResult.HttpResponse(
                    e.getStatusCode().value(),
                    e.getHeaders(),
                    e.getResponseBodyAsByteArray() != null ? e.getResponseBodyAsByteArray() : new byte[0]
                )))
            .onErrorResume(e -> Mono.just(new UpstreamResult.TransportFailure(
                e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(),
                e
            )));
    }

    private static boolean isHopByHop(String name) {
        String lower = name.toLowerCase();
        return "connection".equals(lower) || "keep-alive".equals(lower)
            || "transfer-encoding".equals(lower)
            || "host".equals(lower);
    }
}
