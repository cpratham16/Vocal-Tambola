package com.wordbingo.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Single-owner only. Membership is frozen at countdown except for explicit removals. */
@Component
public class ActivePresence {
    private final ConcurrentHashMap<String, Roster> rooms = new ConcurrentHashMap<>();

    private static final class Roster {
        final UUID session;
        final Set<UUID> members;
        volatile Map<String,Object> state;

        Roster(UUID session, Set<UUID> members) {
            this.session = session;
            this.members = Set.copyOf(members);
        }
    }

    // Install a non-readable entry under the database room lock. A removal racing
    // the commit callback must be able to invalidate it before it becomes visible.
    void prepare(String code, UUID session, Set<UUID> members) {
        var roster = new Roster(session, members);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            public void afterCommit() { publish(code, session, 1, false); }

            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) rooms.remove(code, roster);
            }
        });
        rooms.put(code, roster);
    }

    void publish(String code, UUID session, long revision, boolean finished) {
        rooms.computeIfPresent(code, (key, roster) -> {
            if (!session.equals(roster.session)) return roster;
            if (finished) return null;
            if (roster.state == null || revision > (long) roster.state.get("revision")) {
                roster.state = Map.of("status", "ACTIVE", "sessionId", session,
                        "revision", revision, "playerCount", roster.members.size());
            }
            return roster;
        });
    }

    void invalidate(String code) { rooms.remove(code); }

    public Map<String,Object> current(String code, UUID member) {
        var roster = rooms.get(code);
        return roster != null && roster.members.contains(member) ? roster.state : null;
    }
}
