import { Injectable } from '@angular/core';
import { Observable, Subject, defer, repeat, retry, timer } from 'rxjs';
import { webSocket, WebSocketSubject } from 'rxjs/webSocket';
import { PricesMessage, SubscribeMessage } from './market.models';

/** Waits 1 s, 2 s, 4 s ... up to 30 s between reconnect attempts. */
export function reconnectDelayMs(attempt: number): number {
  return Math.min(1000 * 2 ** (attempt - 1), 30_000);
}

/** Connection events, so the screen can say whether prices are live. */
export type StreamEvent = { kind: 'open' } | { kind: 'closed' };

/**
 * The live price WebSocket (/ws/prices on the same host; the dev server proxies it to the gateway).
 *
 * Reconnects by itself with growing delays, and re-sends the subscription each time it reconnects.
 */
@Injectable({ providedIn: 'root' })
export class PriceStreamService {
  private readonly events = new Subject<StreamEvent>();

  /** Open/closed events for the current connection. */
  readonly connectionEvents: Observable<StreamEvent> = this.events.asObservable();

  /** Opens the WebSocket, subscribes to the symbols and emits price messages until unsubscribed. */
  prices(symbols: string[]): Observable<PricesMessage> {
    return defer(() => {
      const socket: WebSocketSubject<SubscribeMessage | PricesMessage> = webSocket({
        url: this.url(),
        openObserver: {
          next: () => {
            this.events.next({ kind: 'open' });
            socket.next({ type: 'subscribe', symbols });
          },
        },
        closeObserver: { next: () => this.events.next({ kind: 'closed' }) },
      });
      return socket as Observable<PricesMessage>;
    }).pipe(
      // Connection failed or dropped: try again with growing delays
      retry({ delay: (_error, attempt) => timer(reconnectDelayMs(attempt)), resetOnSuccess: true }),
      // Server closed the connection cleanly (e.g. a restart): reconnect too
      repeat({ delay: () => timer(reconnectDelayMs(1)) }),
    );
  }

  private url(): string {
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
    return `${scheme}://${location.host}/ws/prices`;
  }
}
