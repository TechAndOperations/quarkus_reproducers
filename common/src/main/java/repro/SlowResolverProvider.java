package repro;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

/** JDK resolver: names ending with ".slow.test" take DELAY_MS to resolve (to 127.0.0.1), like a lost DNS packet. */
public class SlowResolverProvider extends InetAddressResolverProvider {

    static final long DELAY_MS = Long.getLong("repro.dnsDelayMs", 3000);
    static final Queue<String> TIMELINE = new ConcurrentLinkedQueue<>();
    static volatile long t0 = System.nanoTime();

    @Override
    public InetAddressResolver get(Configuration configuration) {
        InetAddressResolver builtin = configuration.builtinResolver();
        return new InetAddressResolver() {
            @Override
            public Stream<InetAddress> lookupByName(String host, LookupPolicy policy) throws UnknownHostException {
                if (!host.endsWith(".slow.test")) {
                    return builtin.lookupByName(host, policy);
                }
                TIMELINE.add(String.format("t=%6.1fs DNS lookup of %s on %s", (System.nanoTime() - t0) / 1e9, host,
                        Thread.currentThread().getName()));
                try {
                    Thread.sleep(DELAY_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return Stream.of(InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }));
            }

            @Override
            public String lookupByAddress(byte[] addr) throws UnknownHostException {
                return builtin.lookupByAddress(addr);
            }
        };
    }

    @Override
    public String name() {
        return "slow-test-resolver";
    }
}
