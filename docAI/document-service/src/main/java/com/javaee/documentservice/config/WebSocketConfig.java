package com.javaee.documentservice.config;

import org.springframework.context.annotation.Configuration;
import com.javaee.common.utils.JwtUtils;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.service.DocumentAccessService;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.util.List;
import java.util.Set;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import tools.jackson.core.JacksonException;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    @Autowired private DocumentMapper documentMapper;
    @Autowired private DocumentAccessService documentAccessService;
    @Autowired private ObjectMapper objectMapper;
    @Value("${collaboration.allowed-origins:http://localhost:5173}")
    private String[] allowedOrigins;

    // Spring Framework STOMP token-authentication example: authenticate CONNECT and setUser.
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor=MessageHeaderAccessor.getAccessor(message,StompHeaderAccessor.class);
                StompCommand command=accessor.getCommand();
                if(command==StompCommand.CONNECT) {
                    String header=accessor.getFirstNativeHeader("Authorization");
                    if(header==null || !header.startsWith("Bearer ") || !JwtUtils.validateToken(header.substring(7))) {
                        throw new SecurityException("WebSocket需要有效访问令牌");
                    }
                    accessor.setUser(new UsernamePasswordAuthenticationToken(
                            JwtUtils.getUserId(header.substring(7)).toString(),null,List.of()));
                } else if(command==StompCommand.SUBSCRIBE || command==StompCommand.SEND) {
                    if(accessor.getUser()==null) throw new SecurityException("WebSocket未认证");
                    String destination=accessor.getDestination();
                    String documentId;
                    boolean write=false;
                    if(command==StompCommand.SUBSCRIBE) {
                        String prefix=destination!=null && destination.startsWith("/user/topic/doc/")
                                ? "/user/topic/doc/" : "/topic/doc/";
                        if(destination==null || !destination.startsWith(prefix)) throw new SecurityException("不允许订阅此主题");
                        documentId=destination.substring(prefix.length());
                        if(!documentId.matches("[A-Za-z0-9_-]+")) throw new SecurityException("无效文档主题");
                    } else {
                        if(!Set.of("/app/collaborate/join","/app/collaborate/leave","/app/collaborate/edit",
                                "/app/collaborate/cursor","/app/collaborate/sync").contains(destination)) {
                            throw new SecurityException("不允许发送到此目标");
                        }
                        try {
                            documentId=objectMapper.readTree((byte[])message.getPayload()).path("documentId").asString();
                        } catch(JacksonException e) {
                            throw new IllegalArgumentException("协作消息JSON无效",e);
                        }
                        write="/app/collaborate/edit".equals(destination);
                    }
                    var document=documentMapper.selectById(documentId);
                    Long userId=Long.valueOf(accessor.getUser().getName());
                    if(write) documentAccessService.assertCanWrite(document,userId);
                    else documentAccessService.assertCanRead(document,userId);
                }
                return message;
            }
        });
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws/collaborate")
                .setAllowedOrigins(allowedOrigins)
                .withSockJS();
    }
}
