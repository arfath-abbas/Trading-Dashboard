import { Observable, Subject } from 'rxjs';
import { UserMessage } from '../trading/trading.models';
import { DepthMessage, Instrument, PriceRow, PricesMessage } from './market.models';
import { StreamEvent } from './price-stream.service';

/** Stand-in for PriceStreamService in tests: lets a test push messages and connection events. */
export class FakePriceStream {
  readonly messages = new Subject<PricesMessage>();
  readonly events = new Subject<StreamEvent>();
  readonly connectionEvents: Observable<StreamEvent> = this.events.asObservable();
  readonly watched: string[][] = [];
  connected = false;

  readonly user = new Subject<UserMessage>();
  token: string | null = null;

  connect(): Observable<PricesMessage> {
    this.connected = true;
    return this.messages.asObservable();
  }

  userMessages(): Observable<UserMessage> {
    return this.user.asObservable();
  }

  watch(symbols: string[]): void {
    this.watched.push(symbols);
  }

  authenticate(token: string | null): void {
    this.token = token;
  }

  readonly depth = new Subject<DepthMessage>();
  followed: (string | null)[] = [];

  followDepth(symbol: string | null): void {
    this.followed.push(symbol);
  }

  depthMessages(): Observable<DepthMessage> {
    return this.depth.asObservable();
  }
}

/** Runs frame callbacks only when the test says so. */
export class ManualFrames {
  private callbacks: (() => void)[] = [];
  readonly schedule = (callback: () => void): void => {
    this.callbacks.push(callback);
  };

  get pending(): number {
    return this.callbacks.length;
  }

  run(): void {
    const callbacks = this.callbacks;
    this.callbacks = [];
    callbacks.forEach((callback) => callback());
  }
}

export const NOVA: Instrument = { symbol: 'NOVA', name: 'Nova Robotics plc', sector: 'Technology', startPriceCents: 10_000 };
export const ZETA: Instrument = { symbol: 'ZETA', name: 'Zeta Energy Group', sector: 'Energy', startPriceCents: 500 };
export const ARCO: Instrument = { symbol: 'ARCO', name: 'Arco Foods Inc', sector: 'Consumer', startPriceCents: 2_000 };

export function priceRow(symbol: string, lastPriceCents: number, extra: Partial<PriceRow> = {}): PriceRow {
  return {
    symbol,
    lastPriceCents,
    lastQuantity: 1,
    volume: 100,
    tradeCount: 1,
    bestBidCents: lastPriceCents - 1,
    bestAskCents: lastPriceCents + 1,
    asOf: '2026-12-30T10:00:00Z',
    ...extra,
  };
}
