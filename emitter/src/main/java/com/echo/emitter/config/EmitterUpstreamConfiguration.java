package com.echo.emitter.config;

import com.echo.emitter.upstream.UpstreamClient;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.DefaultUriBuilderFactory;
import reactor.netty.http.client.HttpClient;

import javax.net.ssl.SSLException;

@Configuration
@Conditional(LiveCacheUpstreamEnabledCondition.class)
public class EmitterUpstreamConfiguration {

    @Bean(name = "upstreamWebClient")
    public WebClient upstreamWebClient(EmitterProperties props) {
        DefaultUriBuilderFactory factory = new DefaultUriBuilderFactory();
        factory.setEncodingMode(DefaultUriBuilderFactory.EncodingMode.NONE);
        WebClient.Builder builder = WebClient.builder().uriBuilderFactory(factory);
        if (Boolean.TRUE.equals(props.upstreamInsecureSsl())) {
            try {
                var sslContext = SslContextBuilder.forClient()
                    .trustManager(InsecureTrustManagerFactory.INSTANCE)
                    .build();
                HttpClient httpClient = HttpClient.create()
                    .secure(spec -> spec.sslContext(sslContext));
                return builder.clientConnector(new ReactorClientHttpConnector(httpClient)).build();
            } catch (SSLException e) {
                throw new IllegalStateException("Failed to build insecure SSL context for upstream", e);
            }
        }
        return builder.build();
    }

    @Bean
    public UpstreamClient upstreamClient(@Qualifier("upstreamWebClient") WebClient upstreamWebClient) {
        return new UpstreamClient(upstreamWebClient);
    }
}
