package com.wordbingo.repository;

import com.wordbingo.entity.Player;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlayerRepository extends JpaRepository<Player, UUID> {
    List<Player> findByRoomIdAndIsKickedFalse(UUID roomId);

    Optional<Player> findByIdAndRoomCode(UUID id, String roomCode);

    long countByRoomIdAndIsKickedFalse(UUID roomId);
}
