package com.wordbingo.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "player_responses", uniqueConstraints = @UniqueConstraint(columnNames = { "session_id", "player_id",
        "round_index" }))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlayerResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "round_index", nullable = false)
    private short roundIndex;

    @Column(name = "selected_word", length = 50)
    private String selectedWord;

    @Column(name = "is_correct", nullable = false)
    @Builder.Default
    private boolean correct = false;

    @Column(name = "score_earned", nullable = false)
    @Builder.Default
    private short scoreEarned = 0;

    @Column(name = "streak_at_time", nullable = false)
    @Builder.Default
    private short streakAtTime = 0;

    @Column(name = "remaining_sec")
    private Short remainingSec;

    @Column(name = "answered_at")
    private Instant answeredAt;
}
