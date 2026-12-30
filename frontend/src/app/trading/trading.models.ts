/** POST /api/session */
export interface SessionView {
  token: string;
  accountId: string;
  expiresAt: string;
}

/** Shares of one instrument; costCents is what the shares held cost in total. */
export interface PositionView {
  symbol: string;
  quantity: number;
  reservedQuantity: number;
  costCents: number;
}

/** GET /api/account. Available cash = cash − reserved (set aside for open buy orders). */
export interface AccountView {
  accountId: string;
  expiresAt: string;
  cashCents: number;
  reservedCashCents: number;
  positions: PositionView[];
}

export type OrderSide = 'BUY' | 'SELL';
export type OrderType = 'LIMIT' | 'MARKET';
export type OrderStatus = 'PENDING' | 'OPEN' | 'FILLED' | 'CANCELLED' | 'REJECTED';

export interface OrderView {
  orderRef: string;
  symbol: string;
  side: OrderSide;
  type: OrderType;
  /** Limit price, or a market order's protection price. */
  priceCents: number;
  quantity: number;
  filledQuantity: number;
  averageFillPriceCents: number;
  status: OrderStatus;
  reason: string | null;
  createdAt: string;
  updatedAt: string;
}

/** POST /api/orders. orderRef is chosen here, so re-sending the same order never places it twice. */
export interface PlaceOrderRequest {
  orderRef: string;
  symbol: string;
  side: OrderSide;
  type: OrderType;
  priceCents?: number;
  quantity: number;
}

/** Server to browser on the WebSocket after an auth message. */
export interface AuthenticatedMessage {
  type: 'authenticated';
  accountId: string;
}

/** Server to browser whenever the user's balances or orders change. */
export interface AccountMessage {
  type: 'account';
  account: AccountView;
  orders: OrderView[];
}

export type UserMessage = AuthenticatedMessage | AccountMessage;

/** Error body from the API (RFC 9457 problem details). */
export interface Problem {
  title?: string;
  detail?: string;
}

export function isOpen(order: OrderView): boolean {
  return order.status === 'PENDING' || order.status === 'OPEN';
}
