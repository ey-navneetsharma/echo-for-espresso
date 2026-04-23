package com.echo.emitter.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * True when live+cache mode is on and a non-blank upstream base URL is configured.
 */
public class LiveCacheUpstreamEnabledCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String live = context.getEnvironment().getProperty("echo.emitter.live-with-cache-enabled", "false");
        if (!Boolean.parseBoolean(live)) {
            return false;
        }
        String url = context.getEnvironment().getProperty("echo.emitter.upstream-base-url", "");
        return url != null && !url.isBlank();
    }
}
