package repro;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

import io.vertx.core.AbstractVerticle;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpMethod;

/**
 * One instance per event loop: every 100 ms, sends a request with the shared client and measures how late its own
 * timer fired (a late timer means the event loop was blocked).
 */
public class Caller extends AbstractVerticle {

    static final long PERIOD_MS = 100;
    static final long STALL_MS = 1000;
    static final Queue<String> TIMELINE = new ConcurrentLinkedQueue<>();
    static final AtomicLong OK = new AtomicLong();
    static final AtomicLong KO = new AtomicLong();
    static volatile HttpClient client;
    static volatile int port;
    static volatile String host;
    static volatile long t0;

    private long last;

    @Override
    public void start() {
        last = System.nanoTime();
        vertx.setPeriodic(PERIOD_MS, id -> {
            long now = System.nanoTime();
            long lag = (now - last) / 1_000_000 - PERIOD_MS;
            last = now;
            if (lag >= STALL_MS) {
                TIMELINE.add(String.format("t=%6.1fs %s stalled %d ms", seconds(now) - lag / 1000.0,
                        Thread.currentThread().getName(), lag));
            }
            client.request(HttpMethod.GET, port, host, "/")
                    .compose(req -> req.send().compose(resp -> resp.body()))
                    .onSuccess(b -> OK.incrementAndGet())
                    .onFailure(e -> KO.incrementAndGet());
        });
    }

    static double seconds(long nanoTime) {
        return (nanoTime - t0) / 1e9;
    }
}
