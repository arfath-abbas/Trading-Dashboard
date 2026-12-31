# Trading Dashboard – Project Context

Living notes for this project. Read this first in any new session, then continue the discussion.
Update this file after every decision.

## Status

- **Phase:** building. Owner said "go ahead" on 30 Dec 2026.
- **Milestone 0 (skeleton + CI): done.** Verified locally, committed and pushed by the owner (commit `47558a8`, personal identity), and GitHub Actions CI run #1 passed (45 s). The owner does all git actions.
- **Milestone 1 (walking skeleton): built and verified locally** on 30 Dec 2026: 31 backend tests (incl. Testcontainers Kafka/Redis) and 10 Angular tests pass; live run showed bot trades reaching the browser through the dev-server proxy every ~200 ms and the latest price saved in Redis.
- **Milestone 2 (matching engine core): built and verified locally** on 30 Dec 2026: 51 backend tests pass; JMH benchmark measured (see "Measured numbers").
- **Milestone 3 (10,000 instruments, market bots, sharded engine): built and verified locally** on 31 Dec 2026: 66 backend tests and 11 Angular tests pass; demo and stress runs measured (see "Measured numbers").
- **Milestone 4 (conflated price feed, trade history in Postgres, heartbeat): built and verified locally** on 31 Dec 2026: 75 backend tests and 11 Angular tests pass; demo and stress runs measured.
- **Milestone 5 (market watch UI): built and verified locally** on 31 Dec 2026: 32 Angular tests and 14 gateway tests pass; checked in a real browser (headless Edge via playwright-core, outside the repo) in both themes.
- **Milestone 6 (guest login, orders, risk check, holdings with live P&L): built and verified locally** on 31 Dec 2026 (see milestone 6 notes).
- **Milestone 7 (instrument page with live chart and order book, bot personalities): built and verified locally** on 31 Dec 2026 (see milestone 7 notes).
- **Milestone 8 (quality): built and verified locally** on 31 Dec 2026 (see milestone 8 notes). The e2e CI job has not run on GitHub yet.
- Milestones 0–7 are committed and pushed by the owner (last: `2a788df`). Milestone 8 is not yet committed (check `git log` before assuming).
- Next: milestone 9 (deploy).

## About the owner

- Full-stack developer, 4+ years: Angular, Java, AWS. Job hunting for fintech and backend roles.
- Building 3 complex portfolio projects for the resume, one per GitHub repo, worked on in parallel in separate workspaces:
  1. `invoice-financing-platform`: Spring Boot trade-finance API with a lifecycle state machine and a double-entry ledger (separate repo).
  2. `ai-document-assistant`: Angular + Spring Boot RAG app (separate repo).
  3. **`trading-dashboard`: this repo.**
- Every tool must solve a real problem in the project, so the owner can defend it in interviews.

## How to work with the owner

- Explain in plain, simple terms with everyday examples. Define technical terms on first use.
- Ask 1–2 questions at a time, as A/B/C options plus "D. Not sure, explain more", with a recommendation and the reason.
- Keep answers concise.

## What this project is

An Angular real-time trading dashboard backed by our own Spring Boot **order matching engine** (a mini stock exchange). Prices on screen come from real trades the engine makes, not made-up numbers.

Planned flow: bots (fake traders) place orders → matching engine matches them → trades published to Kafka → gateway service keeps the latest prices in Redis and pushes live updates to the browser → Angular shows the big live table, charts and order book, and lets the user place orders.

## Decisions made

| # | Decision | Reason |
|---|---|---|
| 1 | Backend: **Java + Spring Boot** only (no Quarkus). Maven. | Matches job-ad keywords |
| 2 | Frontend: **Angular**, in its own `frontend/` folder with its own `package.json` and build | Separate deployable unit |
| 3 | Add an **order matching engine** to the project (instead of a simple fake price server) | Makes it full stack; shows Java concurrency and measured speed |
| 4 | **One repo** for this project: `backend/`, `frontend/`, `docker-compose.yml`, `docs/`, `README.md`. Public on GitHub (`github.com/arfath-abbas/Trading-Dashboard`) | One link, one README, one `compose up` for recruiters |
| 5 | **Free tiers only** for running and hosting | Owner is job hunting |
| 6 | **Bots run on the backend** to generate volume. No in-browser mock data; the UI makes real backend calls | Realistic, and lets us measure real performance |
| 7 | Tools: **Kafka** (engine → gateway), **Redis** (latest prices), **Postgres** where persistence is needed | Each solves a real problem here |
| 8 | Local dev: Spring Boot and Angular run directly (`mvn spring-boot:run`, `ng serve`). **Podman** (already installed, free) runs only Kafka, Redis and Postgres, plus Testcontainers. Our own apps are containerised only for deployment | Kafka/Redis don't run well natively on Windows; no free managed Kafka |
| 9 | Repo lives at `C:\Personal\Trading-Dashboard` (moved out of the work OneDrive folder) | Avoids OneDrive sync slowing builds |
| 10 | Big table = **market watch of 10,000 instruments** (one row per instrument: latest price, change, volume) as the main screen, plus a small **"My orders"** panel showing the user's own orders and their status. So the engine runs 10,000 order books and bots spread trading across them | Market watch is the hardest live-rendering test (rows change constantly), which backs the resume line; "My orders" is needed anyway for order entry and stays small |
| 11 | **WebSocket** for live updates (server → browser), with the browser **subscribing only to the rows on screen** and changing the subscription as the user scrolls. **REST** for placing and cancelling orders | WebSocket is the trading-screen standard and a common fintech job-ad keyword; two-way line makes scroll-based subscribing easy. REST keeps orders simple request-and-reply, documented in OpenAPI and easy to test |
| 12 | Angular state: **NgRx SignalStore** (signals-based NgRx). **RxJS** handles the incoming WebSocket stream and feeds the store | Signals redraw only changed cells, which matters with 10,000 live rows; still gives the NgRx job-ad keyword without classic NgRx's boilerplate and per-tick overhead |
| 13 | Order types: **limit, market, cancel**. Engine handles price-then-time queue priority, partial fills and market orders walking the book. Amend, IOC and FOK are stretch goals | Covers the core matching logic interviewers ask about without extra edge cases up front |
| 14 | Instruments: **10,000 made-up companies**, each with code, name, sector and starting price, **generated from a fixed seed** (same list every run) | Avoids misleading real names with fake prices; sectors give the table something to filter/group by; fixed seed makes tests and demo repeatable |
| 15 | Bots: **market makers** (always quote a buy and a slightly higher sell price) + **takers** (randomly trade against them, often with market orders) + **personalities**: trend followers and random **sector news events** that move a whole sector | Realistic, always-filled order book and steady trades; personalities make charts more interesting and use the sectors from #14 |
| 16 | Bot activity: **adjustable rate**. Calm default for the hosted demo (shared free server); local **stress mode** runs flat out for benchmarks. Activity is skewed: a few hundred busy instruments, the rest quiet | Keeps the shared server light while still producing big measured throughput numbers; skew mimics real markets |

