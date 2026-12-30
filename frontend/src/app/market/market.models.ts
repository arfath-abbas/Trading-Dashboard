/** Something that can be traded, as returned by GET /api/instruments. */
export interface Instrument {
  symbol: string;
  name: string;
  sector: string;
  startPriceCents: number;
}

/** Latest market data for one instrument, as sent on the price WebSocket. */
export interface PriceRow {
  symbol: string;
  lastPriceCents: number;
  lastQuantity: number;
  volume: number;
  /** ISO-8601 time of the latest trade. */
  updatedAt: string;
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

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting';

/** One row of the market watch table. Price fields are null until the instrument first trades. */
export interface MarketRow extends Instrument {
  price: PriceRow | null;
}
