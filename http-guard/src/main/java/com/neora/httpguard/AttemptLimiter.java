package com.neora.httpguard;

public interface AttemptLimiter {
    Decision acquire(String key, int limit, int windowSeconds);
    record Decision(boolean allowed, long retryAfterSeconds) {}
}
