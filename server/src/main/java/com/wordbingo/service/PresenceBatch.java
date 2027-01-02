package com.wordbingo.service;

import com.wordbingo.config.Membership;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;

/** Combine concurrent pulses on the request threads, with no background backlog. */
@Component
@RequiredArgsConstructor
public class PresenceBatch {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    @org.springframework.beans.factory.annotation.Value("${app.batch-presence:false}")
    private boolean grouped;

    private record Key(UUID id, String room) {}
    private record Request(Key key, CompletableFuture<Map<String,Object>> result) {}
    private static final class Lane {
        final ArrayBlockingQueue<Request> waiting = new ArrayBlockingQueue<>(64);
    }
    private final Lane[] lanes = {new Lane(), new Lane()};

    Map<String,Object> heartbeat(Membership.Member member) {
        var key = new Key(member.id(), member.room());
        if (!grouped) return read(List.of(key)).get(key);
        var lane = lanes[Math.floorMod(key.id().hashCode(), lanes.length)];
        var request = new Request(key, new CompletableFuture<>());
        // Above the queue limit, let the caller use the ordinary one-row query.
        if (!lane.waiting.offer(request)) return read(List.of(key)).get(key);
        synchronized (lane) {
            // The previous request may already have included us. Requests arriving
            // during this database call will share the next autocommit statement.
            if (!request.result().isDone()) {
                var group = new ArrayList<Request>();
                lane.waiting.drainTo(group);
                try {
                    var rows = read(group.stream().map(Request::key).distinct().toList());
                    for (var item : group) {
                        var row = rows.get(item.key());
                        // Each caller may add its own renewal token, even across tabs.
                        item.result().complete(row == null ? null : new HashMap<>(row));
                    }
                } catch (RuntimeException e) {
                    group.forEach(item -> item.result().completeExceptionally(e));
                }
            }
        }
        return request.result().join();
    }

    private Map<Key,Map<String,Object>> read(List<Key> keys) {
        boolean single = keys.size() == 1;
        String source = single ? "(select ?::uuid as id, ?::text as room) k"
                : "jsonb_to_recordset(?::jsonb) as k(id uuid,room text)";
        Object[] args = single ? new Object[]{keys.get(0).id(),keys.get(0).room()}
                : new Object[]{mapper.writeValueAsString(keys)};
        var rows = db.queryForList("""
            with member as materialized (
                select p.id,r.code,p.is_host,r.id as room_id,r.status,r.attempt_id,g.revision
                from %s
                join players p on p.id=k.id and not p.is_kicked
                join rooms r on r.id=p.room_id and r.code=k.room::char(6) and length(k.room)=6
                left join game_sessions g on g.id=r.attempt_id
                where r.status<>'EXPIRED' and (r.status in ('ACTIVE','PREPARING') or r.expires_at>now())
            ), pulse as (
                update players p set last_seen_at=now() from member m
                where m.status='LOBBY' and m.id=p.id and not p.is_kicked
            )
            select m.id,m.code,m.is_host,m.status,m.attempt_id as "sessionId",m.revision,
                (select count(*) from players x where x.room_id=m.room_id and not x.is_kicked) as "playerCount"
            from member m
            """.formatted(source),args);
        var found = new HashMap<Key,Map<String,Object>>();
        for (var row : rows) {
            var key = new Key((UUID)row.remove("id"), (String)row.remove("code"));
            found.put(key,row);
        }
        return found;
    }
}
