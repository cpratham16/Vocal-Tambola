package com.wordbingo.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.*;
import org.springframework.messaging.simp.*;
import org.springframework.messaging.simp.config.*;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final SocketAccess access;
    private final SocketRegistry sockets;
    @Value("${app.origins:http://localhost:5173,http://127.0.0.1:5173}")
    private String[] origins;
    @Value("${app.inbound-workers:0}")
    private int inboundWorkers;

    @org.springframework.context.annotation.Bean
    static org.springframework.beans.factory.config.BeanPostProcessor exactSubscriptions() {
        return new org.springframework.beans.factory.config.BeanPostProcessor() {
            @Override public Object postProcessBeforeInitialization(Object bean, String name) {
                if (bean instanceof org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler broker)
                    broker.setSubscriptionRegistry(new RoomSubscriptions());
                return bean;
            }
        };
    }

    @Override public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic", "/queue");
        config.setApplicationDestinationPrefixes("/app");
        config.setUserDestinationPrefix("/user");
        config.setPreservePublishOrder(true);
    }
    @Override public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(origins).withSockJS();
    }
    @Override public void configureClientInboundChannel(ChannelRegistration registration) {
        // A command waits for a durable commit before its receipt. The optional
        // scale profile reserves extra JDBC connections for HTTP and transitions.
        if (inboundWorkers > 0) registration.taskExecutor()
                .corePoolSize(inboundWorkers).maxPoolSize(inboundWorkers);
        registration.interceptors(access);
    }
    @Override public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override public Message<?> preSend(Message<?> msg, MessageChannel channel) {
                var headers = msg.getHeaders();
                if (SimpMessageHeaderAccessor.getMessageType(headers) == SimpMessageType.MESSAGE &&
                        !access.canDeliver(SimpMessageHeaderAccessor.getSessionId(headers))) return null;
                return msg;
            }
        });
    }
    @Override public void configureWebSocketTransport(WebSocketTransportRegistration transport) {
        transport.addDecoratorFactory(sockets::decorate);
        transport.setMessageSizeLimit(8192).setTimeToFirstMessage(10000);
    }
}
