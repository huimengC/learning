package com.hmdp.agent;

import com.hmdp.config.MvcConfig;
import com.hmdp.utils.UserHolder;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.*;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.security.KeyPair;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Original Redis login interceptor + RuoYi explicit authentication; no client identity header trust. */
class AgentTokenExchangeTest {
 AnnotationConfigWebApplicationContext context;MockMvc mvc;
 @BeforeEach void setup(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,"hmdp.agent.enabled=true");context.register(TestConfiguration.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).build();}
 @AfterEach void close(){UserHolder.removeUser();context.close();}
 @Configuration @EnableWebMvc @Import({MvcConfig.class,AgentTokenController.class})
 static class TestConfiguration {
  @Bean AgentDelegationSecurity security() throws Exception {KeyPair pair=Keys.keyPairFor(SignatureAlgorithm.RS256);return new AgentDelegationSecurity(AgentBusinessSecurityTest.pem("PUBLIC KEY",pair.getPublic().getEncoded()),AgentBusinessSecurityTest.pem("PRIVATE KEY",pair.getPrivate().getEncoded()),AgentBusinessSecurityTest.SERVICE);}
  @Bean StringRedisTemplate stringRedisTemplate(){StringRedisTemplate redis=mock(StringRedisTemplate.class);HashOperations hash=mock(HashOperations.class);when(redis.opsForHash()).thenReturn(hash);when(hash.entries(anyString())).thenReturn(Collections.emptyMap());Map<String,String> user=new HashMap<>();user.put("id","7");user.put("nickName","reader");when(hash.entries("login:token:valid-login")).thenReturn(user);return redis;}
 }
 @Test void identityHeaderCannotMintDelegation() throws Exception {mvc.perform(post("/api/v1/agent/token").header("X-User-Id","7")).andExpect(status().isUnauthorized());}
 @Test void realRedisLoginCanMintDelegation() throws Exception {mvc.perform(post("/api/v1/agent/token").header("Authorization","valid-login")).andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").isString()).andExpect(jsonPath("$.data.expiresIn").value(300));}
}
