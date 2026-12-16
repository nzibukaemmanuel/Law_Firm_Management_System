package rw.lexora.identity.security;

/** Counts events per key over a fixed window. */
public interface RateCounter {
    /** Records one event and returns how many have happened for this key in the current window, including this one. */
    long hit(String key, int windowSeconds);
}
