package com.wordbingo.entity;

import jakarta.persistence.*;
import lombok.*;
import java.util.UUID;

@Entity
@Table(name = "player_scores", uniqueConstraints = @UniqueConstraint(columnNames = { "session_id", "player_id" }))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlayerScore {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "total_score", nullable = false)
    @Builder.Default
    private int totalScore = 0;

    @Column(name = "correct_count", nullable = false)
    @Builder.Default
    private short correctCount = 0;

    @Column(name = "max_streak", nullable = false)
    @Builder.Default
    private short maxStreak = 0;

    @Column(name = "bingo_achieved", nullable = false)
    @Builder.Default
    private boolean bingoAchieved = false;

    @Column(name = "bingo_bonus", nullable = false)
    @Builder.Default
    private short bingoBonus = 0;

    @Column(name = "rank")
    private Short rank;
}
