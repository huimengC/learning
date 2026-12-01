package com.hmdp.agent;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.*;

/** Adapted from RuoYi authenticated request interception and yudao verified-principal handling. */
@Component
@ConditionalOnProperty(name="hmdp.agent.enabled",havingValue="true")
public class AgentInternalInterceptor implements HandlerInterceptor {
 public static final String USER_ID=AgentInternalInterceptor.class.getName()+".userId";
 private final AgentDelegationSecurity security;
 public AgentInternalInterceptor(AgentDelegationSecurity security){this.security=security;}
 @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler){
  try {
   Claims claims=security.verify(request.getHeader("Authorization"),request.getHeader("X-Service-Token"));
   long userId=Long.parseLong(claims.getSubject());
   String path=request.getRequestURI();
   String scope=path.contains("/feedback")?"customer:write":path.contains("/shop")?"shop:read":path.contains("/vouchers")?"voucher:read":path.contains("/orders")?"order:read":path.contains("/seckill")?"seckill:read":"agent:tools";
   String scopes=claims.get("scope",String.class);
   if(scopes==null || !Arrays.asList(scopes.split(" ")).contains(scope)){response.setStatus(403);return false;}
   request.setAttribute(USER_ID,userId);return true;
  } catch(JwtException | SecurityException | IllegalArgumentException e){response.setStatus(401);return false;}
 }
}
