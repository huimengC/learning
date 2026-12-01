package com.javaee.common.utils;

import com.javaee.common.constant.CommonConstant;
import com.javaee.common.constant.ErrorCodeEnum;
import com.javaee.common.exception.TokenException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.SignatureAlgorithm;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * @author qxk
 * @description: JWT工具（生成/解析/验证）
 */
public class JwtUtils {

    // RSA signing/verification: jwtk/jjwt 0.11.5 JwtsTest#testRsa.
    private static RSAPublicKey verificationKey;
    private static RSAPrivateKey signingKey;
    private static final String ISSUER = "docAI";
    private static final String AUDIENCE = "docAI-api";
    private static final long TOKEN_EXPIRATION = 30 * 60 * 1000;
    private static final long REFRESH_TOKEN_EXPIRATION = 7 * 24 * 60 * 60 * 1000;

    static void configureKeys(RSAPublicKey publicKey, RSAPrivateKey privateKey) {
        verificationKey = publicKey;
        signingKey = privateKey;
    }

    /**
     * 生成访问令牌
     * @param userId 用户ID
     * @param username 用户名
     * @return 令牌
     */
    public static String generateToken(Long userId, String username) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CommonConstant.TOKEN_CLAIM_USER_ID, userId);
        claims.put(CommonConstant.TOKEN_CLAIM_USERNAME, username);
        return generateToken(claims, TOKEN_EXPIRATION, "access");
    }

    /**
     * 生成访问令牌
     * @param userId 用户ID
     * @param username 用户名
     * @param role 角色
     * @return 令牌
     */
    public static String generateToken(Long userId, String username, String role) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CommonConstant.TOKEN_CLAIM_USER_ID, userId);
        claims.put(CommonConstant.TOKEN_CLAIM_USERNAME, username);
        claims.put(CommonConstant.TOKEN_CLAIM_ROLE, role);
        return generateToken(claims, TOKEN_EXPIRATION, "access");
    }

    /**
     * 生成刷新令牌
     * @param userId 用户ID
     * @return 刷新令牌
     */
    public static String generateRefreshToken(Long userId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CommonConstant.TOKEN_CLAIM_USER_ID, userId);
        return generateToken(claims, REFRESH_TOKEN_EXPIRATION, "refresh");
    }

    /**
     * 生成令牌
     * @param claims 声明
     * @param expiration 过期时间
     * @return 令牌
     */
    private static String generateToken(Map<String, Object> claims, long expiration, String tokenUse) {
        if (signingKey == null) {
            throw new IllegalStateException("JWT signing requires DOC_AI_JWT_PRIVATE_KEY");
        }
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expiration);
        // Delegated tool capabilities; business services still enforce ownership on every resource.
        if ("access".equals(tokenUse)) {
            claims.put("scope", "agent:run agent:tools document:read document:write file:read file:write "
                    + "knowledge:read knowledge:write text:use");
        }
        return Jwts.builder()
                .setClaims(claims)
                .setIssuer(ISSUER)
                .setAudience(AUDIENCE)
                .setSubject(claims.get(CommonConstant.TOKEN_CLAIM_USER_ID).toString())
                .setId(UUID.randomUUID().toString())
                .claim("token_use", tokenUse)
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .signWith(signingKey, SignatureAlgorithm.RS256)
                .compact();
    }

    /**
     * 解析令牌
     * @param token 令牌
     * @return 声明
     */
    public static Claims parseToken(String token) {
        if (verificationKey == null) {
            throw new IllegalStateException("JWT verification requires DOC_AI_JWT_PUBLIC_KEY");
        }
        try {
            Jws<Claims> parsed = Jwts.parserBuilder()
                    .setSigningKey(verificationKey)
                    .requireIssuer(ISSUER)
                    .requireAudience(AUDIENCE)
                    .build()
                    .parseClaimsJws(token);
            if (!SignatureAlgorithm.RS256.getValue().equals(parsed.getHeader().getAlgorithm())) {
                throw new TokenException(ErrorCodeEnum.TOKEN_ERROR);
            }
            return parsed.getBody();
        } catch (JwtException | IllegalArgumentException e) {
            throw new TokenException(ErrorCodeEnum.TOKEN_ERROR);
        }
    }

    /**
     * 验证令牌
     * @param token 令牌
     * @return 是否有效
     */
    public static boolean validateToken(String token) {
        try {
            return "access".equals(parseToken(token).get("token_use", String.class));
        } catch (TokenException e) {
            return false;
        }
    }

    /**
     * 获取用户ID
     * @param token 令牌
     * @return 用户ID
     */
    public static Long getUserId(String token) {
        Claims claims = parseToken(token);
        return claims.get(CommonConstant.TOKEN_CLAIM_USER_ID, Long.class);
    }

    public static Long getRefreshUserId(String token) {
        Claims claims = parseToken(token);
        if (!"refresh".equals(claims.get("token_use", String.class))) {
            throw new TokenException(ErrorCodeEnum.TOKEN_ERROR);
        }
        return claims.get(CommonConstant.TOKEN_CLAIM_USER_ID, Long.class);
    }

    /**
     * 获取用户名
     * @param token 令牌
     * @return 用户名
     */
    public static String getUsername(String token) {
        Claims claims = parseToken(token);
        return claims.get(CommonConstant.TOKEN_CLAIM_USERNAME, String.class);
    }

    /**
     * 获取角色
     * @param token 令牌
     * @return 角色
     */
    public static String getRole(String token) {
        Claims claims = parseToken(token);
        return claims.get(CommonConstant.TOKEN_CLAIM_ROLE, String.class);
    }

    /**
     * 检查令牌是否过期
     * @param token 令牌
     * @return 是否过期
     */
    public static boolean isTokenExpired(String token) {
        try {
            Claims claims = parseToken(token);
            Date expiration = claims.getExpiration();
            return expiration.before(new Date());
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * 从请求头中提取令牌
     * @param authHeader 认证头
     * @return 令牌
     */
    public static String extractToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith(CommonConstant.TOKEN_PREFIX)) {
            return authHeader.substring(CommonConstant.TOKEN_PREFIX.length());
        }
        throw new TokenException(ErrorCodeEnum.TOKEN_ERROR);
    }
}
