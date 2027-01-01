package com.wordbingo.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.security.access.AccessDeniedException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class SocketAccess implements ChannelInterceptor {
    private final Membership membership;
    private final SocketRegistry transports;
    private final RateLimits limits;
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    private final Map<String, Membership.Member> sessions = new ConcurrentHashMap<>();

    @Override public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var a = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (a == null || a.getCommand() == null) return message;
        String id = a.getSessionId();
        switch (a.getCommand()) {
            case CONNECT, STOMP -> {
                String authorization = a.getFirstNativeHeader("Authorization");
                a.removeNativeHeader("Authorization");
                var member = membership.authenticate(authorization);
                if (!limits.allow(member.getName() + ":connect", 30)) throw denied();
                a.setUser(member);
                sessions.put(id, member);
                metrics.counter("game.socket.connections").increment();
            }
            case DISCONNECT, UNSUBSCRIBE -> { }
            case SUBSCRIBE, SEND -> {
                var m = sessions.get(id);
                if (m == null || !m.equals(a.getUser()) || !limits.allow(m.getName() + ":socket", 120)) throw denied();
                if (m.expired()) throw denied();
                String dest = a.getDestination();
                // Answer writes recheck membership and removal under the database lock.
                if (a.getCommand() == StompCommand.SUBSCRIBE) {
                    membership.check(m);
                    if (!Set.of("/topic/game/" + m.room(), "/topic/room/" + m.room(),
                            "/user/queue/receipts").contains(dest)) throw denied();
                } else if (!("/app/game/" + m.room() + "/answer").equals(dest)) throw denied();
            }
            default -> throw denied();
        }
        return message;
    }

    public boolean canDeliver(String id) {
        var member = sessions.get(id);
        return member != null && !member.expired();
    }

    public void revoke(UUID playerId) {
        sessions.forEach((id, m) -> {
            if (m.id().equals(playerId) && sessions.remove(id, m)) transports.close(id);
        });
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=30000)
    void closeExpired() {
        sessions.forEach((id, m) -> {
            if (m.expired() && sessions.remove(id,m)) transports.close(id);
        });
    }

    @EventListener public void disconnected(SessionDisconnectEvent event) {
        if (sessions.remove(event.getSessionId()) != null) metrics.counter("game.socket.disconnects").increment();
    }

    private AccessDeniedException denied() { return new AccessDeniedException("Access denied"); }
}
