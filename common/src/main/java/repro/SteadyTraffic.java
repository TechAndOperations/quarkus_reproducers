package repro;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.net.httpserver.HttpServer;

import io.vertx.core.DeploymentOptions;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpClientOptions;

/**
 * Steady traffic through ONE shared HttpClient to ONE origin whose DNS resolution is slow (3 s, see
 * SlowResolverProvider). Six verticles, one per event loop, send a request every 100 ms each.
 */
public class SteadyTraffic {

    public static final int EVENT_LOOPS = 6;

    public record Result(String vertxVersion, long ok, long failed, List<Double> lookupTimes, List<Double> stallTimes,
            List<String> timeline) {
    }

    public static Result run(int seconds) throws Exception {
        Logger.getLogger("io.vertx.core.impl.BlockedThreadChecker").setLevel(Level.OFF);
        ExecutorService serverThreads = Executors.newFixedThreadPool(16);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.setExecutor(serverThreads);
        server.start();

        Vertx vertx = Vertx.vertx(new VertxOptions().setEventLoopPoolSize(EVENT_LOOPS));
        try {
            Caller.port = server.getAddress().getPort();
            Caller.host = "origin.slow.test";
            Caller.client = vertx.createHttpClient(new HttpClientOptions().setKeepAlive(true));
            Caller.t0 = System.nanoTime();
            SlowResolverProvider.t0 = Caller.t0;

            vertx.deployVerticle(Caller.class.getName(), new DeploymentOptions().setInstances(EVENT_LOOPS))
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            Thread.sleep(seconds * 1000L);

            List<String> timeline = new ArrayList<>(SlowResolverProvider.TIMELINE);
            timeline.addAll(Caller.TIMELINE);
            timeline.sort(Comparator.comparingDouble(SteadyTraffic::time));
            return new Result(vertxVersion(), Caller.OK.get(), Caller.KO.get(),
                    SlowResolverProvider.TIMELINE.stream().map(SteadyTraffic::time).sorted().toList(),
                    Caller.TIMELINE.stream().map(SteadyTraffic::time).sorted().toList(), timeline);
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            server.stop(0);
            serverThreads.shutdownNow();
        }
    }

    /** Lines start with "t=  12.3s". */
    static double time(String line) {
        return Double.parseDouble(line.substring(2, line.indexOf('s')).trim());
    }

    static String vertxVersion() throws java.io.IOException {
        try (var in = Vertx.class.getClassLoader().getResourceAsStream("META-INF/vertx/vertx-version.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        }
    }
}
