package com.notare.common.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Readiness check the client calls while the servers wake: 200 only when the database, Redis and internal-auth-server all answer. */
@RestController
@RequestMapping("${app.title}")
public class ReadyController {

    private static final long CHECK_TIMEOUT_SECONDS = 4;
    private static final String UP = "UP";
    private static final String DOWN = "DOWN";

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redis;
    private final RestClient authClient;
    private final String authHealthUrl;

    public ReadyController(
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redis,
            @Value("${internal-auth.health-url:${internal-auth.issuer-uri:}/actuator/health}") String authHealthUrl) {
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.authHealthUrl = authHealthUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(3_000);
        this.authClient = RestClient.builder().requestFactory(factory).build();
    }

    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        CompletableFuture<String> database = check(() -> jdbcTemplate.queryForObject("SELECT 1", Integer.class));
        CompletableFuture<String> redisCheck = check(() -> redis.hasKey("ready:probe"));
        CompletableFuture<String> auth = check(() -> authClient.get().uri(authHealthUrl).retrieve().toBodilessEntity());

        Map<String, String> services = new LinkedHashMap<>();
        services.put("database", database.join());
        services.put("redis", redisCheck.join());
        services.put("auth", auth.join());

        boolean up = services.values().stream().allMatch(UP::equals);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", up ? UP : DOWN);
        body.put("services", services);
        return ResponseEntity.status(up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    private CompletableFuture<String> check(Runnable probe) {
        return CompletableFuture.supplyAsync(() -> {
                    probe.run();
                    return UP;
                })
                .completeOnTimeout(DOWN, CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .exceptionally(error -> DOWN);
    }
}
