package com.wordbingo.controller;

import com.wordbingo.service.GameOrchestrator;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.util.Map;

@Controller
@RequiredArgsConstructor
public class GameController {

    private final GameOrchestrator gameOrchestrator;

    /**
     * Receives answer submissions from players.
     * Client sends to: /app/game/{code}/answer
     */
    @MessageMapping("/game/{code}/answer")
    public void receiveAnswer(
            @DestinationVariable String code,
            @Payload Map<String, Object> payload) {
        String playerId = (String) payload.get("playerId");
        String selectedWord = (String) payload.get("selectedWord");
        long answeredAt = payload.containsKey("answeredAt")
                ? System.currentTimeMillis()
                : System.currentTimeMillis();
        gameOrchestrator.receiveAnswer(code, playerId, selectedWord, answeredAt);
    }
}
