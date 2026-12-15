import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

/**
 * Minimal closed-loop HTTP load generator (JDK only, no dependencies) used to benchmark
 * ShopSphere when Apache JMeter is not available. Run it with the source launcher:
 *
 * <pre>
 *   java perf/loadgen/LoadGen.java --users 300 --scenario browse --warmup 15 --duration 45
 * </pre>
 *
 * Each virtual user sends requests back-to-back (no think time) using its own HttpClient,
 * so every user holds its own keep-alive connection like a JMeter thread does. Latency is
 * measured from just before send until the full body has been read. Only the measurement
 * window (after warm-up) is recorded. Output is one CSV line on stdout:
 *
 * <pre>scenario,users,requests,errors,throughput_rps,avg_ms,p50_ms,p90_ms,p95_ms,p99_ms,max_ms</pre>
 *
 * Scenarios (read-only, so repeated runs see the same data):
 *   detail  GET /api/products/{random id}
 *   browse  50% detail, 25% category listing, 15% search, 10% popular
 */
public class LoadGen {

    private static final String[] TERMS = {"electronics", "books", "item%201", "item%2042", "fashion",
            "grocery", "beauty", "toys", "item%2077", "coffee"};

    public static void main(String[] args) throws Exception {
        String base = arg(args, "--base", "http://localhost:8080");
        int users = Integer.parseInt(arg(args, "--users", "100"));
        String scenario = arg(args, "--scenario", "browse");
        int warmup = Integer.parseInt(arg(args, "--warmup", "15"));
        int duration = Integer.parseInt(arg(args, "--duration", "45"));
        int minId = Integer.parseInt(arg(args, "--min-id", "16"));
        int maxId = Integer.parseInt(arg(args, "--max-id", "10015"));

        // Latency histogram with 0.1 ms buckets up to 60 s, merged across users.
        int buckets = 600_000;
        LongAdder[] histogram = new LongAdder[buckets];
        for (int i = 0; i < buckets; i++) histogram[i] = new LongAdder();
        LongAdder errors = new LongAdder();
        LongAdder totalMicros = new LongAdder();
        long[] maxMicros = new long[users];

        AtomicBoolean recording = new AtomicBoolean(false);
        AtomicBoolean running = new AtomicBoolean(true);
        CountDownLatch done = new CountDownLatch(users);

        for (int u = 0; u < users; u++) {
            final int userIdx = u;
            Thread.ofVirtual().start(() -> {
                try (HttpClient client = HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(10)).build()) {
                    ThreadLocalRandom rnd = ThreadLocalRandom.current();
                    while (running.get()) {
                        String path = nextPath(scenario, rnd, minId, maxId);
                        HttpRequest req = HttpRequest.newBuilder(URI.create(base + path))
                                .timeout(Duration.ofSeconds(30))
                                .header("Accept", "application/json").GET().build();
                        long start = System.nanoTime();
                        boolean ok;
                        try {
                            HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
                            ok = resp.statusCode() == 200;
                        } catch (Exception e) {
                            ok = false;
                        }
                        long micros = (System.nanoTime() - start) / 1_000;
                        if (recording.get()) {
                            if (!ok) errors.increment();
                            histogram[(int) Math.min(buckets - 1, micros / 100)].increment();
                            totalMicros.add(micros);
                            if (micros > maxMicros[userIdx]) maxMicros[userIdx] = micros;
                        }
                    }
                } finally {
                    done.countDown();
                }
            });
        }

        Thread.sleep(warmup * 1000L);
        recording.set(true);
        long windowStart = System.nanoTime();
        Thread.sleep(duration * 1000L);
        recording.set(false);
        double seconds = (System.nanoTime() - windowStart) / 1e9;
        running.set(false);
        done.await();

        long[] counts = Arrays.stream(histogram).mapToLong(LongAdder::sum).toArray();
        long total = Arrays.stream(counts).sum();
        long max = Arrays.stream(maxMicros).max().orElse(0);
        System.out.printf(Locale.ROOT, "%s,%d,%d,%d,%.1f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f%n",
                scenario, users, total, errors.sum(), total / seconds,
                total == 0 ? 0 : totalMicros.sum() / 1000.0 / total,
                pct(counts, total, 0.50), pct(counts, total, 0.90), pct(counts, total, 0.95), pct(counts, total, 0.99),
                max / 1000.0);
    }

    private static String nextPath(String scenario, ThreadLocalRandom rnd, int minId, int maxId) {
        String detail = "/api/products/" + rnd.nextInt(minId, maxId + 1);
        if ("detail".equals(scenario)) return detail;
        int roll = rnd.nextInt(100);
        if (roll < 50) return detail;
        if (roll < 75) return "/api/products/category/" + rnd.nextInt(1, 9) + "?page=" + rnd.nextInt(0, 5) + "&size=20";
        if (roll < 90) return "/api/products/search?q=" + TERMS[rnd.nextInt(TERMS.length)] + "&size=20";
        return "/api/products/popular?limit=10";
    }

    private static double pct(long[] counts, long total, double p) {
        if (total == 0) return 0;
        long target = (long) Math.ceil(total * p);
        long seen = 0;
        for (int i = 0; i < counts.length; i++) {
            seen += counts[i];
            if (seen >= target) return (i + 1) / 10.0; // upper edge of the 0.1 ms bucket
        }
        return counts.length / 10.0;
    }

    private static String arg(String[] args, String name, String def) {
        for (int i = 0; i < args.length - 1; i++) if (args[i].equals(name)) return args[i + 1];
        return def;
    }
}
