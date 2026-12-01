package com.javaee.common.config;

import feign.Feign;
import feign.Logger;
import feign.RequestLine;
import feign.RetryableException;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/** Spring Cloud OpenFeign FeignClientsConfiguration defaults, exercised on a real Feign client. */
class FeignGlobalConfigTest {
    interface WriteApi { @RequestLine("POST /write") void write(); }

    @Test
    void failedWriteIsNotRetriedAndAuthorizationIsNotLogged() {
        FeignGlobalConfig config = new FeignGlobalConfig();
        AtomicInteger calls = new AtomicInteger();
        StringBuilder output = new StringBuilder();
        WriteApi api = Feign.builder().client((request, options) -> {
            calls.incrementAndGet();
            throw new IOException("simulated connection failure");
        }).retryer(config.feignRetryer()).options(config.feignOptions())
                .logger(new Logger() {
                    @Override protected void log(String key, String format, Object... args) {
                        output.append(String.format(format, args));
                    }
                }).logLevel(config.feignLoggerLevel())
                .requestInterceptor(request -> request.header("Authorization", "Bearer private-fixture"))
                .target(WriteApi.class, "http://test.invalid");
        assertThatThrownBy(api::write).isInstanceOf(RetryableException.class);
        assertThat(calls.get()).isEqualTo(1);
        assertThat(output.toString()).doesNotContain("private-fixture");
    }

    @Test
    void ordinaryCallsHaveFiniteShortTimeouts() {
        var options = new FeignGlobalConfig().feignOptions();
        assertThat(options.connectTimeoutMillis()).isBetween(1, 2000);
        assertThat(options.readTimeoutMillis()).isBetween(1, 5000);
    }
}
