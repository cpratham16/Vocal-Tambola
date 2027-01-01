package com.wordbingo.config;

import com.wordbingo.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class Membership {
    private final JdbcTemplate db;
    private final JwtUtil jwt;

    public record Member(UUID id, String room, Instant expiry) implements Principal {
        public String getName() { return id.toString(); }
        public boolean expired() { return !Instant.now().isBefore(expiry); }
    }

    public Member authenticate(String header) {
        var member = verifyToken(header);
        check(member);
        return member;
    }

    Member verifyToken(String header) {
        if (header == null || !header.startsWith("Bearer ")) throw new ResponseStatusException(UNAUTHORIZED);
        Member member;
        try {
            var claims = jwt.parse(header.substring(7));
            member = new Member(UUID.fromString(claims.getSubject()), claims.get("roomCode", String.class),
                    claims.getExpiration().toInstant());
        } catch (io.jsonwebtoken.JwtException | IllegalArgumentException | NullPointerException e) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        if (member.expired()) throw new ResponseStatusException(UNAUTHORIZED);
        return member;
    }

    public void check(Member member) {
        if (member.expired()) throw new ResponseStatusException(UNAUTHORIZED);
        if (!Boolean.TRUE.equals(db.queryForObject("""
             select exists(select 1 from players p join rooms r on r.id=p.room_id
                 where p.id=? and r.code=? and not p.is_kicked and r.status <> 'EXPIRED'
                   and (r.status in ('ACTIVE','PREPARING') or r.expires_at > now()))
             """, Boolean.class, member.id(), member.room()))) {
            throw new ResponseStatusException(FORBIDDEN, "MEMBERSHIP_REQUIRED");
        }
    }
}
