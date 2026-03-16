package com.shalvi.ratelimiter.grpc;

import com.shalvi.ratelimiter.model.RateLimitResult;
import com.shalvi.ratelimiter.service.FixedWindowRateLimiterService;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class RateLimiterGrpcService extends RateLimiterServiceGrpc.RateLimiterServiceImplBase {

    private final FixedWindowRateLimiterService rateLimiterService;

    @Override
    public void checkRateLimit(RateLimitRequest request, StreamObserver<RateLimitResponse> responseObserver) {
        RateLimitResult result = rateLimiterService.checkRateLimit(request.getClientId(), request.getEndpoint());
        RateLimitResponse response = RateLimitResponse.newBuilder()
                .setAllowed(result.isAllowed())
                .setRemaining(result.getRemaining())
                .setResetAtEpoch(result.getResetAtEpoch())
                .setMessage(result.isAllowed()
                        ? "Request allowed. Remaining: " + result.getRemaining()
                        : "Rate limit exceeded. Retry after: " + result.getResetAtEpoch())
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
