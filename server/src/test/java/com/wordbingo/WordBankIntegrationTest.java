package com.wordbingo;

import com.sun.net.httpserver.HttpServer;
import com.wordbingo.service.LlmService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WordBankIntegrationTest {
    private HttpServer server;
    private LlmService service;
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final String token = UUID.randomUUID().toString();
    private final ValueOperations<String,String> values = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @BeforeEach void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/call", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401,-1);
                    return;
                }
                var request = json.readTree(exchange.getRequestBody());
                if (request.at("/input/grid_size").asInt() != 20) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }
                var data = body.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,data.length);
                exchange.getResponseBody().write(data);
            }
        });
        server.start();
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        service = new LlmService(WebClient.builder(),redis,json,metrics);
        ReflectionTestUtils.setField(service,"url","http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(service,"token",token);
        ReflectionTestUtils.setField(service,"cache",true);
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void cacheFailureDoesNotDiscardValidGeneration() {
        var expected = LlmService.offline("HARD",10,"ANTONYM",new Random(7));
        body.set(json.writeValueAsString(Map.of("content",expected)));
        when(values.get(anyString())).thenThrow(new IllegalStateException());
        doThrow(new IllegalStateException()).when(values).set(anyString(),anyString(),any(java.time.Duration.class));
        assertThat(service.generateWordBank("HARD",10,"ANTONYM")).isEqualTo(expected);
        assertThat(calls.get()).isEqualTo(1);
        assertThat(metrics.get("game.bank").tag("outcome","cache_write_error").counter().count()).isEqualTo(1);
    }

    @Test void corruptCacheAndBadResponseUseValidatedFallback() {
        when(values.get(anyString())).thenReturn("{}");
        body.set("not JSON");
        var result = service.generateWordBank("EASY",10,"SYNONYM");
        assertThat(result.questions()).hasSize(10).allMatch(q -> q.clueType().equals("SYNONYM"));
        assertThat(calls.get()).isBetween(1,2);
        verify(values,never()).set(anyString(),anyString(),any(java.time.Duration.class));
    }

    @Test void cacheHitNeedsNoProviderCall() {
        var expected = LlmService.offline("MEDIUM",10,"MIXED",new Random(42));
        when(values.get(anyString())).thenReturn(json.writeValueAsString(expected));
        assertThat(service.generateWordBank("MEDIUM",10,"MIXED")).isEqualTo(expected);
        assertThat(calls.get()).isZero();
    }
}
