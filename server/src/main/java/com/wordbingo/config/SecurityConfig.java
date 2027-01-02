package com.wordbingo.config;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, Membership membership, RateLimits limits, com.wordbingo.service.GameControl control,
            @Value("${app.creates-per-minute:30}") int creates,
            @Value("${app.joins-per-minute:180}") int joins) throws Exception {
        // REST uses bearer headers only. Socket authentication happens on STOMP CONNECT.
        return http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.POST, "/api/rooms", "/api/rooms/*/join").permitAll()
                .requestMatchers("/ws/**", "/error", "/health", "/live", "/actuator/prometheus").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> fail(res, 401, "UNAUTHORIZED")))
            .addFilterBefore(new OncePerRequestFilter() {
                @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res,
                                                          FilterChain chain) throws ServletException, IOException {
                    String path = req.getRequestURI();
                    if (!path.startsWith("/api/")) {
                        chain.doFilter(req, res);
                        return;
                    }
                    if (!control.isReady()) {
                        fail(res,503,"NOT_READY");
                        return;
                    }
                    boolean create = path.equals("/api/rooms");
                    boolean join = path.matches("/api/rooms/[A-Za-z0-9]{6}/join");
                    if ("POST".equals(req.getMethod()) && (create || join)) {
                        if (!limits.allow(req.getRemoteAddr() + (create ? ":create" : ":join"), create ? creates : joins)) {
                            fail(res, 429, "TOO_MANY_REQUESTS");
                            return;
                        }
                    } else {
                        Membership.Member member;
                        try {
                            String auth = req.getHeader("Authorization");
                            // Only these two exact routes check live membership, removal and
                            // expiry in the same database statement as the response data.
                            boolean checksMember = ("POST".equals(req.getMethod()) &&
                                    path.matches("/api/rooms/[A-Za-z0-9]{6}/presence")) ||
                                    ("GET".equals(req.getMethod()) &&
                                    path.matches("/api/game/[A-Za-z0-9]{6}/results"));
                            member = checksMember ? membership.verifyToken(auth) : membership.authenticate(auth);
                        } catch (ResponseStatusException e) {
                            fail(res, e.getStatusCode().value(), "ACCESS_DENIED");
                            return;
                        }
                        String[] parts = path.split("/");
                        if (parts.length < 4 || !member.room().equalsIgnoreCase(parts[3])) {
                            fail(res, 403, "WRONG_ROOM");
                            return;
                        }
                        if (!limits.allow(member.getName() + ":" + req.getMethod(),
                                req.getMethod().equals("GET") ? 240 : 60)) {
                            fail(res, 429, "TOO_MANY_REQUESTS");
                            return;
                        }
                        SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(member, null, List.of()));
                    }
                    chain.doFilter(req, res);
                }
            }, UsernamePasswordAuthenticationFilter.class).build();
    }

    private static void fail(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + code + "\",\"message\":\"" + code + "\"}");
    }
}
