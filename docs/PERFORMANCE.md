# Performance Testing

This document covers how ShopSphere is load-tested, how to reproduce the runs, and the numbers actually measured so far, with their limitations. Nothing here is estimated or carried over from elsewhere. The original design target was "about 72% lower latency with Redis caching at 800 concurrent users". It is treated as a hypothesis to test, not as a result.

## What is being compared

The only variable is `CACHE_ENABLED`:

| Variant | Behaviour |
|---|---|
| `cache-on` | Catalogue reads go through Redis cache-aside (`@Cacheable`). A hit skips PostgreSQL and Hibernate entirely. |
| `cache-off` | `NoOpCacheManager`: every read runs its SQL against PostgreSQL. All other code paths are identical. |

Both variants run the same jar with the same `dev,perf` profiles. The `perf` profile turns off auth rate limiting and raises the pools: Hikari 40, Tomcat 400 threads.

## Tools

### JMeter plan: `perf/jmeter/shopsphere-load-test.jmx`

There are seven scenarios. Each is a thread group sized by a property and switched off by default, so a run enables exactly the scenarios it needs:

| Property | Scenario | Requests |
|---|---|---|
| `auth.threads` | authentication | register once per thread, then login in a loop |
| `listing.threads` | product listing | paged `/api/products` with random sort, `/category/{id}`, `/popular` |
| `search.threads` | search | `/api/products/search` with 10 terms of varying selectivity |
| `detail.threads` | product detail | `/api/products/{random id}` |
| `cart.threads` | cart | add, view, update quantity, clear |
| `order.threads` | order creation | add to cart, then `POST /api/orders` |
| `mixed.threads` | mixed workload | 50% detail, 20% category listing, 15% search, 10% cart view, 5% checkout |

Other properties: `host`, `port`, `rampup` (default 30 s), `duration` (default 120 s), `product.min.id` and `product.max.id` (default 16–10015, the generated seed range).

```bash
# one scenario, all concurrency levels, HTML dashboards under perf/jmeter/results/
./perf/jmeter/run-jmeter.sh detail cache-on          # Windows: .\perf\jmeter\run-jmeter.ps1 -Scenario detail -Label cache-on
```

The plan is well-formed XML with 7 thread groups and 22 samplers, and its request bodies and JSON paths were checked against the DTOs. It has **not yet been executed in JMeter**: JMeter was not installed on the machine used for the measurements below.

### JDK load generator: `perf/loadgen/LoadGen.java`

`LoadGen.java` is a single-file, dependency-free closed-loop generator. It needs no build step: run it with `java perf/loadgen/LoadGen.java`.

- Each virtual user (a virtual thread with its own HTTP/1.1 keep-alive client) sends requests back to back with no think time.
- Latency is measured from send until the whole body has been read.
- Only the window after warm-up is recorded, into a 0.1 ms-resolution histogram; percentiles are the upper edge of their bucket.
- Any non-200 response or I/O error counts as an error.

Scenarios: `detail` (random product ids) and `browse` (50% detail, 25% category page, 15% search, 10% popular). Both are read-only, so repeated runs see identical data.

Scripts:

- `perf/run-loadgen.sh <label>` runs the concurrency matrix against one running instance.
- `perf/run-ab.sh` runs the **interleaved** A/B comparison. Start a cache-on instance on 8080 and a cache-off instance on 8081, both against the same PostgreSQL and Redis. The script then alternates between them at every concurrency level, and alternates which variant goes first, so both variants see the same machine conditions.

## Reproducing

```bash
./mvnw -DskipTests package
CACHE_ENABLED=true                   java -Xms1g -Xmx2g -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf &
CACHE_ENABLED=false SERVER_PORT=8081 java -Xms1g -Xmx2g -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf &
ROUNDS=2 ./perf/run-ab.sh            # results: perf/results/ab-results.csv
```

For trustworthy numbers:

- plug a laptop into AC power and use a high-performance power plan;
- close other heavy applications;
- ideally, run the load generator on a different machine from the server.

RESULTS_PLACEHOLDER
