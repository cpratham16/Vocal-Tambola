package com.wordbingo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Map;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
class RoomIntegrationTest {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @LocalServerPort int port;

    Map<?, ?> create() {
        return http.postForObject("/api/rooms", Map.of("hostDisplayName", "Host", "maxPlayers", 20,
                "difficulty", "HARD", "questionCount", 10, "timePerQuestion", 10,
                "questionType", "SYNONYM"), Map.class);
    }

    HttpEntity<Void> bearer(Map<?, ?> user) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth((String) user.get("token"));
        return new HttpEntity<>(h);
    }

    @Test void requiresActiveRoomMembership() {
        var host = create();
        String path = "/api/rooms/" + host.get("roomCode");
        var other = create();
        var guest = http.postForObject(path + "/join", Map.of("displayName", " Guest "), Map.class);
        assertThat(http.getForEntity(path, String.class).getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(other), String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(host), String.class).getBody()).contains("\"isHost\":true");
        assertThat(http.exchange(path + "/start", HttpMethod.POST, bearer(guest), String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(path + "/players/" + other.get("playerId"), HttpMethod.DELETE,
                bearer(host), String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(http.exchange(path + "/players/" + guest.get("playerId"), HttpMethod.DELETE,
                bearer(host), String.class).getStatusCode().value()).isEqualTo(204);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(guest), String.class).getStatusCode().value()).isEqualTo(403);
    }

    @Test void receivesJoinOnRealSubscription() throws Exception {
        var host = create();
        var code = host.get("roomCode");
        assertThat(code.toString()).hasSize(6);
        var frames = new LinkedBlockingQueue<String>();
        var socket = HttpClient.newHttpClient().newWebSocketBuilder()
            .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/websocket"), new WebSocket.Listener() {
                public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                    frames.add(data.toString());
                    ws.request(1);
                    return null;
                }
            }).get(10, TimeUnit.SECONDS);
        try {
            socket.sendText("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer "
                    + host.get("token") + "\n\n\0", true).join();
            assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED");
            socket.sendText("SUBSCRIBE\nid:room\ndestination:/topic/room/" + code + "\n\n\0", true).join();
            // The simple broker has no subscription receipts.
            Thread.sleep(250);
            var guest = http.postForEntity("/api/rooms/" + code + "/join", Map.of("displayName", "Guest"), Map.class);
            assertThat(guest.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(frames.poll(5, TimeUnit.SECONDS)).contains("PLAYER_JOINED");
        } finally {
            socket.abort();
        }
    }
}
