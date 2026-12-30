package com.wordbingo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.io.IOException;

@Component
public class SocketRegistry {
    private final Semaphore capacity;
    private final ConcurrentHashMap<String,WebSocketSession> transports = new ConcurrentHashMap<>();

    public SocketRegistry(@Value("${app.max-sockets:2048}") int maximum) {
        capacity = new Semaphore(maximum);
    }

    public WebSocketHandler decorate(WebSocketHandler delegate) {
        return new WebSocketHandlerDecorator(delegate) {
            @Override public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                if (!capacity.tryAcquire()) {
                    session.close(CloseStatus.SERVICE_OVERLOAD);
                    return;
                }
                transports.put(session.getId(),session);
                try { super.afterConnectionEstablished(session); }
                catch (Exception failure) { release(session); throw failure; }
            }
            @Override public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                try { super.afterConnectionClosed(session,status); }
                finally { release(session); }
            }
        };
    }

    private void release(WebSocketSession session) {
        if (transports.remove(session.getId(),session)) capacity.release();
    }

    public void close(String sessionId) {
        var connection = transports.get(sessionId);
        if (connection == null) return;
        try { connection.close(CloseStatus.POLICY_VIOLATION); }
        catch (IOException ignored) { release(connection); }
    }
}
