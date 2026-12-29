package com.wordbingo.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class JoinRoomRequest {
    @NotBlank
    @Size(min = 2, max = 20)
    private String displayName;
    public void setDisplayName(String name) { displayName = name == null ? null : name.strip(); }
}
