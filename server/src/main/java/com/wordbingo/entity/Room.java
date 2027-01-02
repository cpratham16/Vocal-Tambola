package com.wordbingo.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "rooms")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Room {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, columnDefinition = "char(6)")
    private String code;

    @Column(name = "host_player_id")
    private UUID hostPlayerId;
    private UUID attemptId;
    private String failure;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name="custom_bank", columnDefinition="text")
    private String customBank;

    @Builder.Default
    @Column(nullable = false, length = 10)
    private String status = "LOBBY"; // LOBBY | ACTIVE | FINISHED | EXPIRED

    @Column(name = "max_players", nullable = false)
    @Builder.Default
    private short maxPlayers = 30;

    @Column(nullable = false, length = 10)
    @Builder.Default
    private String difficulty = "MEDIUM";

    @Column(name = "question_count", nullable = false)
    @Builder.Default
    private short questionCount = 20;

    @Column(name = "time_per_question", nullable = false)
    @Builder.Default
    private short timePerQuestion = 20;

    @Column(name = "question_type", nullable = false, length = 10)
    @Builder.Default
    private String questionType = "MIXED";

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @OneToMany(mappedBy = "room", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Player> players = new ArrayList<>();
}
