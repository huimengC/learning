package com.hmdp.agent;

import com.hmdp.dto.Result;
import com.hmdp.entity.*;
import com.hmdp.service.*;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.security.KeyPair;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual RSA + actual internal interceptor, yudao MVC/owner regression testing pattern. */
class AgentBusinessSecurityTest {
 static final String SERVICE="test-service-identity-at-least-32-characters";
 KeyPair pair;AgentDelegationSecurity security;MockMvc mvc;IVoucherOrderService orders;IShopService shops;
 static ByteArrayResource pem(String type,byte[] bytes){String s="-----BEGIN "+type+"-----\n"+Base64.getMimeEncoder(64,new byte[]{'\n'}).encodeToString(bytes)+"\n-----END "+type+"-----\n";return new ByteArrayResource(s.getBytes(StandardCharsets.US_ASCII));}
 @BeforeEach void setup() throws Exception {
  pair=Keys.keyPairFor(SignatureAlgorithm.RS256);security=new AgentDelegationSecurity(pem("PUBLIC KEY",pair.getPublic().getEncoded()),pem("PRIVATE KEY",pair.getPrivate().getEncoded()),SERVICE);
  orders=mock(IVoucherOrderService.class);shops=mock(IShopService.class);
  mvc=MockMvcBuilders.standaloneSetup(new AgentBusinessController(shops,mock(IVoucherService.class),orders,mock(ISeckillVoucherService.class),mock(StringRedisTemplate.class),mock(JdbcTemplate.class))).addInterceptors(new AgentInternalInterceptor(security)).build();
 }
 @Test void missingServiceCredentialCannotUseDelegation() throws Exception {mvc.perform(get("/internal/agent/shop/1").header("Authorization","Bearer "+security.issue(7))).andExpect(status().isUnauthorized());verifyNoInteractions(shops);}
 @Test void serviceCredentialWithoutDelegationIsNotAUser() throws Exception {mvc.perform(get("/internal/agent/shop/1").header("X-Service-Token",SERVICE).header("X-User-Id","7")).andExpect(status().isUnauthorized());verifyNoInteractions(shops);}
 @Test void wrongAudienceIsRejected() throws Exception {String token=Jwts.builder().setIssuer("hm-dianping").setAudience("wrong").setSubject("7").setExpiration(new Date(System.currentTimeMillis()+60000)).claim("token_use","access").signWith(pair.getPrivate(),SignatureAlgorithm.RS256).compact();mvc.perform(get("/internal/agent/shop/1").header("Authorization","Bearer "+token).header("X-Service-Token",SERVICE)).andExpect(status().isUnauthorized());}
 @Test void scopeIsEnforced() throws Exception {String token=Jwts.builder().setIssuer("hm-dianping").setAudience("hm-agent-api").setSubject("7").setExpiration(new Date(System.currentTimeMillis()+60000)).claim("token_use","access").claim("scope","order:read").signWith(pair.getPrivate(),SignatureAlgorithm.RS256).compact();mvc.perform(get("/internal/agent/shop/1").header("Authorization","Bearer "+token).header("X-Service-Token",SERVICE)).andExpect(status().isForbidden());}
 @Test void validShopToolUsesRealService() throws Exception {when(shops.queryById(1L)).thenReturn(Result.ok(new Shop().setId(1L).setName("真实商户")));mvc.perform(get("/internal/agent/shop/1").header("Authorization","Bearer "+security.issue(7)).header("X-Service-Token",SERVICE)).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(1));verify(shops).queryById(1L);}
 @Test void crossUserOrderIsHiddenEvenWithForgedHeader() throws Exception {when(orders.getById(1L)).thenReturn(new VoucherOrder().setId(1L).setUserId(8L));mvc.perform(get("/internal/agent/orders/1").header("Authorization","Bearer "+security.issue(7)).header("X-Service-Token",SERVICE).header("X-User-Id","8")).andExpect(status().isNotFound());}
 @Test void ownOrderIsReturned() throws Exception {when(orders.getById(1L)).thenReturn(new VoucherOrder().setId(1L).setUserId(7L));mvc.perform(get("/internal/agent/orders/1").header("Authorization","Bearer "+security.issue(7)).header("X-Service-Token",SERVICE)).andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(7));}
 @Test void eligibilityUsesRealTimeStockAndPurchaseFacts(){
  ISeckillVoucherService campaigns=mock(ISeckillVoucherService.class);StringRedisTemplate redis=mock(StringRedisTemplate.class);
  org.springframework.data.redis.core.HashOperations hash=mock(org.springframework.data.redis.core.HashOperations.class);
  org.springframework.data.redis.core.SetOperations set=mock(org.springframework.data.redis.core.SetOperations.class);
  org.springframework.data.redis.core.ValueOperations values=mock(org.springframework.data.redis.core.ValueOperations.class);
  when(redis.opsForHash()).thenReturn(hash);when(redis.opsForSet()).thenReturn(set);when(redis.opsForValue()).thenReturn(values);
  when(values.get("seckill:stock:1")).thenReturn("2");when(hash.hasKey(anyString(),any())).thenReturn(false);when(set.isMember(anyString(),(Object)org.mockito.ArgumentMatchers.anyString())).thenReturn(false);
  com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper<VoucherOrder> query=mock(com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper.class);
  when(orders.query()).thenReturn(query);when(query.eq(anyString(),any())).thenReturn(query);when(query.count()).thenReturn(0L);
  when(campaigns.getById(1L)).thenReturn(new SeckillVoucher().setVoucherId(1L).setBeginTime(java.time.LocalDateTime.now().minusHours(1)).setEndTime(java.time.LocalDateTime.now().plusHours(1)));
  AgentBusinessController controller=new AgentBusinessController(shops,null,orders,campaigns,redis,null);
  org.springframework.mock.web.MockHttpServletRequest request=new org.springframework.mock.web.MockHttpServletRequest();request.setAttribute(AgentInternalInterceptor.USER_ID,7L);
  assertEquals(true,((Map)controller.status(request,1L).getData()).get("eligible"));when(query.count()).thenReturn(1L);
  assertEquals(false,((Map)controller.status(request,1L).getData()).get("eligible"));
 }
 @Test void mintedTokenMatchesPythonContract(){Claims c=security.verify("Bearer "+security.issue(7),SERVICE);assertEquals("7",c.getSubject());assertEquals("hm-dianping",c.getIssuer());assertEquals("hm-agent-api",c.getAudience());assertEquals("access",c.get("token_use"));assertTrue(c.getExpiration().getTime()<=System.currentTimeMillis()+300000);}
}
