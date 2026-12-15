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

## Measured results (2026-12-15)

### Environment

| | |
|---|---|
| Machine | laptop, Intel Core i5-12500H (12 cores / 16 threads), 15.7 GB RAM, Windows 11, **AC power**, Balanced power plan (checked every 30 s during the run: 55 of 55 samples on AC) |
| Application | ShopSphere 1.0.0 jar on JDK 25.0.2, `-Xms1g -Xmx2g`, profiles `dev,perf` |
| PostgreSQL | 14.15, local, `shared_buffers=256MB`, `max_connections=200`, dev seed (10,015 products) |
| Redis | 5.0.14 (Windows port), local, persistence off |
| Load generator | `perf/loadgen/LoadGen.java`, **on the same machine** as everything else |
| Protocol | `perf/run-ab.sh`, `ROUNDS=2`: interleaved cache-on/cache-off, 15 s warm-up + 30 s measured per run, 32 runs in total |

Raw data: [`perf/results/ab-results-ac-power.csv`](../perf/results/ab-results-ac-power.csv). Each value below is the mean of the two rounds; the per-round averages differed by at most about 5%. All 32 runs completed with **0 errors**.

### `detail`: `GET /api/products/{random id}`

| Users | Avg on / off (ms) | Avg reduction | p95 on / off (ms) | p95 reduction | p99 on / off (ms) | Throughput on / off (req/s) |
|---|---|---|---|---|---|---|
| 100 | 8.1 / 11.2 | 28% | 12.2 / 23.8 | 49% | 17.1 / 116.5 | 12,422 / 8,849 |
| 300 | 25.8 / 35.6 | 28% | 33.0 / 92.3 | 64% | 40.9 / 217.4 | 11,628 / 8,411 |
| 500 | 45.0 / 58.8 | 23% | 56.6 / 165.1 | 66% | 67.2 / 491.0 | 11,119 / 8,556 |
| 800 | 70.5 / 90.6 | 22% | 82.9 / 334.8 | **75%** | 94.8 / 814.4 | 11,350 / 8,830 |

### `browse`: 50% detail, 25% category page, 15% search, 10% popular

| Users | Avg on / off (ms) | Avg reduction | p95 on / off (ms) | p95 reduction | p99 on / off (ms) | Throughput on / off (req/s) |
|---|---|---|---|---|---|---|
| 100 | 9.4 / 17.8 | 47% | 12.9 / 35.2 | 63% | 16.0 / 139.5 | 10,604 / 5,621 |
| 300 | 29.4 / 52.6 | 44% | 37.0 / 121.0 | 69% | 49.3 / 577.2 | 10,219 / 5,685 |
| 500 | 49.6 / 97.0 | 49% | 63.7 / 228.6 | 72% | 74.3 / 690.5 | 10,084 / 5,134 |
| 800 | 80.4 / 153.2 | **48%** | 101.2 / 521.0 | **81%** | 127.8 / 1,201.3 | 9,956 / 5,252 |

### What the numbers say

- **The 72% target is reproduced for tail latency, not for average latency.** At 800 concurrent users, Redis caching cut **p95 latency by 75% (detail) and 81% (browse)** and p99 by 88–89%. Average latency fell by **22% (detail) and 48% (browse)**. The earlier "72% latency reduction" claim did not say which statistic it meant; on this setup it holds for p95 and does not hold for the mean.
- **Caching mainly removes the slow tail.** Without the cache, every request needs a Hikari connection (pool of 40) and a SQL round trip, so under load requests queue behind the pool and p99 climbs to 0.8–1.2 s. With the cache, p99 stays below 130 ms at every concurrency level.
- **Throughput rose by 29–40% for detail and roughly doubled for browse.** Listing and search queries are more expensive in PostgreSQL than a primary-key lookup, so the mixed workload benefits more.
- **The average-latency gain is capped by this machine.** In a closed-loop test, average latency ≈ users ÷ throughput. The server, PostgreSQL, Redis and the load generator all shared 16 hardware threads, and at about 10–12k req/s the CPU was saturated in both variants. The cached path therefore could not get much faster on average. With the load generator on a separate machine, the average-latency gap would probably be larger, but that has **not** been measured.
- **Caveats:** these numbers come from one laptop, with all components on one machine and a Windows build of Redis. They show the *relative* effect of caching under identical conditions. They are not production capacity figures.

### Runs that are not used for the conclusions

These runs are kept in the repository for transparency, but are excluded from the results above:

| File | Why it is excluded |
|---|---|
| [`exploratory-cache-on-sequential.csv`](../perf/results/exploratory-cache-on-sequential.csv) | An early cache-on-only matrix, run before the A/B protocol existed. There is no matching cache-off run under the same conditions. |
| [`ab-results-on-battery.csv`](../perf/results/ab-results-on-battery.csv) | A complete A/B run, later found to have been taken on **battery power**: charge fell from 88% to 61% during it. Throughput collapsed to 500–1,000 req/s and varied randomly between runs. Redis `SLOWLOG` showed simple `GET`s taking 11–23 ms, a sign that the CPU was being throttled. Its only stable result, at 100 users, still favoured the cache (detail average 35.5 vs 212.5 ms). |

That run is why `run-ab.sh` interleaves the two variants, and why power state is now checked before measurements are trusted.

### Not yet measured

- the JMeter plan, in particular the auth, cart, order and mixed-write scenarios
- write-heavy load (checkout contention): correctness under concurrency is covered by `ConcurrentCheckoutIT`, but its throughput has not been benchmarked
- Redis-outage behaviour under load: verified functionally in `RedisOutageIT` only
- a load generator on a separate machine, and Linux hosts
