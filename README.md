# Vert.x 5: HttpClient re-resolves its origin every 5 minutes on the event loop, under a lock

Quarkus starts Vert.x with `vertx.disableDnsResolver=true` by default (`quarkus.vertx.use-async-dns=false`), so
the HTTP client resolves host names with the blocking JDK resolver, on the event loop.

With Vert.x 4 (Quarkus 3.x) a name is resolved only when a new connection is opened, and a slow lookup blocks only
the event loop that opens it. With Vert.x 5 (Quarkus 4.x) the origin endpoint expires every 5 minutes
(`ClientResolverConfig.DEFAULT_MAX_KEEP_ALIVE`), even on a busy client whose connections are open. It is then
resolved again inside `ConcurrentHashMap.compute` (`ResourceManager.withResource`), so while one event loop waits for
the DNS answer, every other event loop that sends a request to the same origin is blocked on the map lock:

```
Thread vert.x-eventloop-thread-3 has been blocked for 2229 ms, time limit is 2000 ms
  at java.base/java.net.Inet6AddressImpl.lookupAllHostAddr(Native Method)
  ...
  at io.netty.resolver.DefaultNameResolver.doResolve(DefaultNameResolver.java:41)
  ...
  at io.vertx.core.internal.resolver.NameResolver.resolve(NameResolver.java:100)
  at io.vertx.core.http.impl.OriginResolver.resolve(OriginResolver.java:250)
  at io.vertx.core.net.endpoint.impl.EndpointResolverImpl.lambda$new$1(EndpointResolverImpl.java:186)
  at io.vertx.core.internal.resource.ResourceManager.lambda$withResource$1(ResourceManager.java:79)
  at java.base/java.util.concurrent.ConcurrentHashMap.compute(ConcurrentHashMap.java:1932)
  at io.vertx.core.internal.resource.ResourceManager.withResource(ResourceManager.java:67)
  at io.vertx.core.net.endpoint.impl.EndpointResolverImpl.resolveAddress(EndpointResolverImpl.java:205)
  at io.vertx.core.net.endpoint.impl.EndpointResolverImpl.lookupEndpoint(EndpointResolverImpl.java:91)
  at io.vertx.core.http.impl.HttpClientImpl.doRequest(HttpClientImpl.java:651)
  ...
Thread vert.x-eventloop-thread-0 has been blocked for 2550 ms, time limit is 2000 ms
  at java.base/java.util.concurrent.ConcurrentHashMap.compute(ConcurrentHashMap.java:1947)
  at io.vertx.core.internal.resource.ResourceManager.withResource(ResourceManager.java:67)
  at io.vertx.core.net.endpoint.impl.EndpointResolverImpl.resolveAddress(EndpointResolverImpl.java:205)
  ...
```

Seen in a Quarkus 4.0.1 application running on Kubernetes (`ndots:5`, a few % of lookups take 5 s or 10 s when a
UDP reply is lost): every few minutes all event loops froze for up to 10 s, which stalled the whole HTTP server. The
same application on Quarkus 3.40 had the same slow lookups, but they blocked only one event loop, and only when it
opened a connection.

## Run

Both Maven modules compile the same code and GIVEN / WHEN / THEN `SteadyTrafficTest` from `common/src`, with plain
Vert.x core (no Quarkus) and `-Dvertx.disableDnsResolver=true`:

- `SlowResolverProvider`: a JDK `InetAddressResolverProvider` (registered in `META-INF/services`) that takes 3 s to
  resolve `*.slow.test` to `127.0.0.1`, to simulate a slow DNS answer deterministically.
- `SteadyTraffic`: a local HTTP server (JDK `HttpServer`), **one shared** Vert.x `HttpClient` with keep-alive, and 6
  verticles (one per event loop), each sending a request to `http://origin.slow.test:<port>/` every 100 ms. Each
  verticle measures how late its own periodic timer fires.
- The test expects one DNS lookup of the origin and no event-loop stall of 1 s or more after a 10 s warm-up.

With Java 21+ and Maven (each module runs for 330 s), run:

```sh
mvn -fae clean test
```

| Module | Vert.x version | Expected result |
| --- | --- | --- |
| `vertx-4.5` | 4.5.36 | Passes: one lookup at start-up, no stall afterwards. |
| `vertx-5.2` | 5.2.3 | Fails: a second lookup at ~300 s, and all 6 event loops stall ~3 s at the same time. |

The combined command intentionally exits nonzero. Run just the failing module with `mvn -pl vertx-5.2 test`. The
timeline of lookups and stalls is printed on the console, and the assertion message in
`vertx-5.2/target/surefire-reports/repro.SteadyTrafficTest.txt` lists the lookup times. Change the duration with
`-Drepro.seconds=<n>` (it must be above 300 to see the re-resolution).

Output of `vertx-5.2`:

```
Vert.x 5.2.3, vertx.disableDnsResolver=true, 330 s, 19800 requests ok, 0 failed
  t=   0.2s DNS lookup of origin.slow.test on vert.x-eventloop-thread-4
  t=   0.2s vert.x-eventloop-thread-0 stalled 2963 ms
  ...
  t= 300.4s DNS lookup of origin.slow.test on vert.x-eventloop-thread-2
  t= 300.5s vert.x-eventloop-thread-5 stalled 2906 ms
  t= 300.5s vert.x-eventloop-thread-1 stalled 2904 ms
  t= 300.5s vert.x-eventloop-thread-4 stalled 2906 ms
  t= 300.5s vert.x-eventloop-thread-0 stalled 2906 ms
  t= 300.5s vert.x-eventloop-thread-3 stalled 2906 ms
  t= 300.5s vert.x-eventloop-thread-2 stalled 2908 ms
[ERROR] SteadyTrafficTest.busyClientDoesNotResolveAgainNorStallEventLoops:30 DNS lookups of the origin at (s): [0.2, 300.4] ==> expected: <1> but was: <2>
```

Output of `vertx-4.5` (the 3 stalls at start-up are the first connections, before the warm-up ends):

```
Vert.x 4.5.36, vertx.disableDnsResolver=true, 330 s, 19800 requests ok, 0 failed
  t=   0.2s DNS lookup of origin.slow.test on vert.x-eventloop-thread-2
  t=   0.2s vert.x-eventloop-thread-2 stalled 3100 ms
  t=   0.2s vert.x-eventloop-thread-4 stalled 3100 ms
  t=   0.2s vert.x-eventloop-thread-0 stalled 3099 ms
```

## Workarounds

- Use the async DNS resolver: `vertx.disableDnsResolver=false`, or `quarkus.vertx.use-async-dns=true` with Quarkus
  (build time property).
- Increase `ClientResolverConfig.setMaxKeepAlive(...)` on the client: fewer re-resolutions, but each one still
  stalls all event loops.
