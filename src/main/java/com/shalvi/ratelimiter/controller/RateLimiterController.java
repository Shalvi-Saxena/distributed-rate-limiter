package com.shalvi.ratelimiter.controller;

import com.shalvi.ratelimiter.model.RateLimitResult;
import com.shalvi.ratelimiter.service.FixedWindowRateLimiterService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/rate-limit")
@RequiredArgsConstructor
public class RateLimiterController {

    private final FixedWindowRateLimiterService rateLimiterService;

    @PostMapping("/check")
    public ResponseEntity<?> checkRateLimit(@RequestParam String clientId, @RequestParam String endpoint) {
        RateLimitResult result = rateLimiterService.checkRateLimit(clientId, endpoint);
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-RateLimit-Remaining", String.valueOf(result.getRemaining()));
        headers.set("X-RateLimit-Reset", String.valueOf(result.getResetAtEpoch()));

        if (!result.isAllowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).headers(headers)
                    .body(Map.of("error", "Rate limit exceeded", "retryAfter", result.getResetAtEpoch(), "clientId", clientId));
        }
        return ResponseEntity.ok().headers(headers)
                .body(Map.of("allowed", true, "remaining", result.getRemaining(), "resetAt", result.getResetAtEpoch()));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP"));
    }
}
