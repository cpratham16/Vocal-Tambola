package com.wordbingo.repository;

import com.wordbingo.entity.GameSession;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface GameSessionRepository extends JpaRepository<GameSession, UUID> {
    Optional<GameSession> findByRoomId(UUID roomId);
}
