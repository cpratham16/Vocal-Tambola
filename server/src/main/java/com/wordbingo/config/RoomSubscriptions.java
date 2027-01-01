package com.wordbingo.config;

import org.springframework.messaging.Message;
import org.springframework.messaging.simp.broker.AbstractSubscriptionRegistry;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import java.util.HashMap;
import java.util.Map;

/**
 * SocketAccess permits only exact topics. Spring resolves private destinations
 * to per-session queues before registration. Index both directions so the first
 * receipt for each player does not scan every subscription on the server.
 */
public final class RoomSubscriptions extends AbstractSubscriptionRegistry {
    private final Map<String,Map<String,String>> sessions = new HashMap<>();
    private final Map<String,LinkedMultiValueMap<String,String>> topics = new HashMap<>();

    @Override protected synchronized void addSubscriptionInternal(
            String session, String id, String destination, Message<?> message) {
        var ids = sessions.computeIfAbsent(session, key -> new HashMap<>());
        if (ids.putIfAbsent(id,destination) != null) return;
        topics.computeIfAbsent(destination,key -> new LinkedMultiValueMap<>()).add(session,id);
    }

    @Override protected synchronized void removeSubscriptionInternal(
            String session, String id, Message<?> message) {
        var ids = sessions.get(session);
        if (ids == null) return;
        String destination = ids.remove(id);
        if (destination != null) remove(session,id,destination);
        if (ids.isEmpty()) sessions.remove(session);
    }

    @Override public synchronized void unregisterAllSubscriptions(String session) {
        var ids = sessions.remove(session);
        if (ids != null) ids.forEach((id,destination) -> remove(session,id,destination));
    }

    private void remove(String session, String id, String destination) {
        var subscribers = topics.get(destination);
        var ids = subscribers.get(session);
        ids.remove(id);
        if (ids.isEmpty()) subscribers.remove(session);
        if (subscribers.isEmpty()) topics.remove(destination);
    }

    @Override protected synchronized MultiValueMap<String,String> findSubscriptionsInternal(
            String destination, Message<?> message) {
        // The broker iterates outside the monitor, concurrently with disconnects.
        var subscribers = topics.get(destination);
        return subscribers == null ? new LinkedMultiValueMap<>() : subscribers.deepCopy();
    }
}
