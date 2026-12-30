-- Every trade the engine made, kept for a limited window (gateway.history.trades-retention).
-- (symbol, run_id, trade_id) is unique even across engine restarts, so a trade Kafka delivers
-- twice is stored once.
CREATE TABLE trades (
    symbol       varchar(8)  NOT NULL,
    run_id       bigint      NOT NULL,
    trade_id     bigint      NOT NULL,
    price_cents  bigint      NOT NULL CHECK (price_cents > 0),
    quantity     bigint      NOT NULL CHECK (quantity > 0),
    executed_at  timestamptz NOT NULL,
    PRIMARY KEY (symbol, run_id, trade_id)
);

-- For deleting old trades
CREATE INDEX trades_executed_at ON trades (executed_at);

-- One-minute candles (open, high, low, close, volume) per instrument, for charts (milestone 7).
CREATE TABLE candles_1m (
    symbol       varchar(8)  NOT NULL,
    minute       timestamptz NOT NULL,
    open_cents   bigint      NOT NULL,
    high_cents   bigint      NOT NULL,
    low_cents    bigint      NOT NULL,
    close_cents  bigint      NOT NULL,
    volume       bigint      NOT NULL,
    trade_count  integer     NOT NULL,
    PRIMARY KEY (symbol, minute)
);

-- For deleting old candles
CREATE INDEX candles_1m_minute ON candles_1m (minute);
