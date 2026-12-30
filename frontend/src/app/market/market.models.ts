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

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting';

/** One row of the market watch table. Price is null until the first price batch arrives. */
export interface MarketRow extends Instrument {
  price: PriceRow | null;
}
