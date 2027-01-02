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
    @Pattern(regexp = "EASY|MEDIUM|HARD")
    private String difficulty; // EASY|MEDIUM|HARD
    @NotNull
    private Integer questionCount; // 10|15|20|25|30
    @NotNull
    private Integer timePerQuestion; // 10|15|20|25
    @NotBlank
    @Pattern(regexp = "SYNONYM|ANTONYM|MIXED")
    private String questionType;

    @Size(max = 24000)
    @lombok.ToString.Exclude
    private String vocabulary;

    public void setHostDisplayName(String name) { hostDisplayName = name == null ? null : name.strip(); } // SYNONYM|ANTONYM|MIXED
}
