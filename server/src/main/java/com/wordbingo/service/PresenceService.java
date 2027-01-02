package com.wordbingo.service;

import com.wordbingo.config.Membership;
import com.wordbingo.config.SocketAccess;
import com.wordbingo.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PresenceService {
    private final ActivePresence activePresence;
    private final JdbcTemplate db;
    private final SocketAccess sockets;
    private final SimpMessagingTemplate broker;
    private final JwtUtil jwt;
    private final GameControl control;
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    @org.springframework.beans.factory.annotation.Value("${app.retention-hours:0}")
    private int retentionHours;

    // Expiry ends API access. Purge is separate and opt-in for existing installations.
    @Scheduled(fixedDelay=60000)
    @Transactional
    public void purge() {
        if (!control.isReady() || retentionHours <= 0) return;
        int removed = db.update("""
            delete from rooms where id in (
              select id from rooms where status='EXPIRED'
              and expires_at <= now() - (? * interval '1 hour')
              order by expires_at limit 100 for update skip locked)
            """,retentionHours);
        if (removed > 0) RoomService.afterCommit(() -> metrics.counter("game.rooms.purged").increment(removed));
    }

    public Map<String,Object> heartbeat(Membership.Member member) {
        // The filter has verified the token. Always consult the database for renewal.
        if (control.isReady() && member.expiry().isAfter(Instant.now().plusSeconds(600))) {
            var snapshot = activePresence.current(member.room(), member.id());
            if (snapshot != null) return snapshot;
        }
        // One small response lets connected players detect dropped events without
        // continually reloading every player's name, the board and the questions.
        var rows = db.queryForList("""
            with member as materialized (
                select p.id,p.is_host,r.id as room_id,r.status,r.attempt_id,g.revision
                from players p join rooms r on p.room_id=r.id
                left join game_sessions g on g.id=r.attempt_id
                where p.id=? and not p.is_kicked and r.code=? and r.status<>'EXPIRED'
                  and (r.status in ('ACTIVE','PREPARING') or r.expires_at>now())
            ), pulse as (
                update players p set last_seen_at=now() from member m
                where m.status='LOBBY' and m.id=p.id and not p.is_kicked
            )
            select m.is_host,m.status,m.attempt_id as "sessionId",m.revision,
                (select count(*) from players x where x.room_id=m.room_id and not x.is_kicked) as "playerCount"
            from member m
            """,member.id(),member.room());
        if (rows.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "MEMBERSHIP_REQUIRED");
        var state = rows.get(0);
        boolean host = Boolean.TRUE.equals(state.remove("is_host"));
        if (!member.expiry().isAfter(Instant.now().plusSeconds(600)))
            state.put("token",jwt.generate(member.id(),member.room(),host));
        return state;
    }

    @Transactional
    public void leave(String code, UUID id) {
        remove(code,id,false);
    }

    private void remove(String code,UUID id,boolean stale) {
        var rooms = db.queryForList("select id,host_player_id,status from rooms where code=? for update",code);
        if (rooms.isEmpty()) return;
        var room = rooms.get(0);
        if (!"LOBBY".equals(room.get("status"))) return;
        var roomId = room.get("id");
        int changed = db.update("""
            update players set is_kicked=true,is_host=false,disconnected_at=now()
            where id=? and room_id=? and not is_kicked and (not ? or last_seen_at < now()-interval '60 seconds')
            """,id,roomId,stale);
        if (changed == 0) return;
        if (id.equals(room.get("host_player_id"))) {
            var next = db.queryForList("""
                select id from players where room_id=? and not is_kicked
                and last_seen_at>=now()-interval '60 seconds' order by connected_at,id limit 1
                """,UUID.class,roomId);
            if (next.isEmpty()) db.update("update rooms set status='EXPIRED',expires_at=now(),host_player_id=null where id=?",roomId);
            else {
                db.update("update players set is_host=true where id=?",next.get(0));
                db.update("update rooms set host_player_id=? where id=?",next.get(0),roomId);
            }
        }
        RoomService.afterCommit(() -> {
            sockets.revoke(id);
            broker.convertAndSend("/topic/room/"+code, (Object) Map.of("event","PLAYER_LEFT","playerId",id));
        });
    }

    @Scheduled(fixedDelay=15000)
    @Transactional
    public void clean() {
        if (!control.isReady()) return;
        db.update("update rooms set status='EXPIRED' where status in ('LOBBY','FINISHED') and expires_at<=now()");
        var stale = db.queryForList("""
            select r.code,p.id from rooms r
            cross join lateral (
                select id from players where room_id=r.id and not is_kicked
                    and last_seen_at<now()-interval '60 seconds' limit 200
            ) p
            where r.status='LOBBY' order by r.code limit 200
            """);
        for (var p : stale) remove((String)p.get("code"), (UUID)p.get("id"),true);
    }
}
