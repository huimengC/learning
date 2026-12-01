package com.hmdp.agent;

import io.jsonwebtoken.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** RuoYi TokenService external configuration + JJWT official testRsa; private key stays in Java. */
@Component
@ConditionalOnProperty(name="hmdp.agent.enabled",havingValue="true")
public class AgentDelegationSecurity {
 private final PublicKey publicKey; private final PrivateKey privateKey; private final byte[] serviceToken;
 public AgentDelegationSecurity(@Value("${HMDP_AGENT_PUBLIC_KEY}") Resource pub,@Value("${HMDP_AGENT_PRIVATE_KEY}") Resource priv,@Value("${HMDP_AGENT_SERVICE_TOKEN}") String serviceToken) throws IOException {
  try(InputStream input=pub.getInputStream()){this.publicKey=RsaKeyConverters.x509().convert(input);}
  try(InputStream input=priv.getInputStream()){this.privateKey=RsaKeyConverters.pkcs8().convert(input);}
  if(!((java.security.interfaces.RSAPublicKey)this.publicKey).getModulus().equals(((java.security.interfaces.RSAPrivateKey)this.privateKey).getModulus()))throw new IllegalArgumentException("RSA keys do not match");
  if(serviceToken==null || serviceToken.length()<32)throw new IllegalArgumentException("HMDP_AGENT_SERVICE_TOKEN must contain at least 32 characters");
  this.serviceToken=serviceToken.getBytes(StandardCharsets.UTF_8);
 }
 public String issue(long userId){
  long now=System.currentTimeMillis();
  return Jwts.builder().setIssuer("hm-dianping").setAudience("hm-agent-api").setSubject(String.valueOf(userId))
    .setIssuedAt(new Date(now)).setExpiration(new Date(now+300000)).setId(UUID.randomUUID().toString())
    .claim("token_use","access").claim("scope","agent:run agent:tools shop:read voucher:read seckill:read order:read customer:write")
    .signWith(privateKey,SignatureAlgorithm.RS256).compact();
 }
 public Claims verify(String authorization,String suppliedServiceToken){
  if(suppliedServiceToken==null || !MessageDigest.isEqual(serviceToken,suppliedServiceToken.getBytes(StandardCharsets.UTF_8)))throw new SecurityException("Invalid service identity");
  if(authorization==null || !authorization.startsWith("Bearer "))throw new SecurityException("Missing delegated token");
  Jws<Claims> token=Jwts.parserBuilder().setSigningKey(publicKey).requireIssuer("hm-dianping").requireAudience("hm-agent-api").require("token_use","access").build().parseClaimsJws(authorization.substring(7));
  if(!"RS256".equals(token.getHeader().getAlgorithm()))throw new SecurityException("Unexpected signing algorithm");
  if(token.getBody().getExpiration()==null || token.getBody().getSubject()==null)throw new SecurityException("Missing delegated claims");
  return token.getBody();
 }
}
