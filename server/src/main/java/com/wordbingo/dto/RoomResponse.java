package com.wordbingo.dto;

import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class RoomResponse {
    private String roomCode;
    private String status;
    private String failure;
    private String sessionId;
    private String difficulty;
    private boolean customVocabulary;
    private int questionCount;
    private int timePerQuestion;
    private String questionType;
    private int maxPlayers;
    private List<PlayerDto> players;

    @Builder
    public record PlayerDto(String playerId, String displayName, boolean isHost) {}
}
