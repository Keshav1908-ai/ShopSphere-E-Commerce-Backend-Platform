# Installation Guide

ShopSphere runs entirely on your machine: a JDK, a local PostgreSQL and a local Redis. It needs no Docker, cloud services or paid APIs.

## 1. Prerequisites

| Tool | Version | Notes |
|---|---|---|
| JDK | **25** | The build targets Java 25 (`java.version` in `pom.xml`). Check with `java -version`. |
| PostgreSQL | 14 or newer | Must allow `CREATE EXTENSION pg_trgm` (bundled with the standard installers). |
| Redis | 5 or newer | Optional at runtime: the app keeps working without it, just uncached. |
| Maven | not needed | Use the bundled wrapper, `./mvnw` (or `mvnw.cmd` on Windows). |
| JMeter | 5.6+ | Only for load testing. |

### Windows

- **JDK 25:** install Eclipse Temurin or Oracle JDK 25 and set `JAVA_HOME`.
- **PostgreSQL:** use the EnterpriseDB installer from postgresql.org. It installs PostgreSQL as a Windows service and includes `psql` and `pg_trgm`.
- **Redis:** there is no official native Windows build. Pick one:
  - **Memurai Developer** (Redis-compatible Windows service, free for development), or
  - **Redis inside WSL2:** `sudo apt install redis-server && sudo service redis-server start`. WSL forwards `localhost:6379` to Windows.

### macOS

```bash
brew install openjdk@25 postgresql@16 redis
brew services start postgresql@16
brew services start redis
```

### Linux (Debian/Ubuntu)

```bash
sudo apt install openjdk-25-jdk postgresql postgresql-contrib redis-server   # or Temurin 25 from adoptium.net
sudo systemctl enable --now postgresql redis-server
```

## 2. Create the database

```bash
# Linux/macOS: sudo -u postgres psql      Windows: psql -U postgres
CREATE USER shopsphere WITH PASSWORD 'choose-a-password';
CREATE DATABASE shopsphere OWNER shopsphere;
\c shopsphere
CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- needs superuser; the migration also tries to create it
```

The migration runs `CREATE EXTENSION IF NOT EXISTS pg_trgm`. Creating the extension yourself as a superuser, as above, means the application user doesn't need extension privileges.

## 3. Configure

```bash
cp .env.example .env          # Windows: copy .env.example .env
```

Edit `.env`:

| Variable | What to set |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | the database from step 2 |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | your Redis (defaults `localhost:6379`, no password) |
| `JWT_SECRET` | a **new** random base64 secret of at least 32 bytes: `openssl rand -base64 48`, or in PowerShell `[Convert]::ToBase64String((1..48 \| % { Get-Random -Max 256 }))` |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | the bootstrap admin, created at startup if missing. The password must pass the strong-password rule. |

`.env` is git-ignored. Never commit it. Spring imports it at startup, and real environment variables take precedence over it, so in CI or on a server you can skip `.env` and export the variables instead. The application has no built-in fallback for credentials or the JWT secret: it refuses to start if `JWT_SECRET` is missing, not base64, or shorter than 32 bytes. The placeholder in `.env.example` deliberately fails this check.

## 4. Run

```bash
./mvnw spring-boot:run                     # Windows: .\mvnw.cmd spring-boot:run
```

or build a jar and run it:

```bash
./mvnw clean package
java -jar target/shopsphere-1.0.0.jar
```

The default profile is `dev`. It applies the schema migration **and** the sample catalogue seed (8 categories, 10,015 products) from `db/seed`. For a database without sample data, activate any profile other than `dev`, for example `--spring.profiles.active=prod`. No `application-prod.yml` is needed: only `dev` adds `db/seed` to `spring.flyway.locations`.

Check it:

| URL | Expect |
|---|---|
| `http://localhost:8080/actuator/health` | `{"status":"UP"}` |
| `http://localhost:8080/swagger-ui.html` | the API docs |

Then log in as the admin through `POST /api/auth/login`, or import the Postman collection (see below).

## 5. Tests

```bash
./mvnw test
```

The suite contains 86 tests: unit tests with JUnit 5 and Mockito, and integration tests that boot the full app over HTTP. The integration tests start a **real embedded PostgreSQL** (zonky embedded-postgres, which downloads the binaries through Maven) and an **embedded Redis** process on free ports. You don't need Docker or a local PostgreSQL or Redis to run the tests.

## 6. Postman

1. Import `postman/ShopSphere.postman_collection.json` and `postman/ShopSphere-Local.postman_environment.json`.
2. Select the **ShopSphere Local** environment and set `adminEmail` and `adminPassword` to your `.env` values.
3. Run the collection top to bottom with the Collection Runner.

Requests pass ids and tokens to each other through collection variables. Every request asserts its expected status and error code. Each run uses fresh emails, SKUs and category names, so you can run the collection repeatedly.

## 7. Load testing

See [PERFORMANCE.md](PERFORMANCE.md).

## Troubleshooting

| Symptom | Fix |
|---|---|
| `JWT_SECRET must be base64-encoded` or `must decode to at least 32 bytes` at startup | Set `JWT_SECRET` to a base64 value of at least 32 bytes. |
| `password authentication failed for user` | Check that `DB_USERNAME` and `DB_PASSWORD` match step 2. |
| `permission denied to create extension "pg_trgm"` | Run `CREATE EXTENSION pg_trgm;` once as a superuser in the `shopsphere` database. |
| Health shows `redis: DOWN` | Start Redis. The API keeps working without it, with caching bypassed and a warning in the log. |
| `Unsupported class file major version` / `release 25 not supported` | `JAVA_HOME` points at an older JDK. |
| 429 on login during manual testing | Auth rate limiting is on (10/min). Set `RATE_LIMIT_ENABLED=false` for local experiments. |
