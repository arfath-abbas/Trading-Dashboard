# Performance report

All numbers were measured on the owner's laptop (AMD Ryzen AI 9 HX PRO 375, JDK 25.0.4.1, Windows 11, Kafka/Redis/Postgres in Podman), 30–31 Dec 2026, unless a row says otherwise. Laptop results vary with the power mode; they will be re-measured on the shared server after deployment (milestone 9).

## Engine

| What | Result | How |
|---|---|---|
| Order book, one thread | **~8.6 million orders/s** (±0.8 M, 99.9% CI), ~106 bytes allocated per order | JMH `OrderBookBenchmark.mixedOrderFlow`, 3 forks × 5 × 2 s, `-prof gc`. Mix: 45% limit, 45% cancel, 10% market; book held at ~1,000 orders, ~1 trade per 3 orders |
| Whole engine, stress mode | **~8.7 million orders/s, ~735,000 trades/s**, every trade published to Kafka | `--spring.profiles.active=stress`: 4 shards, bots unthrottled; steady after ~30 s; ~4.6 CPU cores busy |
| Whole engine, demo mode | 5,000 orders/s held exactly, ~430 trades/s | Default settings (2 shards) |

Run them yourself from `backend/`:

```sh
./mvnw package -DskipTests
java -jar engine-benchmarks/target/benchmarks.jar -f 3 -prof gc
java -jar engine-service/target/engine-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=stress   # logs orders/s every 10 s
```

## Gateway

| What | Result | How |
|---|---|---|
| Live prices in stress mode | **keeps up (Kafka lag ≈ 0)** while the engine makes ~650,000 trades/s; ~115 price-batch messages/s | Conflated `prices` topic (#34). Before that change the gateway read every trade and fell behind at ~155,000 trades/s |
| Browser feed in stress mode | ~950 row updates/s for 100 watched rows | One WebSocket, 100 ms batches, latest price per changed row only |
| Trade history writer (Postgres) | ~51,000 trades/s stored with 3 writers (~31,000/s with 1) | Batch insert + candle upsert in one SQL statement per batch. Keeps up in demo mode; falls behind in stress mode (by design, see PROJECT_CONTEXT.md) |

## Browser (market watch)

Production build served with gzip, real engine + gateway in demo mode, headless Edge at 1600 × 1000.

| What | Result |
|---|---|
| Rows in the table | 10,000 |
| Rows actually in the page | **47** (virtual scrolling); 611 DOM elements in total |
| Live updates, busiest rows on screen (sorted by volume) | **77 row updates/s** in ~10 WebSocket messages/s, ~15 KB/s |
| Frame rate during those updates | **60 fps** (measured with `requestAnimationFrame` over 10 s) |
| Live updates, quiet rows on screen (A–Z) | ~2 row updates/s (activity is skewed on purpose, #16) |
| JavaScript and CSS on first load | 315 kB raw / **86 kB transferred** |
| Instrument page chunk (chart library, loaded only there) | 181 kB raw / 51 kB transferred |

Updates are applied once per animation frame and only the changed row's signal fires (#12, #20), so the update rate doesn't cost frames.

## Lighthouse

Lighthouse 13.9 (headless Edge), production build served with gzip and long-lived caching for hashed files (as Cloudflare Pages will do), real backend.

| Page | Device | Performance | Accessibility | Best practices | SEO | LCP | TBT | CLS |
|---|---|---|---|---|---|---|---|---|
| Market watch | Desktop | **99** | **100** | 100 | 91 → 100* | 0.8 s | 0 ms | 0.006 |
| Instrument page | Desktop | **99** | **100** | 100 | 91 → 100* | 0.9 s | 0 ms | 0.027 |
| Market watch | Mobile (simulated slow 4G, 4× CPU) | 87 | 100 | 100 | 91 → 100* | 3.6 s | 200 ms | 0 |
| Instrument page | Mobile (simulated slow 4G, 4× CPU) | 83 | 100 | 100 | 91 → 100* | 4.3 s | 190 ms | 0.001 |

\* The SEO points were lost only to a missing `robots.txt` (the server answered with the app's HTML); `robots.txt` was added after the run.

Fixed because of these runs:

- The chart's resize observer could loop (the canvas resized the box it was watching), which logged an error and cost a best-practices point. The canvas now sits in a fixed box.
- On narrow screens the instrument page jumped when the name and prices arrived (CLS 0.185). Space for them is now reserved, and the price figures sit in fixed columns (CLS 0.001).

Mobile LCP is mostly the 10,000-instrument list (~126 KB gzipped) plus the price summary, needed before the table can show and sort every row. A smaller first payload is possible if it ever matters.

Measured against the Angular dev server instead, the scores are much lower (desktop 81–86, mobile 55–70) because that build is not minified. Quote only the production numbers.

## Accessibility

- Automated: axe-core (WCAG 2.0/2.1 A and AA rules) runs in the Playwright end-to-end tests on both pages in both themes, signed out and signed in. No violations.
- Fixed in this pass: the header logo link's name didn't match its visible text, and the chart was marked as an image although the chart library puts a link inside it.
- Earlier, by hand: text contrast at least 4.5:1 in both themes (lowest: dark 5.8:1, light 4.6:1); up/down shown with arrows and signs as well as colour; keyboard focus outlines; ARIA table roles, `aria-sort` and `aria-live` counts in the market watch; flashing turned off with `prefers-reduced-motion`.

## Tests and coverage

| Suite | Tests | Notes |
|---|---|---|
| Backend (JUnit 5, Testcontainers with real Kafka, Redis and Postgres) | 119 | `mvnw verify` fails if any module is below **80% line coverage** (JaCoCo). Line coverage: contracts 98.7%, engine-core 100%, engine-service 93.0%, gateway 87.0% |
| Angular unit tests (Vitest) | 62 | |
| End-to-end (Playwright + axe-core, full real stack) | 13 | Market watch, search, sort, theme, demo trading (market fill, limit + cancel), instrument page, accessibility. Run in GitHub Actions on every push |
