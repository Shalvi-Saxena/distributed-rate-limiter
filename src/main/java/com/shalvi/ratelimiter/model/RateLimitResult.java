package com.shalvi.ratelimiter.model;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RateLimitResult {
    private boolean allowed;
    private long remaining;
    private long resetAtEpoch;
    private String clientId;
    private String endpoint;
}
