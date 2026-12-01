package com.javaee.documentservice.config;
import tools.jackson.databind.json.JsonMapper;
import com.javaee.common.utils.JwtKeyConfiguration;
import com.javaee.common.utils.JwtUtils;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.test.util.ReflectionTestUtils;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.service.DocumentAccessService;
import com.javaee.documentservice.entity.Document;
import tools.jackson.databind.ObjectMapper;

/** Spring STOMP token authentication example and yudao LoginUserHandshakeInterceptorTest. */
class WebSocketConfigTest {
    @BeforeAll static void keys() throws Exception {
        var pair = Keys.keyPairFor(SignatureAlgorithm.RS256);
        new JwtKeyConfiguration(pem("PUBLIC KEY",pair.getPublic().getEncoded()),pem("PRIVATE KEY",pair.getPrivate().getEncoded()));
    }
    private static ByteArrayResource pem(String type, byte[] value) {
        return new ByteArrayResource(("-----BEGIN "+type+"-----\n"+Base64.getEncoder().encodeToString(value)
                +"\n-----END "+type+"-----").getBytes(StandardCharsets.US_ASCII));
    }
    @Test void missingTokenCannotConnect() {
        assertThatThrownBy(() -> connect(null)).isInstanceOf(SecurityException.class);
    }
    @Test void refreshTokenCannotConnect() {
        assertThatThrownBy(() -> connect(JwtUtils.generateRefreshToken(7L))).isInstanceOf(SecurityException.class);
    }
    @Test void validTokenSetsServerVerifiedPrincipal() {
        StompHeaderAccessor accessor=connect(JwtUtils.generateToken(7L,"alice","user"));
        assertThat(accessor.getUser()).isNotNull();
        assertThat(accessor.getUser().getName()).isEqualTo("7");
    }
    @Test void subscriptionsCheckTheVerifiedUserOnTheActualDocument() {
        DocumentMapper mapper=mock(DocumentMapper.class);
        DocumentAccessService permissions=mock(DocumentAccessService.class);
        Document document=new Document(); document.setId("doc-1");
        when(mapper.selectById("doc-1")).thenReturn(document);
        send(StompCommand.SUBSCRIBE,"/topic/doc/doc-1","",mapper,permissions);
        verify(permissions).assertCanRead(document,7L);
    }
    @Test void revokedReaderCannotSubscribe() {
        DocumentMapper mapper=mock(DocumentMapper.class);
        DocumentAccessService permissions=mock(DocumentAccessService.class);
        doThrow(new SecurityException("not a reader")).when(permissions).assertCanRead(null,7L);
        assertThatThrownBy(() -> send(StompCommand.SUBSCRIBE,"/topic/doc/doc-1","",mapper,permissions))
                .isInstanceOf(SecurityException.class);
    }
    @Test void editingRequiresWritePermissionDespiteForgedBodyUser() {
        DocumentMapper mapper=mock(DocumentMapper.class);
        DocumentAccessService permissions=mock(DocumentAccessService.class);
        doThrow(new SecurityException("not an editor")).when(permissions).assertCanWrite(null,7L);
        assertThatThrownBy(() -> send(StompCommand.SEND,"/app/collaborate/edit",
                "{\"documentId\":\"doc-1\",\"userId\":\"999\"}",mapper,permissions))
                .isInstanceOf(SecurityException.class);
        verify(permissions).assertCanWrite(null,7L);
    }
    @Test void clientsCannotPublishToBrokerOrSubscribeWithWildcards() {
        DocumentMapper mapper=mock(DocumentMapper.class);
        DocumentAccessService permissions=mock(DocumentAccessService.class);
        assertThatThrownBy(() -> send(StompCommand.SEND,"/topic/doc/doc-1","{}",mapper,permissions))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> send(StompCommand.SUBSCRIBE,"/topic/doc/*","",mapper,permissions))
                .isInstanceOf(SecurityException.class);
        verifyNoInteractions(mapper,permissions);
    }
    private void send(StompCommand command,String destination,String body,DocumentMapper mapper,DocumentAccessService permissions) {
        WebSocketConfig config=new WebSocketConfig();
        ReflectionTestUtils.setField(config,"documentMapper",mapper);
        ReflectionTestUtils.setField(config,"documentAccessService",permissions);
        ReflectionTestUtils.setField(config,"objectMapper",new JsonMapper());
        CapturingRegistration registration=new CapturingRegistration();
        config.configureClientInboundChannel(registration);
        StompHeaderAccessor accessor=StompHeaderAccessor.create(command);
        accessor.setDestination(destination); accessor.setUser(() -> "7"); accessor.setLeaveMutable(true);
        Message<?> message=MessageBuilder.createMessage(body.getBytes(StandardCharsets.UTF_8),accessor.getMessageHeaders());
        for(ChannelInterceptor interceptor:registration.interceptors) message=interceptor.preSend(message,null);
    }
    private StompHeaderAccessor connect(String token) {
        CapturingRegistration registration=new CapturingRegistration();
        new WebSocketConfig().configureClientInboundChannel(registration);
        StompHeaderAccessor accessor=StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId("test-session"); accessor.setLeaveMutable(true);
        if(token!=null) accessor.setNativeHeader("Authorization","Bearer "+token);
        Message<?> message=MessageBuilder.createMessage(new byte[0],accessor.getMessageHeaders());
        for(ChannelInterceptor interceptor:registration.interceptors) message=interceptor.preSend(message,null);
        return accessor;
    }
    private static class CapturingRegistration extends ChannelRegistration {
        final List<ChannelInterceptor> interceptors=new ArrayList<>();
        @Override public ChannelRegistration interceptors(ChannelInterceptor... values) {
            interceptors.addAll(Arrays.asList(values)); return this;
        }
    }
}
