/** Something that can be traded, as returned by GET /api/instruments. */
export interface Instrument {
  symbol: string;
  name: string;
  sector: string;
  startPriceCents: number;
}

/**
 * Latest market data for one instrument, as sent on the price WebSocket. Counts are since the
 * engine run started; a best price of 0 means nobody is offering on that side.
 */
export interface PriceRow {
  symbol: string;
  lastPriceCents: number;
  lastQuantity: number;
  volume: number;
  tradeCount: number;
  bestBidCents: number;
  bestAskCents: number;
  /** ISO-8601 time the engine took this snapshot. */
  asOf: string;
}

/**
 * GET /api/prices/summary: the latest prices of every instrument as parallel arrays, in the same
 * order as GET /api/instruments. 0 means not known yet.
 */
export interface PriceSummary {
  lastPriceCents: number[];
  bestBidCents: number[];
  bestAskCents: number[];
  volume: number[];
}

/** Browser to server: replaces the whole list of watched symbols. */
export interface SubscribeMessage {
  type: 'subscribe';
  symbols: string[];
}

/** Server to browser: current rows right after a subscribe, then batches of changed rows. */
export interface PricesMessage {
  type: 'snapshot' | 'updates';
  prices: PriceRow[];
}

/** Server to browser every few seconds, so a quiet connection can be told apart from a dead one. */
export interface HeartbeatMessage {
  type: 'heartbeat';
}

export type ServerMessage = PricesMessage | HeartbeatMessage;

/** One price in the order book: everything waiting at it. */
export interface BookLevel {
  priceCents: number;
  quantity: number;
  orders: number;
}

/** Top of one order book: best 5 prices each side (bids highest first, asks lowest first). */
export interface BookDepth {
  symbol: string;
  bids: BookLevel[];
  asks: BookLevel[];
  asOf: string;
}

/** Server to browser: the followed order book (depth is null until the engine has sent it). */
export interface DepthMessage {
  type: 'depth';
  symbol: string;
  depth: BookDepth | null;
}

/** GET /api/candles/{symbol}: one candle per minute that had trades; time = minute start in epoch seconds. */
export interface Candle {
  time: number;
  openCents: number;
  highCents: number;
  lowCents: number;
  closeCents: number;
  volume: number;
}

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting';

/** Which way the last price moved on its latest change; drives the cell flash. */
export type Tick = 'up' | 'down' | null;

/** What one market watch row shows. Held in its own signal, so a change redraws only that row. */
export interface RowState {
  lastPriceCents: number;
  bestBidCents: number;
  bestAskCents: number;
  volume: number;
  tick: Tick;
  /** Goes up by one on every live last-price change, so the flash animation can restart. */
  version: number;
}

export type SortKey = 'symbol' | 'name' | 'sector' | 'bid' | 'ask' | 'last' | 'change' | 'volume';
export type SortDirection = 'asc' | 'desc';

/** Columns whose order changes as prices move; sorting by them is refreshed every few seconds. */
export const LIVE_SORT_KEYS: readonly SortKey[] = ['bid', 'ask', 'last', 'change', 'volume'];
