package repro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class SteadyTrafficTest {

    /** First connections: the initial resolution may stall event loops, that is expected in both versions. */
    static final double WARM_UP_SECONDS = 10;

    @Test
    void busyClientDoesNotResolveAgainNorStallEventLoops() throws Exception {
        // GIVEN one shared HttpClient, an origin whose DNS resolution takes 3 s, and the blocking JDK resolver
        // (vertx.disableDnsResolver=true, set by the surefire configuration)
        int seconds = Integer.getInteger("repro.seconds", 330);

        // WHEN 6 event loops send a request to that origin every 100 ms each, for more than 5 minutes
        SteadyTraffic.Result result = SteadyTraffic.run(seconds);
        System.out.printf("Vert.x %s, vertx.disableDnsResolver=%s, %d s, %d requests ok, %d failed%n",
                result.vertxVersion(), System.getProperty("vertx.disableDnsResolver"), seconds, result.ok(),
                result.failed());
        result.timeline().forEach(l -> System.out.println("  " + l));

        // THEN the origin is resolved only once, and no event loop stalls after the warm-up
        List<Double> lateStalls = result.stallTimes().stream().filter(t -> t > WARM_UP_SECONDS).toList();
        assertEquals(1, result.lookupTimes().size(), "DNS lookups of the origin at (s): " + result.lookupTimes());
        assertTrue(lateStalls.isEmpty(), "event-loop stalls >= 1 s after the warm-up at (s): " + lateStalls);
    }
}