Decisions #17–#25 were chosen by Kiro (its recommendations) at the owner's request. The owner may override any of them.

| # | Decision | Reason |
|---|---|---|
| 17 | Login: **one-click guest login**. "Start demo" creates a temporary trader; the backend issues a signed **JWT** checked by **Spring Security** on every REST call and on the WebSocket connection. Guest accounts expire (about 24 h) and are cleaned up; guest creation is rate-limited per IP. No Keycloak | No sign-up friction for recruiters; each visitor has their own orders; still shows real security work. Keycloak costs too much memory on the shared server |
| 18 | Money and holdings: each guest starts with **fake cash and some shares**. A **pre-trade risk check** rejects orders the trader can't afford or shares they don't hold. **Positions panel with live profit/loss**. Simple cash and share counts, not a full ledger. Bots are exempt from risk checks (treated as exchange-run liquidity) | Live P&L reuses live prices; risk checks are a realistic, recognisable detail; ledgers are already covered by the invoice-financing project |
| 19 | Persistence: live **order books stay in memory** in the engine (speed). **Postgres** stores instruments, guest traders, user orders and their status, trades, cash and positions, and **1-minute price candles** for chart history. Written by a **Kafka consumer in batches**, so the database never slows matching. Bot orders are not stored one by one (only their trades). Hosted demo keeps a limited history window. On engine restart, books start empty (bots refill) and users' waiting orders are cancelled, like an exchange closing for the day. Schema changes via **Flyway** | Keeps matching fast; stores only what the UI and charts need; versioned schema |
| 20 | Big table: **own table built on Angular CDK virtual scroll** (only visible rows are drawn), with sorting, filtering by sector and text, and cells that briefly flash when the price moves. Incoming updates are applied in batches, at most once per screen frame. No AG Grid | This is the performance work the resume line claims; full control for measuring |
| 21 | Charts: **TradingView Lightweight Charts** (free, Apache 2.0, built for candlestick charts, canvas-based, small). Its licence requires crediting TradingView, so keep its default attribution logo on | Made for financial charts and fast; free |
| 22 | Tests and Angular version: **Playwright** for end-to-end tests; **Vitest** for Angular unit tests (Angular CLI default since v21); backend **JUnit 5 + Testcontainers**. Use the **latest stable Angular** at setup (v22, released June 2026; re-check), standalone components, OnPush/zoneless | Playwright is free, multi-browser, runs in GitHub Actions and can wait for live WebSocket data; Vitest is Angular's current default |
| 23 | Visual style: **dark "modern trading terminal"** look with our own design tokens (CSS variables), not the default Angular Material look. Angular CDK for behaviour only. Monospaced numbers so digits line up (e.g. JetBrains Mono, free) plus a clean text font (e.g. Inter, free). Up/down shown with **colour plus arrow/sign** (never colour alone), WCAG AA contrast | Distinctive rather than template-looking; accessible for colour-blind users |
| 24 | Order of work: **walking skeleton first**, then widen (see Milestones). Rejected: building layer by layer (integration problems found late) and UI-first with fake data (conflicts with #6) | Something real and demoable early; proves the whole pipeline before scaling |
| 25 | CI from day one: GitHub Actions builds and tests on every push from milestone 0 | Catches breakage early; recruiters see green builds |
| 26 | **Dark and light themes with a toggle** (owner's decision, replaces "dark only" in #23). First visit follows the device's setting (`prefers-color-scheme`); the user's choice is remembered in the browser (localStorage). Both themes come from the same design tokens; charts switch colours too; both themes must pass WCAG AA contrast, including the up/down flashes | Owner wants users to choose; CSS-variable tokens make a second theme cheap |
| 27 | Backend split (Kiro's pick at "go ahead"; owner may override): Maven multi-module `backend/` with **`engine-core`** (plain Java, no Spring: books + matching, unit tests, JMH), **`engine-service`** (Spring Boot, port 8081: runs the books and bots in-process, publishes trades/prices to Kafka) and **`gateway-service`** (Spring Boot, port 8080: guest login/JWT, order REST API, WebSocket, Redis, Postgres). Base package `io.github.arfathabbas.trading`. Spring Boot 4.2.1, Java 25, Maven wrapper | Matching logic testable and benchmarkable without Spring; only two JVMs on the shared free server |
| 28 | **No compose provider on the owner's laptop** (owner's decision). Kafka, Redis and Postgres are started one by one with `podman run`; a small PowerShell helper script with those commands is added in milestone 1. `docker-compose.yml` stays in the repo for other machines and recruiters, and must be kept in step with the script | Avoids installing extra software on the BT laptop |
| 29 | WebSocket protocol: **plain WebSocket with our own small JSON messages** (no STOMP). The browser sends one message with its full list of visible instruments (replaces the previous list). The server sends **one batch every ~100 ms containing only the latest price per changed row** (conflation). We handle reconnect and heartbeat ourselves | Batching + conflation is the core performance story; STOMP's one-channel-per-row model fits a scrolling table badly |
| 30 | Kafka message format: **JSON**, defined as Java records in a small shared module. Switch to Protobuf later only if the performance report shows JSON is a bottleneck | Readable, easy to debug, no extra servers; a later switch would be backed by measurements |
| 31 | Day-to-day testing: **local, with one-command scripts** `scripts/dev-up.ps1` (starts the Podman machine and Kafka/Redis/Postgres; does nothing if already running) and `scripts/dev-down.ps1`. Run once per laptop session. Once the shared server exists, also deploy there after each milestone as a final check. Rejected: server-only testing (server not set up yet; minutes per try; unfinished code public) | Keeps the fast laptop loop without repeated manual Podman steps (owner's concern) |
| 32 | Order rules (Kiro's pick in milestone 2; standard exchange behaviour): the engine gives every order its id; **market orders never wait** (unfilled part is cancelled and reported); cancel is by order id and returns false for unknown/filled orders; an id already waiting can't be reused. Engine benchmark mix: 45% limit, 45% cancel, 10% market, book held at ~1,000 orders | Matches how real exchanges behave and keeps the book bounded |
| 33 | Engine threading (owner's choice): **sharded single-writer threads**. Instruments are split across `engine.shards` threads (`i % shards`); each thread alone owns its order books and the bots for them, so no locks. Order ids per shard: `shard+1`, step `shards`. User orders (milestone 6) will reach a shard through a queue | Uses all CPU cores; no lock contention; well-known exchange design to discuss in interviews |
| 34 | Keeping up with volume (owner's choice C): the engine publishes **conflated price batches** (topic `prices`: per shard every 100 ms, only instruments whose last price or best bid/ask changed, at most 1,000 rows per message, plus all instruments every 30 s) and the gateway's live prices read only that. Every trade still goes to topic `trades`, read **in batches** by the history writer for Postgres | Gateway live-price load no longer grows with trading volume; batching is needed anyway to store every trade |
| 35 | Milestone 4 details (Kiro's picks; owner may override): trades carry a **run id** (engine start time) so ids never clash across restarts; Postgres keeps **trades 1 h** and **1-minute candles 24 h** (limited window for the free server, #19); one SQL statement per batch inserts trades with `ON CONFLICT DO NOTHING` and adds only new ones to candles (duplicates never double-count); 3 parallel history writers (one per partition); **heartbeat** to browsers every 15 s, browser reconnects after 45 s of silence; gateway runs in UTC | Correct under Kafka redelivery and restarts; bounded disk use |
| 36 | Market watch details (Kiro's picks in milestone 5; owner may override): only rows on screen stream live; a compact **all-prices summary** (`GET /api/prices/summary`, parallel arrays in instrument order, ~100 KB gzipped) fills every row at start; **sorting by a live column (bid/ask/last/change/volume) re-sorts every 5 s**, not on every tick, so rows don't jump; text columns sort A→Z first, number columns highest first. Change % is measured from the instrument's start price (each engine run is a "trading day"). Fonts Inter + JetBrains Mono (OFL) bundled from npm, no Google Fonts. Theme applied by an inline script in `index.html` before Angular starts | Sorting/filtering all 10,000 rows needs all prices, but streaming all would exceed the 200-symbol limit and waste bandwidth; periodic re-sort is the usual trading-screen behaviour |
| 37 | User orders reach the engine **through Kafka** (owner's choice A): gateway → topic `orders` (key = symbol) → engine routes to the owning shard's queue; engine → topic `order-events` (key = account) with ACCEPTED / FILL / CANCELLED / REJECTED, plus ENGINE_STARTED (run id) on every engine start → gateway → browser over the WebSocket. The engine stays private; orders sent while it is down are carried out when it returns | How exchanges sequence orders; decoupled; nothing lost on an engine restart |
| 38 | **Pre-trade risk check in the gateway** (owner's choice A): accounts, cash and shares in Postgres; placing an order sets aside ("reserves") the cash (buy: price × qty) or shares (sell) with one conditional UPDATE, in the same transaction that stores the order; the order is sent to Kafka only **after** that commit (changed in milestone 8, see #43); fills settle and free the reservation; cancels/rejections free what is left. Market orders carry a **protection price** (best offer ± 5%): the engine fills within it and cancels the rest, so a market buy can never cost more than was set aside | One user's orders span several engine shards, so checking in the engine would need cross-shard locking; conditional UPDATEs make concurrent orders safe without Java locks |
| 39 | Milestone 6 details (Kiro's picks; owner may override): guests get $100,000 + 100 shares in 5 instruments picked from the account id, cost basis at the current price; token = HS256 JWT (24 h, subject = account id), secret from `GATEWAY_JWT_SECRET` (random per start if unset); token kept in localStorage (trade-off noted: readable by page scripts; acceptable for fake-money guests, no third-party scripts); WebSocket sign-in by an `auth` message, not the URL (keeps tokens out of logs); order ref (UUID) chosen by the browser and kept until success, so a retried or double-clicked order is placed once; ticket shows a loader with backdrop and locks while sending; 10 guest sessions per IP per hour; orders kept until the guest expires | Idempotent orders and blocked double submits (owner's standing preference); simple, stateless auth |
| 40 | Live order book (owner's choice C): each engine shard publishes, every 500 ms, the **top 5 prices per side of every book that changed** (topic `depth`, `DepthBatch` ≤ 500 books per message), plus all its books every 60 s. The gateway keeps the latest per instrument and sends it to browsers that follow that instrument (`{"type":"depth","symbol":...}` on the WebSocket) | Same shape as the price feed (#34): simple, bounded load, no request channel back to the engine |
| 41 | Milestone 7 details (Kiro's picks; owner may override): trend followers = 30% of taker orders trade in the direction of an instrument's recent fair-price moves (moving average); each taker order moves the maker's fair price 2 bps its way (price impact); sector news on average once a minute (checked each second), moving every instrument of one sector by 0.9–3% at once with immediate requotes, logged as `News: Energy +2.1%`; candles from `GET /api/candles/{symbol}?minutes=` (public, last 240 min on the page) and extended live in the browser from price changes; company name in the table opens `/instrument/:symbol`, the symbol button picks it for the ticket | Momentum and sector moves make charts look like a real market; reusing live prices for the current candle avoids another feed |
| 42 | **Playwright end-to-end tests run locally and in GitHub Actions against the full real stack** (owner's choice A): Kafka, Redis, Postgres as service containers, engine and gateway jars, Angular dev server. Rejected: B (local only; nobody notices when they break), C (CI against a fake backend; conflicts with #6) | Catches real integration bugs (it found two in its first runs, see milestone 8 notes); green e2e badge for recruiters |
| 43 | Milestone 8 details (Kiro's picks; owner may override): **commit the order, then send it to Kafka** (was: send inside the transaction). The engine answers in milliseconds, and its ACCEPTED event could arrive before the commit, find no order and be skipped, leaving the order "Sending" for ever (found by the e2e test). If the send fails, the order is deleted and what it set aside is freed, so a retry with the same ref places it. The browser keeps a newer WebSocket version of an order rather than the older POST reply. **JaCoCo gate: 80% line coverage per module** in `mvnw verify` (benchmarks module skipped). E2E tests share one guest session per file (10 per address per hour, #39); CI raises the limit with `GATEWAY_GUESTS_PERADDRESSPERHOUR`. Lighthouse and axe are run against a production build; dev-server Lighthouse numbers are not quoted | Fixes a real race; keeps quality measurable in CI |

## Built so far (milestone 0)

- `backend/`: parent POM (Spring Boot 4.2.1 parent, JaCoCo 0.8.16 report on `verify`), three modules, Maven wrapper (Maven 3.9.16). Each service has an `/actuator/health` test. Mockito is loaded as a Java agent in the service modules (self-attaching is blocked by future JDKs).
- `frontend/`: Angular 22.3 (CLI 22.3.2), standalone, zoneless, SCSS, routing, no SSR, Vitest. Welcome page replaced by a placeholder.
- `docker-compose.yml`: Kafka 4.4.0 (KRaft, single node), Redis 8.12 (no persistence), Postgres 18. Ports bound to 127.0.0.1, overridable (`KAFKA_PORT`, `REDIS_PORT`, `POSTGRES_PORT`) in case other projects use the defaults. Dev-only credentials `trading`/`trading`.
- `.github/workflows/ci.yml`: backend `mvnw verify` (Temurin 25) + coverage artifact; frontend `npm ci`, tests, build (Node 24).
- Root `README.md`, `.gitignore`, `.gitattributes` (LF in repo, CRLF for `.cmd`).

## Built so far (milestone 1, walking skeleton)

- `scripts/dev-up.ps1` / `dev-down.ps1` (+ `podman-common.ps1`): start/stop Podman machine and containers `td-kafka`, `td-redis`, `td-postgres` (volumes `td-kafka-data`, `td-postgres-data`). Works in Windows PowerShell 5.1 and 7.
- `backend/contracts` (new module): `TradeEvent` (prices as `long` cents), `Topics.TRADES = "trades"`, `Instrument`, `Instruments.all()` (one instrument `NOVA` for now; replaced by the seeded 10,000 in milestone 3). Both services read the instrument list from here.
- `engine-core`: `OrderBook` with limit orders only, price-time priority, partial fills, trades at the waiting order's price. Not thread-safe by design.
- `engine-service`: `MatchingEngine` (one book per instrument, one lock), `SimpleBot` (seeded random limit orders within ±0.5% of last price, every `engine.bot.interval` = 200 ms), `KafkaTradePublisher` (key = symbol, plain JSON without type headers, `linger.ms=5`). Topic `trades` created with 3 partitions.
- `gateway-service`: Kafka listener → `PriceBoard` (latest row per symbol + changed set = conflation) → `PriceBroadcaster` every `gateway.flush-interval` = 100 ms saves changed rows to Redis (`price:<symbol>`, one MSET) and pushes them over `/ws/prices` (`PriceStreamHandler`). Subscribe message replaces the whole list; snapshot on subscribe; invalid messages close the socket (1007); max 200 symbols (1008); 16 KB max message; allowed origins `gateway.allowed-origins` (default `http://localhost:4200`); slow clients dropped (5 s / 512 KB). Restores last prices from Redis at startup. `GET /api/instruments`. Bad Kafka messages are skipped (ErrorHandlingDeserializer).
- `frontend`: lazy-loaded `MarketWatch` page, `MarketStore` (NgRx SignalStore 22), `PriceStreamService` (RxJS `webSocket`, reconnects 1 s → 30 s backoff, re-subscribes on reconnect, live/reconnecting status shown with `role="status"`). Dev-server proxy (`proxy.conf.json`) sends `/api` and `/ws` to the gateway on 8080, so the browser uses one origin. Styling is a placeholder until milestone 5.
- Known gaps, planned: ~~unmatched bot orders pile up~~ (fixed in milestone 2: the bot cancels its oldest once it has 50 waiting); a redelivered Kafka trade is counted twice in volume (milestone 4); no heartbeat yet (milestone 4); gateway uses one fixed consumer group `gateway`, so a second gateway instance would split trades instead of each getting all (fine for one instance).

## Built so far (milestone 2, matching engine core)

- `engine-core`: `OrderBook(symbol, TradeListener)` with `submitLimit` (returns quantity left waiting), `submitMarket` (returns quantity cancelled), `cancel(orderId)`. Each side is a `TreeMap` of `PriceLevel`s; each level is a doubly linked queue of `RestingOrder`s (O(1) add, take-from-front and cancel); a `HashMap` from id to order. Trades go to the listener as they happen.
- Tests: hand-written cases (limit, market, cancel, validation) plus `OrderBookRandomTest`, which runs 20,000 random limit/market/cancel orders for each of 5 seeds against a deliberately simple `ReferenceOrderBook` (test code) and checks identical trades, prices and order counts, and that the book is never left crossed.
- `engine-benchmarks` (new module): JMH 1.37, `OrderBookBenchmark.mixedOrderFlow`; built as `backend/engine-benchmarks/target/benchmarks.jar` by the normal build but not run by it. Run with `java -jar engine-benchmarks/target/benchmarks.jar -f 3 -prof gc`. JMH 1.37 prints a harmless `sun.misc.Unsafe` deprecation warning on JDK 25.
- `engine-service`: `MatchingEngine` now has `submitLimit`/`submitMarket`/`cancel` returning `OrderResult(orderId, trades, leftoverQuantity)`; `SimpleBot` keeps at most 50 waiting orders per instrument by cancelling the oldest.

## Built so far (milestone 3, 10,000 instruments and market bots)

- `contracts`: `Instruments.all()` = 10,000 made-up companies from seed 2026 (`InstrumentGenerator`): invented syllable names + sector word + suffix ("Arar Pharma Inc"), tickers from the name (3–5 letters, unique), 10 sectors, start prices $1–$500 log-uniform, sorted by symbol. `Instruments.generate(count, seed)` for small test lists.
- `engine-service`: `SimpleBot` removed. `ShardedEngine` (SmartLifecycle) splits instruments over `EngineShard` threads (`engine-shard-N`), each with its own `MatchingEngine` (no locks now), `MarketBots` and `RateLimiter`. `MarketBots`: per instrument one market maker quoting 3 levels each side around a fair price (half-spread 5 bps, min 1 cent; fair price random-walks 5 bps per requote; requote = cancel own orders + place 6), and takers sending market orders of 1–100 shares; each step picks an instrument by weight (300 busy instruments chosen from the seed get weight 50) and does a taker order or a requote 50/50. Makers alone never trade with each other; every trade is a taker hitting a maker.
- Settings: `engine.shards` (default 2, `ENGINE_SHARDS`), `engine.bots.orders-per-second` (default 5,000, `ENGINE_BOT_RATE`; 0 = no limit), `seed`, `busy-instruments`, `busy-weight`. Profile `stress` (`--spring.profiles.active=stress`): 4 shards, no limit. `EngineStats` logs orders/s and trades/s every 10 s and exposes `engine.orders` / `engine.trades` at `/actuator/metrics`.
- Kafka `trades` topic now keeps at most 1 hour or 256 MB per partition (64 MB segments), applied to existing topics too (`spring.kafka.admin.modify-topic-configs`). Producer uses lz4 compression and 64 KB batches.
- Fixed: the apache/kafka image wrote data to `/tmp` inside the container, not the mounted volume; `KAFKA_LOG_DIRS=/var/lib/kafka/data` added to `docker-compose.yml` and `dev-up.ps1` (the dev container was recreated).
- `gateway-service`: gzip compression for JSON responses (instrument list 922 KB → 126 KB). Tests use a generated symbol.
- `frontend` (interim until milestone 5): shows and subscribes to the first 100 instruments only (`INTERIM_VISIBLE_ROWS`) and says "Showing the first 100 of 10,000".
- Known gaps, planned: in stress mode the gateway consumes ~155k trades/s while the engine produces ~735k/s, so the gateway falls behind (milestone 4: batch consumption and/or publishing conflated prices). Engine JVM used ~1.9 GB in stress with no `-Xmx`; set heap limits before deploying to the shared server (milestone 9). Quiet instruments trade about once a minute at the demo rate.

## Built so far (milestone 4, price feed and trade history)

- `contracts`: `TradeEvent` gained `runId`; new `InstrumentPrice` (symbol, last price, last qty, volume, trade count, best bid, best ask, asOf; counts are per engine run; 0 = no offers) and `PriceBatch` (shard, sequence, full, prices ≤ 1,000); `Topics.PRICES`.
- `engine-service`: `PriceTracker` per shard (latest state + changed list; conflation); `MatchingEngine` records best bid/ask after every order/cancel and trades into it; `EngineShard` publishes changed prices every `engine.prices.flush-interval` (100 ms) and all every `full-refresh-interval` (30 s), split into ≤ 1,000-row batches, via `KafkaPricePublisher` (key `shard-N`). Topic `prices`: 3 partitions, 10 min / 64 MB retention. Producer `max.block.ms` 5 s so an unreachable Kafka can't stall a shard for 60 s.
- `gateway-service`: `PriceBatchListener` (group `gateway-prices`, `latest`) → `PriceBoard` (now just latest row per symbol; volume comes from the engine, so the double-count gap is gone). `TradeHistoryWriter` (group `gateway-history`, `earliest`, 3 concurrent batch consumers, `gateway.history.enabled`) → `TradeHistoryRepository`: one CTE statement per batch (`unnest` arrays → insert trades `ON CONFLICT DO NOTHING RETURNING` → aggregate per symbol-minute → upsert `candles_1m`). Flyway `V1__trade_history.sql` (tables `trades` PK (symbol, run_id, trade_id), `candles_1m` PK (symbol, minute), time indexes for cleanup). Cleanup every 60 s deletes trades older than 1 h and candles older than 24 h. Kafka values read as strings and parsed in the listeners (bad messages skipped); failed batches retried every 2 s for ~30 s, then skipped (`DefaultErrorHandler`). WebSocket heartbeat every 15 s. Unreadable rows saved in Redis by an older version are skipped. JVM default time zone forced to UTC (PostgreSQL 18 rejected the laptop's legacy "Asia/Calcutta" zone name).
- `frontend`: `PriceRow` matches `InstrumentPrice`; table shows Bid / Ask / Last / Last qty / Volume / As of; heartbeats filtered out; no message for 45 s = reconnect.
- Known gaps: in stress mode the history writer stores ~51k trades/s against ~650k/s produced, so it falls behind and Kafka's 1 h / 256 MB retention will drop unstored trades. Stress mode is for engine benchmarks; run it with `GATEWAY_HISTORY_ENABLED=false` or accept gaps. Running gateway + Postgres + stress engine on one laptop also cut the engine to ~2.9 M orders/s (CPU contention). A stress run left ~8.7 M trades (1.3 GB) in the local database; the 1 h cleanup removes them next time the gateway runs.

## Built so far (milestone 5, market watch UI)

- `gateway-service`: `PriceController` `GET /api/prices/summary` (`lastPriceCents`, `bestBidCents`, `bestAskCents`, `volume` arrays aligned with `GET /api/instruments`; 0 = unknown); `PriceBoard.get(symbol)`.
- `frontend/src/app/market`:
  - `MarketStore` (SignalStore): all instruments; **one signal per row** (`rowFor(symbol)`), so a price change redraws only that row; incoming updates buffered and applied **once per animation frame** (`FRAME_SCHEDULER` token, manual in tests); `visible` = filtered (text in symbol/name, sector) + sorted list; live-column sorts read prices untracked and re-sort on `sortVersion` (summary reloaded every 5 s while live-sorted); `watch(symbols)` dedupes and caps at 200.
  - `PriceStreamService`: `connect()` (one reconnecting socket) + `watch(symbols)` (sends a new subscribe; re-sent after reconnects).
  - `MarketWatch`: toolbar (search, sector select, "N of 10,000 instruments" with `aria-live`, Live/Reconnecting status), ARIA table (`role=table/row/columnheader/rowheader/cell`, `aria-rowcount`, `aria-rowindex`, `aria-sort`, sort buttons), CDK `cdk-virtual-scroll-viewport` (row height 32 px, buffer 320–640 px). The rendered range (debounced 150 ms) drives `store.watch`.
  - `MarketRow`: Symbol, Name, Sector, Bid, Ask, Last, Change (▲/▼ + sign + colour), Volume. Last cell flashes green/red on live moves by alternating two identical CSS animations (no timers); rows appearing while scrolling don't flash for older changes (`linkedSignal`). Flash off with `prefers-reduced-motion`.
  - `format.ts`: shared `Intl.NumberFormat`s (price, count, change %).
- `frontend/src/app/theme/ThemeService`: `data-theme` on `<html>`, first visit follows `prefers-color-scheme`, choice saved in localStorage (`td-theme`); toggle button in the header labelled with what it switches to.
- `styles.scss`: design tokens for both themes (backgrounds, text, accent amber, up/down, flash tints, focus ring), shared row grid, focus-visible outlines. Lowest text contrast measured: dark 5.8:1, light 4.6:1 (all pairs ≥ 4.5:1, WCAG AA).
- Removed the milestone 3 "first 100 rows" stopgap.
- Browser check (headless Edge, 1440×900): 43 rows rendered of 10,000; one subscribe of 43 symbols; scrolling to row ~5,000 re-subscribed to the new rows; volume sort and `aria-sort` work; search "pharma" → 190 rows; theme toggle switches, persists over reload; no console errors. Bundle: initial 289 kB raw / 81 kB transferred, market-watch chunk 44 kB / 13 kB.
- Known: right after a live sort the order drifts until the next 5 s re-sort (by design).

## Built so far (milestone 6, guest trading)

- `contracts`: `OrderCommand` (PLACE/CANCEL, orderRef, accountId, symbol, side, type, price = limit or protection price, quantity), `OrderEvent` (ACCEPTED, FILL with runId + tradeId, CANCELLED, REJECTED, ENGINE_STARTED), `OrderSide`, `OrderType`, topics `orders` and `order-events` (3 partitions, 1 day retention).
- `engine-service`: `OrderCommandListener` (group `engine-orders`, `earliest`) → `ShardedEngine.submit` → shard's `ConcurrentLinkedQueue` (thread woken with `unpark`) → `UserOrders` per shard: tracks users' order ids, reports ACCEPTED before fills, FILLs for both sides (also when bots trade against a waiting user order, via `TradeObserver` on `MatchingEngine`), market = fill within protection price then cancel the rest; duplicate commands ignored (last 100,000 refs); cancel by another account rejected. `ShardedEngine` publishes ENGINE_STARTED at start and starts before / stops after the Kafka listeners (phase 0).
- `gateway-service`:
  - Security (`security/`): Spring Security resource server, HS256 JWT (`GuestTokens`), public: market data, `POST /api/session`, `/ws/**`, health, API docs; everything else needs the token. CORS for `gateway.allowed-origins`. `GuestRateLimiter` (in memory, per IP per hour).
  - Flyway `V2__accounts_and_orders.sql`: `accounts` (cash, reserved; CHECK reserved ≤ cash), `positions` (quantity, reserved, cost; CHECK reserved ≤ quantity), `orders` (ref = browser UUID, status PENDING/OPEN/FILLED/CANCELLED/REJECTED, reserved cash left, run id), `fills` (PK order + run + trade, so a fill counts once).
  - `trading/`: `TradingService` (create guest, place with risk check + Kafka send in one transaction (since milestone 8: commit, then send, #43), cancel, apply events with the order row locked `FOR UPDATE`, engine restart closes OPEN orders from older runs), `OrderEventListener` (group `gateway-order-events`, `earliest`), `UserUpdates` (pushes `{"type":"account",account,orders}` to the user's sockets), `GuestCleanup` (deletes expired guests every 10 min), `TradingController`: `POST /api/session`, `GET /api/account`, `GET /api/orders`, `POST /api/orders` (202; same ref → existing order), `DELETE /api/orders/{ref}` (202), errors as RFC 9457 problem details (`TradingErrors`).
  - OpenAPI via springdoc 3.3.1: `/v3/api-docs`, `/swagger-ui.html`, bearer scheme `guest`.
  - WebSocket: `{"type":"auth","token":...}` → `authenticated` + account updates; bad token closes with 1008.
- `frontend/src/app/trading`: `GuestSession` (token in localStorage until expiry), `authInterceptor` (adds the token to `/api/account` and `/api/orders`; 401 ends the session), `TradingStore` (session, account, orders, ticket state, ref kept until success, WebSocket sign-in, streams prices of holdings and the selected instrument via `MarketStore.watchAlso`), `TradingPanel` (Start demo, balances, holdings with live P&L, End session), `OrderTicket` (buy/sell, limit/market, price prefilled from best offer, checks quantity/price/cash/shares, loader with backdrop while sending), `OrderList` (live status, Cancel once). Market rows: symbol is a "Trade XYZ" button; selected row highlighted. `PriceStreamService` now shares one socket for prices and user updates (`share()`), with `authenticate(token)`.
- Tests: engine 39, gateway 30 (incl. 14 trading integration tests that play the engine over real Kafka/Postgres), Angular 49.
- Browser check (headless Edge, real engine + gateway): started a demo; bought 5 ARA at the ask → filled at once; limit buy at $1 → Open with $5 set aside → cancelled → $0 set aside; market sold 3 ARA → filled, holding 2 with live P/L −$0.88; reload kept the session; no console errors; both themes checked.
- Known (until milestone 8, see #43): if the gateway's database commit fails after Kafka accepted the order (rare), the engine may trade an order the gateway doesn't know; a transactional outbox would close this gap (not done). Rows that never traded show $0.00 P/L because their cost basis is the price when the guest was created.

## Built so far (milestone 7, instrument page and personalities)

- `engine-core`: `OrderBook.topLevels(side, max)` → `DepthLevel(price, quantity, orders)`.
- `contracts`: `BookDepth` (symbol, bids, asks, asOf; `LEVELS = 5`), `DepthBatch` (shard, sequence, full, books ≤ 500), `Topics.DEPTH`.
- `engine-service`: `MatchingEngine` records changed books and `drainDepth(all)`; `EngineShard` has separate schedules for prices and depth (`engine.depth.flush-interval` 500 ms, `full-refresh-interval` 60 s) and a news queue; `EnginePublishers` groups the four publishers; `KafkaDepthPublisher` (key `shard-N`); topic `depth` (10 min / 64 MB). `MarketBots`: trend memory per instrument, trend-following takers (`engine.bots.trend-share` 0.3), price impact (`price-impact-bps` 2), `applyNews(sector, move)`. `NewsDesk` (seeded, `news-interval` 60 s, `news-max-move` 0.03) → `ShardedEngine.announce` → every shard. `EngineProperties` now `(shards, bots, prices: Feed, depth: Feed)`.
- `gateway-service`: `DepthBoard` + `DepthBatchListener` (group `gateway-depth`, `latest`); WebSocket `depth` request/messages, pushed with each 100 ms flush; `CandleController` `GET /api/candles/{symbol}?minutes=` (1–1440, oldest first, public).
- `frontend/src/app/instrument`: `InstrumentPage` (route `/instrument/:symbol`, route params as inputs via `withComponentInputBinding`; header with last/change/bid/ask/volume; selects the instrument in the ticket; follows its depth; page title), `PriceChart` (Lightweight Charts 5.4 candlesticks + volume, theme colours from CSS tokens and redrawn on theme change, TradingView attribution logo kept, updates only the last candle when possible, `fitContent` on full redraws, graceful fallback without canvas), `OrderBook` (5 sells above the spread, 5 buys below, depth bars), `applyTrade` (extends/creates 1-minute candles from live ticks). `PriceStreamService.followDepth/depthMessages`. `MarketStore.rowFor` now also tracks the instrument list (fixes rows asked for before instruments loaded).
- Tests: engine 49 (incl. `PersonalitiesTest`: news moves only its sector, trend followers raise autocorrelation of price moves, impact, news desk), gateway 32 (depth over WebSocket, candles endpoint), Angular 61.
- Browser check (headless Edge, real engine + gateway, ~2.5 min of trading): opened the busiest instrument (TASAA) from the table → chart with 8 one-minute candles + volume, order book with 3 levels per side (makers quote 3) and spread, ticket preselected after starting a demo; breadcrumb back works; both themes; no console errors. Engine log showed news ("Technology +1.8%", "Telecom −2.3%"). Fixed during the check: chart didn't fill its width (now `fitContent`), ticket quantity box overflowed the panel (grid `minmax(0, 1fr)`).
- Bundle: initial 315 kB raw / 86 kB transferred; instrument page chunk 181 kB / 51 kB (mostly the chart library, loaded only on that page).

## Built so far (milestone 8, quality)

- Backend: JaCoCo `check` in the parent POM (`coverage.minimum` 0.80, line ratio per module, runs in `verify`); `jacoco.skip` in `engine-benchmarks`. New `OrderMessagesTest` (contracts 69% → 98.7%). Coverage now: contracts 98.7%, engine-core 100%, engine-service 93.0%, gateway 87.0%.
- Fixed, found by the e2e tests:
  - Gateway race: the order was sent to Kafka inside the database transaction, so the engine's ACCEPTED event could arrive before the commit, find no order and be skipped; the limit order stayed PENDING with its cash set aside. `TradingService.place` now commits, then sends; on a failed send `undo` frees the reservation and deletes the order (`OrderRepository.delete`). New integration test `anEngineThatAnswersAtOnceFindsTheOrderAlreadyStored` (an engine thread that answers the instant the command arrives).
  - Browser: a market order filled over the WebSocket before the POST reply came back, and the reply put it back to "Sending". `TradingStore.placeOrder` keeps the version it already has. New unit test.
- Fixed, found by axe/Lighthouse: header logo link `aria-label` didn't match its visible text (removed); the chart was `role="img"` but the chart library puts its attribution link inside (now a visually hidden description); chart `ResizeObserver` loop error (canvas box now absolutely placed); instrument page layout shift on narrow screens (CLS 0.185 → 0.001: reserved space for name/sector, fixed figure columns under 700 px). Added `frontend/public/robots.txt`.
- `frontend/playwright.config.ts` (local: installed Edge, reuses a dev server on 4200; CI: Playwright Chromium, retries 1, GitHub + HTML reporters, traces on failure; 1 worker, since tests share one live market) and `frontend/e2e/`: `market-watch.spec.ts` (live prices + virtual scrolling, search, sort, theme survives reload), `trading.spec.ts` (serial, one guest session: start demo, market buy fills, limit buy at half price rests and cancels, axe scan signed in), `instrument.spec.ts` (open from table, chart canvas, both sides of the book, breadcrumb back), `accessibility.spec.ts` (axe WCAG 2.0/2.1 A+AA on both pages × both themes), `helpers.ts`. `npm run e2e`. Vitest only picks up `src/**/*.spec.ts`, so the e2e files stay out of it. Dev deps `@playwright/test` 1.66, `@axe-core/playwright` 4.14 (installed with `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1` locally).
- CI: new `e2e` job in `ci.yml`: Kafka/Redis/Postgres service containers (same settings as compose), builds the two service jars, starts engine then gateway (`-Xmx1g`, waits for `/actuator/health`), `ENGINE_BOT_RATE=2000`, `GATEWAY_GUESTS_PERADDRESSPERHOUR=1000`, `npx playwright install --with-deps chromium`, `npm run e2e`; uploads the Playwright report, and the service logs on failure.
- `docs/PERFORMANCE.md`: the performance report (engine, gateway, browser, Lighthouse, accessibility, tests). README links to it; status line, numbers and test instructions updated.
- Tests: backend 119 (contracts 11, engine-core 26, engine-service 49, gateway 33), Angular 62, e2e 13 (passed 3 runs in a row locally, ~20 s each).
- Measurement tools kept outside the repo (`%TEMP%\pw`): Lighthouse 13.9 via Node API with Edge, a tiny static server with gzip + `/api` and `/ws` forwarding for the production build, layout-shift and update-rate scripts.
- Known: on phones the instrument page's main column scrolls inside a short box, so the order book sits below the fold (the layout was designed for desktop). New gap from the commit-then-send order: if the gateway dies between commit and send, the order stays PENDING with its reservation until the guest expires; a transactional outbox would close this and the older gap (see Open decisions).
## Measured numbers

| What | Result | How / where |
|---|---|---|
| Order book throughput, one thread | **~8.6 million orders/s** (±0.8 M, 99.9% CI) | JMH `mixedOrderFlow`, 3 forks × 5 × 2 s; 45% limit / 45% cancel / 10% market; book ~1,000 orders, 14 price levels per side; ~1 trade per 3 orders. Owner's laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25.0.4.1, on battery), 30 Dec 2026 |
| Memory allocated per order | ~106 bytes | Same run, `-prof gc` |
| Engine service, demo mode | 5,000 orders/s held exactly; ~430 trades/s | 2 shards, default settings, real Kafka, 31 Dec 2026. A browser watching the first 100 instruments got 35 row updates in 20 s (15 of the 100 changed) |
| Engine service, stress mode | **~8.7 million orders/s, ~735,000 trades/s**, every trade published to Kafka | 4 shards, `stress` profile, real Kafka, same laptop, steady after ~30 s; ~4.6 CPU cores busy. Orders here are bot messages (a requote is 6 cancels + 6 limits), so not the same mix as the JMH figure |
| Gateway in stress mode (milestone 3, read every trade) | ~155,000 trades/s consumed (fell behind) | Kafka consumer-group lag grew to ~31 M in 60 s. Fixed in milestone 4 |
| Gateway live prices in stress mode (milestone 4) | **keeps up: ~115 batch messages/s, lag ≈ 0** while the engine made ~650,000 trades/s | Browser watching 100 rows got 19,016 row updates in 20 s (~950/s) |
| Gateway live prices in demo mode (milestone 4) | 187 row updates in 20 s for 100 watched rows, all 100 changed; heartbeats arrive | Bid/ask changes now count as updates too |
| Market watch in the browser (milestone 8) | 47 of 10,000 rows in the page (611 DOM elements); busiest rows on screen: **77 row updates/s at 60 fps**, ~10 WebSocket messages/s, ~15 KB/s | Production build, headless Edge 1600×1000, demo mode, sorted by volume, 10 s |
| Lighthouse (milestone 8) | Desktop: performance **99**, accessibility **100**, best practices 100 (both pages; LCP 0.8–0.9 s, TBT 0). Mobile: performance 87 / 83, accessibility 100 (LCP 3.6 / 4.3 s) | Lighthouse 13.9, production build with gzip, real backend; details in `docs/PERFORMANCE.md`. Dev-server runs score far lower (unminified); don't quote them |
| History writer (Postgres), stress mode | ~51,000 trades/s stored with 3 writers (~31,000/s with 1) | Same laptop, Postgres 18 in Podman, also running engine + gateway; falls behind in stress (see milestone 4 known gaps). Demo mode (~430 trades/s) keeps up with lag ≈ 0 |

Laptop numbers vary by power mode (a 1-fork run gave 9.1 M ± 3.3 M). Re-measure on the server before quoting; the engine service's lock and Kafka publishing are not included.

## Milestones (agreed order)

0. Repo skeleton, GitHub Actions CI, `docker-compose.yml` for Kafka, Redis and Postgres.
1. **Walking skeleton:** 1 instrument, 1 simple bot. Engine → Kafka → gateway → Redis → WebSocket → one live row in Angular.
2. Matching engine core: price-time order book, limit/market/cancel, partial fills, unit tests, JMH benchmark.
3. Scale to 10,000 seeded instruments; market makers and takers; adjustable rate; skewed activity.
4. Gateway: per-row WebSocket subscriptions, Redis latest prices, Postgres persistence (trades, candles), Testcontainers tests.
5. Angular market watch: CDK virtual table, SignalStore, sorting and filtering, flash on change, dark/light theme toggle.
6. Guest login (JWT), order entry (REST + OpenAPI), My orders, risk check, Positions with live P&L.
7. Instrument detail page: candlestick chart and live order book view; bot personalities (trend followers, sector news).
8. Quality: Playwright e2e, 80%+ JaCoCo, accessibility pass, Lighthouse, performance report numbers.
9. Deploy (arm64 images on GHCR, frontend on Cloudflare Pages, backend on the shared Oracle server once that's set up), README with diagram, demo GIF, resume line.

Stretch goals: amend/IOC/FOK orders.

## Quality bar (agreed)

- Unit tests, Testcontainers integration tests, end-to-end tests, 80%+ backend coverage (JaCoCo).
- OpenAPI docs, Docker/OCI images (arm64-compatible), GitHub Actions CI.
- Lazy-loaded routes and accessibility in the Angular app.
- Performance report: Lighthouse scores, rows rendered, updates per second, engine throughput (orders/second, JMH).
- README with an architecture diagram, a 2-minute demo video/GIF and measured numbers.
- A distinctive visual identity, not a generic template look.
- Resume line written only after it's built and measured, e.g. "Built a real-time Angular dashboard rendering [N] live-updating rows with virtual scrolling and [NgRx/signals]; Lighthouse performance [score]."

## Free hosting facts (checked during planning; re-check before relying on them)

- Frontend: Cloudflare Pages / Netlify / GitHub Pages.
- Backends + Kafka + Redis: one Oracle Cloud Always Free ARM server (2 CPU / 12 GB RAM since June 2026), **shared with the other 2 projects**. Keep JVM memory lean and images arm64-compatible. The shared server setup is decided in the invoice-financing workspace; don't set up cloud hosting here until asked.
- No managed Kafka on a free tier (Aiven's free Kafka is retired on 16 Jan 2027). Self-host a single-node Kafka (KRaft).
- Upstash Redis free tier (500K commands/month) is too small for live price ticks. Self-host Redis.
- Render free services sleep after 15 idle minutes (about a 1-minute wake-up), so they're bad for WebSocket demos.
- AWS: new accounts get up to $200 in credits, and the free plan closes after 6 months, so use it only for short demos.
- CI: GitHub Actions (free for public repos). Images: GitHub Container Registry.

## Local environment (checked)

- JDK 25 LTS (`JAVA_HOME` = `C:\Users\615046875\.jdks\ms-25.0.4.1`, not on PATH), Maven 3.9.16, Node 24.21, npm 11.19.
- Angular CLI is not installed globally (use `npx`).
- Podman at `%LOCALAPPDATA%\Programs\Podman` (not on PATH), WSL2 machine `podman-machine-default`.
- The laptop sits behind Zscaler, so network CLI tools may need the CA bundle. Maven: `MAVEN_OPTS` pointing at a truststore copy with the Zscaler root (`%TEMP%\cacerts-zscaler`). npm: `NODE_EXTRA_CA_CERTS`. A first `npm install` can drop with ECONNRESET; a retry worked.
- npm 11 blocks package install scripts by default (esbuild, lmdb, @parcel/watcher, msgpackr-extract are listed). Build and tests work without them, so they are left unapproved.
- **Podman has no compose provider** (`podman compose` needs `docker-compose` or `podman-compose`; neither installed, no Python). Use `scripts/dev-up.ps1` instead (#28, #31).
- Testcontainers works with Podman on this laptop (it finds Podman's Docker-compatible pipe `npipe:////./pipe/docker_engine`); the Podman machine must be running for `mvnw verify`.
- Git: global identity is the BT work account. The owner set up `includeIf "gitdir/i:C:/Personal/"` → `C:/Personal/.gitconfig-personal` (personal name/email, GitHub username `arfath-abbas`), covering all three portfolio repos. Agent never changes git config.

## Open decisions

The original list (big table, live updates, state, order types, bots, login, Postgres, charts/table, e2e tool, visual style, milestones) is all decided (#10–#26).

Left for later design steps:

- Milestone 9 (deploy): image build/push to GHCR (arm64), frontend hosting on Cloudflare Pages and its `/api` + `/ws` routing to the server, JVM heap limits, secrets (`GATEWAY_JWT_SECRET`), demo bot rate on the shared server. To ask the owner.
- If the history writer must keep up with stress mode: COPY instead of INSERT, more `trades` partitions, time-partitioned tables. Only if needed; the demo rate is fine.
- Possible engine speed-ups, only if measurements call for them: primitive-key maps instead of `HashMap<Long, …>`/`TreeMap<Long, …>` (boxing), reusing order objects.
- Transactional outbox for order commands, if the rare gaps ever matter: gateway dies between commit and Kafka send (order stuck PENDING), or a send that timed out but was delivered (engine trades an order the gateway deleted). Since milestone 8 the order is committed before it is sent (#43).
