package com.wordbingo.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class CreateRoomRequest {
    @NotBlank
    @Size(min = 2, max = 20)
    private String hostDisplayName;
    @NotNull
    private Integer maxPlayers; // 20 | 30 | 40
    @NotBlank
    private String difficulty; // EASY|MEDIUM|HARD
    @NotNull
    private Integer questionCount; // 10|15|20|25|30
    @NotNull
    private Integer timePerQuestion; // 10|15|20|25
    @NotBlank
    private String questionType; // SYNONYM|ANTONYM|MIXED
}
