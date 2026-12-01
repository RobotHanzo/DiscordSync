package io.github.robothanzo.discordsync.core.testsupport;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

/** A clock that only moves when the test says so. */
public final class MutableClock extends Clock {

    private volatile long millis;

    public MutableClock() {
        this(1_700_000_000_000L);
    }

    public MutableClock(long startMillis) {
        this.millis = startMillis;
    }

    public void advanceSeconds(long seconds) {
        millis += TimeUnit.SECONDS.toMillis(seconds);
    }

    public void advanceMinutes(long minutes) {
        millis += TimeUnit.MINUTES.toMillis(minutes);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public long millis() {
        return millis;
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(millis);
    }
}
