package com.wordbingo.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "players")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Player {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(name = "display_name", nullable = false, length = 30)
    private String displayName;

    @Column(name = "is_host", nullable = false)
    @Builder.Default
    private boolean isHost = false;

    @Column(name = "connected_at", nullable = false)
    @Builder.Default
    private Instant connectedAt = Instant.now();

    @Column(name = "disconnected_at")
    private Instant disconnectedAt;

    @Column(name = "is_kicked", nullable = false)
    @Builder.Default
    private boolean isKicked = false;
}
