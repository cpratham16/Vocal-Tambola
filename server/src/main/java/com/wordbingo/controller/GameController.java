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
            @Payload Map<String, Object> payload, java.security.Principal principal) {
        gameOrchestrator.receiveAnswer(code, principal.getName(), (String) payload.get("selectedWord"),
                System.currentTimeMillis());
    }
}
