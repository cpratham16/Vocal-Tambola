package com.wordbingo.service;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.concurrent.atomic.AtomicInteger;

/** One scheduler and in-process broker per database. A second instance must never abort the first one's games. */
@Component
public class GameControl {
    private final JdbcTemplate db;
    private final ConfigurableApplicationContext context;
    private final int maxRooms;
    private final String drainFile;
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger open = new AtomicInteger();
    private final MeterRegistry meters;
    private volatile Connection lease;
    private volatile boolean ready;

    public GameControl(JdbcTemplate db, MeterRegistry meters, ConfigurableApplicationContext context,
                       @Value("${app.max-rooms:100}") int maxRooms,
                       @Value("${app.drain-file:}") String drainFile) {
        if (maxRooms < 1) throw new IllegalArgumentException("Invalid room limit");
        this.db = db;
        this.context = context;
        this.maxRooms = maxRooms;
        this.drainFile = drainFile;
        this.meters = meters;
        meters.gauge("game.rooms.active",active);
        meters.gauge("game.rooms.open",open);
    }

    // This dedicated connection never goes back into the pool with a session lock still held.
    public synchronized void acquire() {
        if (lease != null) return;
        try {
            lease = java.util.Objects.requireNonNull(db.getDataSource()).getConnection();
            try (var query = lease.createStatement();
                 var row = query.executeQuery("select pg_try_advisory_lock(78264011)")) {
                if (!row.next() || !row.getBoolean(1))
                    throw new IllegalStateException("Another WordBingo instance owns this database");
            }
        } catch (SQLException e) { throw new IllegalStateException("Unable to acquire game ownership", e); }
    }

    public void markReady() { ready = true; }
    public boolean isReady() { return ready; }
    public boolean draining() { return !drainFile.isBlank() && Files.exists(Path.of(drainFile)); }

    public void admit(boolean creating) {
        if (!ready || draining()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DRAINING");
        if (creating) {
            // Serialize the check with all other creates, held until the caller commits.
            db.queryForList("select pg_advisory_xact_lock(78264012)");
            if (countOpen() >= maxRooms) {
                meters.counter("game.capacity.refused").increment();
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"ROOM_CAPACITY");
            }
        }
    }

    private int countOpen() {
        return db.queryForObject("select count(*) from rooms where status in ('ACTIVE','PREPARING','LOBBY')",Integer.class);
    }

    @Scheduled(fixedDelay=5000)
    public synchronized void verify() {
        if (!ready) return;
        try {
            if (!lease.isValid(2)) ready = false;
        } catch (SQLException e) { ready = false; }
        if (!ready) {
            // Closing the application lets Compose start a new owner and reconcile interrupted games.
            // Use a separate thread because shutdown also waits for scheduled tasks to finish.
            org.slf4j.LoggerFactory.getLogger(GameControl.class).error("Game ownership lost, shutting down");
            new Thread(context::close, "ownership-lost").start();
            return;
        }
        open.set(countOpen());
        active.set(db.queryForObject("select count(*) from rooms where status in ('ACTIVE','PREPARING')",Integer.class));
    }

    @PreDestroy public synchronized void release() throws SQLException {
        ready = false;
        if (lease != null) {
            try (Connection conn = lease) {
                if (conn.isValid(2)) {
                    try (var query = conn.createStatement()) {
                        query.execute("select pg_advisory_unlock(78264011)");
                    }
                }
            } finally { lease = null; }
        }
    }
}
