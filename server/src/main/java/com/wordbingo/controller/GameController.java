package com.wordbingo.controller;

import com.wordbingo.service.GameOrchestrator;
import com.wordbingo.service.AnswerWriter;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.*;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;
import java.security.Principal;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class GameController {
    private final AnswerWriter writer;

    @MessageMapping("/game/{code}/answer")
    @SendToUser(value="/queue/receipts", broadcast=false)
    public CompletableFuture<GameOrchestrator.Receipt> answer(@DestinationVariable String code,
            @Payload GameOrchestrator.Answer command, Principal principal) {
        return writer.submit(code, UUID.fromString(principal.getName()), command);
    }
}
