# Trading Dashboard

A real-time Angular trading dashboard backed by its own Spring Boot **order matching engine** (a mini stock exchange). Bots trade 10,000 made-up instruments; every price on screen comes from a real trade the engine made.

> **Status:** milestone 2. One bot trades one instrument, and its trades flow engine → Kafka → gateway → Redis + WebSocket → a live row in Angular. The order book supports limit orders, market orders and cancels with price-time priority. Features, architecture diagram and demo will be added as they're built.

## Measured so far

| What | Result |
|---|---|
| Order book throughput (one thread, JMH, mixed limit/cancel/market flow) | ~8.6 million orders/s on a laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25) |

Run it yourself: `cd backend && ./mvnw package -DskipTests && java -jar engine-benchmarks/target/benchmarks.jar -prof gc`

## Layout

| Folder | What it is |
|---|---|
| `backend/contracts` | Data shared by engine and gateway: Kafka message records and the instrument list |
| `backend/engine-core` | Plain-Java order books and matching logic (no Spring), unit tested and benchmarked on its own |
| `backend/engine-benchmarks` | JMH speed benchmarks for the order book |
| `backend/engine-service` | Spring Boot app that runs the order books and bots, and publishes trades and prices to Kafka |
| `backend/gateway-service` | Spring Boot app the browser talks to: login, order REST API, live WebSocket updates, Redis and Postgres |
| `frontend` | Angular app |
| `docker-compose.yml` | Kafka, Redis and Postgres for local development |
| `scripts` | `dev-up.ps1` / `dev-down.ps1`: the same services with plain Podman on Windows (no compose tool needed) |
| `docs` | Project notes and decisions |

## Prerequisites

- JDK 25
- Node 24 and npm 11
- Podman (or Docker) with a compose provider

## Run locally

1. Start Kafka, Redis and Postgres, either with a compose tool:

   ```sh
   podman compose up -d
   ```

   or, on Windows without one (safe to run again; does nothing if already running):

   ```powershell
   .\scripts\dev-up.ps1          # stop with .\scripts\dev-down.ps1 [-StopMachine]
   ```

2. Build the backend once, then start each service (in separate terminals, from `backend/`):

   ```sh
   ./mvnw install -DskipTests
   ./mvnw -pl engine-service spring-boot:run    # http://localhost:8081
   ./mvnw -pl gateway-service spring-boot:run   # http://localhost:8080
   ```

3. Start the Angular app (from `frontend/`):

   ```sh
   npm install
   npm start                                    # http://localhost:4200
   ```

   The dev server forwards `/api` and `/ws` to the gateway, so open http://localhost:4200 and the NOVA row updates live.

## Tests

```sh
cd backend && ./mvnw verify          # unit + Testcontainers tests (needs Podman/Docker running) + JaCoCo report
cd frontend && npm test -- --watch=false
```

CI runs both on every push and pull request (`.github/workflows/ci.yml`).
