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
    private int questionCount;
    private int timePerQuestion;
    private String questionType;
    private int maxPlayers;
    private List<PlayerDto> players;

    @Data
    @Builder
    public static class PlayerDto {
        private String playerId;
        private String displayName;
        @com.fasterxml.jackson.annotation.JsonProperty("isHost")
        private boolean isHost;
    }
}
