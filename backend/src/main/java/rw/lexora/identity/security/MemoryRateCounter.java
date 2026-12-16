package rw.lexora.identity.security;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Counters kept in this server's memory. Correct for one instance; used when Redis is not reachable. */
public class MemoryRateCounter implements RateCounter {
    private record Window(long start, long count) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    public long hit(String key, int windowSeconds) {
        long now = System.currentTimeMillis();
        long span = windowSeconds * 1000L;
        if (windows.size() > 50_000) windows.entrySet().removeIf(e -> now - e.getValue().start() > span); // memory guard against key flooding
        if (windows.size() > 50_000) windows.clear();
        return windows.merge(key, new Window(now, 1), (old, ignored) -> now - old.start() >= span ? new Window(now, 1) : new Window(old.start(), old.count() + 1)).count();
    }
}
