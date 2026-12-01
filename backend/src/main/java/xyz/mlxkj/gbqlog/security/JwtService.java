package xyz.mlxkj.gbqlog.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;
import xyz.mlxkj.gbqlog.config.AppProperties;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Component
public class JwtService {

    private final SecretKey key;
    private final AppProperties props;

    public JwtService(AppProperties props) {
        this.props = props;
        byte[] secret = props.getJwt().getSecret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            throw new IllegalStateException("gbqlog.jwt.secret 至少需要 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(secret);
    }

    public String createAccessToken(AuthUser user) {
        return create(user, "access", props.getJwt().getAccessMinutes(), ChronoUnit.MINUTES);
    }

    public String createRefreshToken(AuthUser user) {
        return create(user, "refresh", props.getJwt().getRefreshDays(), ChronoUnit.DAYS);
    }

    private String create(AuthUser user, String type, long amount, ChronoUnit unit) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(user.id()))
                .claim("username", user.username())
                .claim("role", user.role())
                .claim("type", type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(amount, unit)))
                .signWith(key)
                .compact();
    }

    public Claims parse(String token) {
        Jws<Claims> jws = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
        return jws.getPayload();
    }

    public AuthUser parseAccessUser(String token) {
        try {
            Claims claims = parse(token);
            if (!"access".equals(claims.get("type", String.class))) {
                return null;
            }
            return new AuthUser(Long.valueOf(claims.getSubject()),
                    claims.get("username", String.class),
                    claims.get("role", String.class));
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    public AuthUser parseRefreshUser(String token) {
        try {
            Claims claims = parse(token);
            if (!"refresh".equals(claims.get("type", String.class))) {
                return null;
            }
            return new AuthUser(Long.valueOf(claims.getSubject()),
                    claims.get("username", String.class),
                    claims.get("role", String.class));
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
