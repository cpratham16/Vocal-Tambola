package com.wordbingo.util;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtUtil {

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration-ms}")
    private long expirationMs;

    private SecretKey key() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generate(UUID playerId, String roomCode, boolean isHost) {
        return Jwts.builder()
                .subject(playerId.toString())
                .claim("roomCode", roomCode)
                .claim("isHost", isHost)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + expirationMs))
                .signWith(key())
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isValid(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public UUID getPlayerId(String token) {
        return UUID.fromString(parse(token).getSubject());
    }

    public String getRoomCode(String token) {
        return parse(token).get("roomCode", String.class);
    }

    public boolean isHost(String token) {
        return Boolean.TRUE.equals(parse(token).get("isHost", Boolean.class));
    }
}
