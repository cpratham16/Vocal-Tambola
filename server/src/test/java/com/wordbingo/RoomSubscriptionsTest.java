package com.wordbingo;

import com.wordbingo.config.RoomSubscriptions;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.messaging.simp.SimpMessageType.*;

class RoomSubscriptionsTest {
    private Message<?> frame(SimpMessageType type, String session, String id, String topic) {
        var headers = SimpMessageHeaderAccessor.create(type);
        if (session != null) headers.setSessionId(session);
        if (id != null) headers.setSubscriptionId(id);
        if (topic != null) headers.setDestination(topic);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    @Test void matchesExactTopicsAndRemovesOnlyThisSession() {
        var registry = new RoomSubscriptions();
        var room = frame(MESSAGE,null,null,"/topic/game/ABCD23");
        var queue = frame(MESSAGE,null,null,"/queue/receipts-userA");
        registry.registerSubscription(frame(SUBSCRIBE,"A","1","/topic/game/ABCD23"));
        registry.registerSubscription(frame(SUBSCRIBE,"A","2","/topic/game/ABCD23"));
        registry.registerSubscription(frame(SUBSCRIBE,"A","3","/queue/receipts-userA"));
        registry.registerSubscription(frame(SUBSCRIBE,"B","1","/topic/game/ABCD23"));
        registry.registerSubscription(frame(SUBSCRIBE,"B","2","/queue/receipts-userB"));
        var initial = registry.findSubscriptions(room);
        assertThat(registry.findSubscriptions(queue)).containsOnlyKeys("A");
        assertThat(registry.findSubscriptions(frame(MESSAGE,null,null,"/topic/game/ABCD24"))).isEmpty();
        registry.unregisterSubscription(frame(UNSUBSCRIBE,"A","1",null));
        assertThat(registry.findSubscriptions(room).get("A")).containsExactly("2");
        registry.unregisterAllSubscriptions("A");
        registry.unregisterAllSubscriptions("A");
        assertThat(registry.findSubscriptions(room)).containsOnlyKeys("B");
        assertThat(registry.findSubscriptions(queue)).isEmpty();
        assertThat(initial.get("A")).containsExactly("1","2");
    }
}
