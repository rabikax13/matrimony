package com.rabi.matrimony;

final class RateLimitExceeded extends RuntimeException {

    private final long retryAfter;

    RateLimitExceeded(long retryAfter) {
        this.retryAfter = retryAfter;
    }

    long retryAfter() {
        return retryAfter;
    }
}
