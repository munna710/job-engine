import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Submits many jobs concurrently and reports how fast the API accepted them.
 * Usage: java bench\Benchmark.java --jobs 300 --concurrency 16 --payload 0 --url http://localhost:8081
 */
public class Benchmark {

    public static void main(String[] args) throws Exception {
        int jobs = intArg(args, "--jobs", 300);
        int concurrency = intArg(args, "--concurrency", 16);
        String payload = stringArg(args, "--payload", "0");
        String baseUrl = stringArg(args, "--url", "http://localhost:8081");
        double rate = Double.parseDouble(stringArg(args, "--rate", "0"));

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        String body = "{\"jobType\":\"SLEEP\",\"payload\":\"" + payload + "\",\"priority\":5}";

        List<Long> latenciesMicros = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger failures = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<?>> futures = new ArrayList<>();
        long start = System.nanoTime();

        for (int i = 0; i < jobs; i++) {
            if (rate > 0) {
                long waitNanos = start + (long) (i / rate * 1e9) - System.nanoTime();
                if (waitNanos > 0) {
                    Thread.sleep(waitNanos / 1_000_000, (int) (waitNanos % 1_000_000));
                }
            }
            futures.add(pool.submit(() -> {
                HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/jobs"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                long begin = System.nanoTime();
                try {
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() != 202) {
                        failures.incrementAndGet();
                    }
                } catch (Exception ex) {
                    failures.incrementAndGet();
                }
                latenciesMicros.add((System.nanoTime() - begin) / 1000);
            }));
        }
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();

        double seconds = (System.nanoTime() - start) / 1e9;
        List<Long> sorted = new ArrayList<>(latenciesMicros);
        Collections.sort(sorted);

        System.out.printf("jobs submitted : %d (failures: %d)%n", jobs, failures.get());
        System.out.printf("elapsed        : %.2f s%n", seconds);
        System.out.printf("accept rate    : %.1f jobs/s%n", jobs / seconds);
        System.out.printf("POST latency   : p50 %.1f ms | p95 %.1f ms | p99 %.1f ms | max %.1f ms%n",
                percentile(sorted, 50), percentile(sorted, 95), percentile(sorted, 99),
                sorted.get(sorted.size() - 1) / 1000.0);
    }

    private static double percentile(List<Long> sortedMicros, int p) {
        int index = (int) Math.ceil(p / 100.0 * sortedMicros.size()) - 1;
        return sortedMicros.get(Math.max(index, 0)) / 1000.0;
    }

    private static int intArg(String[] args, String name, int fallback) {
        return Integer.parseInt(stringArg(args, name, String.valueOf(fallback)));
    }

    private static String stringArg(String[] args, String name, String fallback) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(name)) {
                return args[i + 1];
            }
        }
        return fallback;
    }
}