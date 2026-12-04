package com.hmdp.message;

import com.hmdp.config.MvcConfig;
import com.hmdp.dto.UserDTO;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC/SSE serialization; authentication setup follows VoucherAuthenticationTest. */
class MessagePushTest {
    AnnotationConfigWebApplicationContext context;
    MockMvc mvc;
    MessagePushService push;
    @Configuration @EnableWebMvc @Import({MvcConfig.class, MessageController.class, MessagePushService.class})
    static class Config {
        @Bean StringRedisTemplate redis() {
            var redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
            when(redis.opsForHash().entries("login:token:alice")).thenReturn(Map.of("id", "1", "nickName", "Alice"));
            when(redis.opsForHash().entries("login:token:bob")).thenReturn(Map.of("id", "2", "nickName", "Bob"));
            return redis;
        }
    }
    @BeforeEach void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext()); context.register(Config.class); context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build(); push = context.getBean(MessagePushService.class);
    }
    @AfterEach void close() { UserHolder.removeUser(); context.close(); }
    @Test void anonymousCannotSubscribe() throws Exception {
        mvc.perform(get("/messages/stream")).andExpect(status().isUnauthorized());
    }
    @Test void onlyAuthenticatedRecipientReceivesNoticeAndAsyncThreadIsCleared() throws Exception {
        MvcResult alice = mvc.perform(get("/messages/stream").header("authorization", "alice").param("userId", "2"))
                .andExpect(status().isOk()).andExpect(request().asyncStarted()).andReturn();
        assertThat(UserHolder.getUser()).isNull();
        MvcResult bob = mvc.perform(get("/messages/stream").header("authorization", "bob"))
                .andExpect(request().asyncStarted()).andReturn();
        push.blogPublished(1L, 99L, 7L, "真实笔记");
        assertThat(alice.getResponse().getContentAsString()).contains("event:blog.published", "\"blogId\":99");
        assertThat(bob.getResponse().getContentAsString()).doesNotContain("blog.published");
    }
    @Test void multipleConnectionsReceiveEventsAndCloseReleasesThem() throws Exception {
        var first = mvc.perform(get("/messages/stream").header("authorization", "alice")).andReturn();
        var second = mvc.perform(get("/messages/stream").header("authorization", "alice")).andReturn();
        push.blogPublished(1L, 88L, 7L, "Two tabs");
        assertThat(first.getResponse().getContentAsString()).contains("\"blogId\":88");
        assertThat(second.getResponse().getContentAsString()).contains("\"blogId\":88");
        assertThat(push.connectionCount()).isEqualTo(2);
        push.close(); assertThat(push.connectionCount()).isZero();
    }
}
