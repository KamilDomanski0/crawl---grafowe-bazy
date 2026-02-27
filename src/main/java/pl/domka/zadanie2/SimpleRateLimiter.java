package pl.domka.zadanie2;

public class SimpleRateLimiter {
    private final long delayMs;
    private long nextAllowedTime;

    public SimpleRateLimiter(long delayMs) {
        this.delayMs = Math.max(delayMs, 0L);
        this.nextAllowedTime = 0L;
    }

    public synchronized void acquire() {
        if (delayMs <= 0) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextAllowedTime) {
            long sleep = nextAllowedTime - now;
            try {
                Thread.sleep(sleep);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            now = System.currentTimeMillis();
        }
        nextAllowedTime = now + delayMs;
    }
}

