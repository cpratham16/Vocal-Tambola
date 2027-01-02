package com.wordbingo.config;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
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
    private static final Pattern JOIN = Pattern.compile("/api/rooms/[A-Za-z0-9]{6}/join");
    private static final Pattern PRESENCE = Pattern.compile("/api/rooms/[A-Za-z0-9]{6}/presence");
    private static final Pattern RESULTS = Pattern.compile("/api/game/[A-Za-z0-9]{6}/results");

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
                    boolean join = JOIN.matcher(path).matches();
                    if ("POST".equals(req.getMethod()) && (create || join)) {
                        if (!limits.allow(req.getRemoteAddr() + (create ? ":create" : ":join"), create ? creates : joins)) {
                            fail(res, 429, "TOO_MANY_REQUESTS");
                            return;
                        }
                    } else {
                        Membership.Member member;
                        try {
                            String auth = req.getHeader("Authorization");
                            // Presence checks the committed roster or database. Results
                            // check live membership together with the caller's attempts.
                            boolean checksMember = ("POST".equals(req.getMethod()) &&
                                    PRESENCE.matcher(path).matches()) ||
                                    ("GET".equals(req.getMethod()) &&
                                    RESULTS.matcher(path).matches());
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
