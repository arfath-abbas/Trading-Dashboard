# Trading Dashboard

A real-time Angular trading dashboard backed by its own Spring Boot **order matching engine** (a mini stock exchange). Bots trade 10,000 made-up instruments; every price on screen comes from a real trade the engine made.

> **Status:** milestone 8. Market-maker and taker bots trade 10,000 made-up companies on a sharded engine (one thread per group of instruments, no locks). The engine publishes every trade to Kafka for history, plus a conflated "latest prices" feed every 100 ms; the gateway serves those prices to browsers over WebSocket (with Redis as a cache) and stores trades and one-minute candles in Postgres. The Angular market watch shows all 10,000 instruments in a virtual-scrolling table with search, sector filter, sorting, flashing price changes and dark/light themes, and streams live prices only for the rows on screen. One click starts a demo account ($100,000 of play money, JWT-secured): place limit and market orders, which go through a pre-trade risk check and Kafka to the engine; fills, holdings and live profit/loss update over the WebSocket. API docs at `/swagger-ui.html` on the gateway. Each instrument has its own page with a live candlestick chart (TradingView Lightweight Charts) and the live order book. Bots include trend followers and react to random sector news. Unit, integration and end-to-end tests (with accessibility checks) run in CI; see the [performance report](docs/PERFORMANCE.md). Deployment files and the server guide are ready; the live server and a demo GIF come next.

![Demo: live market watch sorted by volume, a demo account, a market order that fills, a limit order that is cancelled, the instrument page with chart and order book, and the light theme](docs/demo.gif)

## How it fits together

```mermaid
flowchart LR
    subgraph Browser
        UI["Angular app<br/>virtual table, charts, order ticket"]
    end
    subgraph Backend
        GW["gateway-service<br/>login (JWT), risk check, REST, WebSocket"]
        EN["engine-service<br/>10,000 order books, bots<br/>sharded, one writer thread per shard"]
        K[("Kafka<br/>orders, order-events<br/>trades, prices, depth")]
        R[("Redis<br/>latest prices")]
        P[("Postgres<br/>accounts, orders,<br/>trades, candles")]
    end
    UI -- "REST: place / cancel orders" --> GW
    GW <-- "WebSocket: prices, depth, own orders (100 ms batches)" --> UI
    GW -- orders --> K
    K -- orders --> EN
    EN -- "order events, trades,<br/>conflated prices, depth" --> K
    K --> GW
    GW --> R
    GW --> P
```

- Bots (market makers, takers, trend followers, sector news) place orders inside the engine; every price on screen comes from a real trade.
- The engine splits the 10,000 instruments over a few threads. Each thread owns its order books alone, so matching needs no locks.
- The browser subscribes only to the rows on screen. The gateway sends one batch every 100 ms with the latest price of each changed row.
- Orders are checked and their cash or shares set aside in Postgres before they go to Kafka, so a user can't spend money twice.
## Measured so far

On a laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25):

| What | Result |
|---|---|
| Order book throughput (one thread, JMH, mixed limit/cancel/market flow) | ~8.6 million orders/s |
| Whole engine in stress mode (4 shards, bots flat out, every trade published to Kafka) | ~8.7 million orders/s, ~735,000 trades/s |
| Gateway live prices while the engine makes ~650,000 trades/s | keeps up (Kafka lag ≈ 0), thanks to the conflated price feed |
| Market watch in the browser | 10,000 rows, 47 in the page at a time, 60 fps while updating |
| Lighthouse, production build, desktop | performance 99, accessibility 100 |

More in the [performance report](docs/PERFORMANCE.md).

Run them yourself (from `backend/`):

```sh
./mvnw package -DskipTests
java -jar engine-benchmarks/target/benchmarks.jar -prof gc
java -jar engine-service/target/engine-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=stress   # logs orders/s every 10 s
```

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
| `deploy` | Server files: the shared Caddy front door and this project's compose stack (see [server setup](docs/SERVER_SETUP.md)) |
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

   The dev server forwards `/api` and `/ws` to the gateway, so open http://localhost:4200 and the rows update live.

The engine runs a calm 5,000 orders/s by default. Change it with `ENGINE_BOT_RATE` and `ENGINE_SHARDS`, or use the `stress` profile for no limit.

## Tests

```sh
cd backend && ./mvnw verify          # unit + Testcontainers tests (needs Podman/Docker running); fails below 80% line coverage (JaCoCo)
cd frontend && npm test -- --watch=false
```

End-to-end tests (Playwright, with axe-core accessibility checks) run against the whole real stack. Start Kafka, Redis, Postgres, the engine and the gateway as in "Run locally", then:

```sh
cd frontend && npm run e2e           # starts or reuses the Angular dev server on 4200
```

Locally they use the installed Microsoft Edge (no browser download). The demo allows 10 new guest sessions per address per hour; for repeated runs start the gateway with `GATEWAY_GUESTS_PERADDRESSPERHOUR=1000`.

CI runs all three on every push and pull request (`.github/workflows/ci.yml`); the end-to-end job starts Kafka, Redis and Postgres as service containers.

## Deploy

- **Frontend:** Vercel (free Hobby plan), built from `frontend/` with `frontend/vercel.json`. The gateway's address is set in that file (`BACKEND_ORIGIN`; a Vercel environment variable of the same name overrides it).
- **Backend:** container images for amd64 and arm64 (`backend/Dockerfile`), published to GitHub Container Registry by CI on every green push to `main`, and run on a free Oracle Cloud ARM server behind Caddy (free HTTPS) with a free DuckDNS name.

Step by step: [docs/SERVER_SETUP.md](docs/SERVER_SETUP.md).

If the backend server is down, the Vercel site says so and shows the recording above instead of an empty table.

## License

[MIT](LICENSE)
