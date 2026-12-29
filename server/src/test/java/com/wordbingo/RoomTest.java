package com.wordbingo;

import com.wordbingo.entity.Room;
import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class RoomTest {
    @Test void newRoomsStartInLobby() {
        assertThat(Room.builder().build().getStatus()).isEqualTo("LOBBY");
    }
}
