-- Guest traders (#17, #18). Cash is in cents. "Reserved" money and shares are set aside for open
-- orders (the pre-trade risk check, #38), so a guest can never spend the same money twice.
CREATE TABLE accounts (
    id                   uuid        PRIMARY KEY,
    created_at           timestamptz NOT NULL,
    expires_at           timestamptz NOT NULL,
    cash_cents           bigint      NOT NULL,
    reserved_cash_cents  bigint      NOT NULL DEFAULT 0,
    CONSTRAINT cash_not_negative CHECK (cash_cents >= 0),
    CONSTRAINT reserved_cash_within_cash CHECK (reserved_cash_cents >= 0 AND reserved_cash_cents <= cash_cents)
);

CREATE INDEX accounts_expires_at ON accounts (expires_at);

-- Shares held. cost_cents is what the shares still held cost in total, for average cost and P&L.
CREATE TABLE positions (
    account_id         uuid       NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    symbol             varchar(8) NOT NULL,
    quantity           bigint     NOT NULL,
    reserved_quantity  bigint     NOT NULL DEFAULT 0,
    cost_cents         bigint     NOT NULL,
    PRIMARY KEY (account_id, symbol),
    CONSTRAINT quantity_not_negative CHECK (quantity >= 0),
    CONSTRAINT reserved_within_quantity CHECK (reserved_quantity >= 0 AND reserved_quantity <= quantity)
);

-- Users' orders. ref is chosen by the browser, so sending the same order twice creates it once.
-- status: PENDING (sent, engine hasn't confirmed) -> OPEN -> FILLED | CANCELLED, or REJECTED.
CREATE TABLE orders (
    ref                  uuid        PRIMARY KEY,
    account_id           uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    symbol               varchar(8)  NOT NULL,
    side                 varchar(4)  NOT NULL CHECK (side IN ('BUY', 'SELL')),
    type                 varchar(6)  NOT NULL CHECK (type IN ('LIMIT', 'MARKET')),
    price_cents          bigint      NOT NULL CHECK (price_cents > 0),
    quantity             bigint      NOT NULL CHECK (quantity > 0),
    filled_quantity      bigint      NOT NULL DEFAULT 0,
    filled_cost_cents    bigint      NOT NULL DEFAULT 0,
    reserved_cash_cents  bigint      NOT NULL DEFAULT 0,
    status               varchar(9)  NOT NULL,
    reason               text,
    run_id               bigint,
    created_at           timestamptz NOT NULL,
    updated_at           timestamptz NOT NULL
);

CREATE INDEX orders_account_created ON orders (account_id, created_at DESC);
CREATE INDEX orders_open ON orders (status) WHERE status IN ('PENDING', 'OPEN');

-- Each fill once: Kafka can deliver a fill twice; the second is ignored.
CREATE TABLE fills (
    order_ref    uuid        NOT NULL REFERENCES orders (ref) ON DELETE CASCADE,
    run_id       bigint      NOT NULL,
    trade_id     bigint      NOT NULL,
    price_cents  bigint      NOT NULL,
    quantity     bigint      NOT NULL,
    filled_at    timestamptz NOT NULL,
    PRIMARY KEY (order_ref, run_id, trade_id)
);
