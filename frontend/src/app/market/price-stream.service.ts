import { inject, Injectable } from '@angular/core';
import { Observable, Subject, defer, filter, repeat, retry, share, timeout, timer } from 'rxjs';
import { webSocket, WebSocketSubject } from 'rxjs/webSocket';
import { GATEWAY_ORIGIN, webSocketUrl } from '../backend';
import { UserMessage } from '../trading/trading.models';
import { DepthMessage, PricesMessage, ServerMessage, SubscribeMessage } from './market.models';

/** Waits 1 s, 2 s, 4 s ... up to 30 s between reconnect attempts. */
export function reconnectDelayMs(attempt: number): number {
  return Math.min(1000 * 2 ** (attempt - 1), 30_000);
}

/** The server sends a heartbeat every 15 s; three missed in a row means the connection is dead. */
export const SILENCE_LIMIT_MS = 45_000;

/** Connection events, so the screen can say whether prices are live. */
export type StreamEvent = { kind: 'open' } | { kind: 'closed' };

interface AuthMessage {
  type: 'auth';
  token: string;
}

interface DepthRequest {
  type: 'depth';
  symbol: string | null;
}

type Incoming = ServerMessage | UserMessage | DepthMessage;
type Outgoing = SubscribeMessage | AuthMessage | DepthRequest;

/**
 * The one WebSocket to the gateway: /ws/prices on the gateway's site in production (#44), or on this
 * page's site in development, where the dev server forwards it.
 *
 * {@link watch} says which symbols the browser shows right now, and {@link authenticate} which
 * guest is signed in; both are sent on every change and again after each reconnect. Price
 * messages ({@link connect}) and the user's own updates ({@link userMessages}) share the
 * connection. Reconnects by itself with growing delays, and treats {@link SILENCE_LIMIT_MS}
 * without any message (not even a heartbeat) as a dropped connection.
 */
@Injectable({ providedIn: 'root' })
export class PriceStreamService {
  private readonly gatewayOrigin = inject(GATEWAY_ORIGIN);
  private readonly events = new Subject<StreamEvent>();
  private socket: WebSocketSubject<Outgoing | Incoming> | null = null;
  private open = false;
  private symbols: string[] = [];
  private token: string | null = null;
  private depthSymbol: string | null = null;

  /** Open/closed events for the current connection. */
  readonly connectionEvents: Observable<StreamEvent> = this.events.asObservable();

  private readonly messages: Observable<Incoming> = defer(() => {
    const socket: WebSocketSubject<Outgoing | Incoming> = webSocket({
      url: this.url(),
      openObserver: {
        next: () => {
          this.open = true;
          this.events.next({ kind: 'open' });
          socket.next({ type: 'subscribe', symbols: this.symbols });
          if (this.token) {
            socket.next({ type: 'auth', token: this.token });
          }
          if (this.depthSymbol) {
            socket.next({ type: 'depth', symbol: this.depthSymbol });
          }
        },
      },
      closeObserver: {
        next: () => {
          this.open = false;
          this.events.next({ kind: 'closed' });
        },
      },
    });
    this.socket = socket;
    return (socket as Observable<Incoming>).pipe(
      // No message at all for too long: give up on this connection (retry opens a new one)
      timeout({ each: SILENCE_LIMIT_MS }),
    );
  }).pipe(
    // Connection failed, dropped or went silent: try again with growing delays
    retry({ delay: (_error, attempt) => timer(reconnectDelayMs(attempt)), resetOnSuccess: true }),
    // Server closed the connection cleanly (e.g. a restart): reconnect too
    repeat({ delay: () => timer(reconnectDelayMs(1)) }),
    filter((message) => message.type !== 'heartbeat'),
    share(),
  );

  /** Replaces the watched symbols. Sent now if connected, otherwise as soon as the connection opens. */
  watch(symbols: string[]): void {
    this.symbols = symbols;
    if (this.socket && this.open) {
      this.socket.next({ type: 'subscribe', symbols });
    }
  }

  /** Signs the connection in as this guest (or forgets the guest, with null). */
  authenticate(token: string | null): void {
    const changed = token !== this.token;
    this.token = token;
    if (changed && this.socket && this.open) {
      if (token) {
        this.socket.next({ type: 'auth', token });
      } else {
        // The server has no "sign out" message; reconnecting drops the old guest
        this.socket.complete();
      }
    }
  }

  /** Follows one instrument's order book (null stops). Re-sent after each reconnect. */
  followDepth(symbol: string | null): void {
    this.depthSymbol = symbol;
    if (this.socket && this.open) {
      this.socket.next({ type: 'depth', symbol });
    }
  }

  /** Snapshots of the followed order book: one straight away, then on every change. */
  depthMessages(): Observable<DepthMessage> {
    return this.messages.pipe(filter((m): m is DepthMessage => m.type === 'depth'));
  }

  /** Price messages, while subscribed. Opens the connection if needed. */
  connect(): Observable<PricesMessage> {
    return this.messages.pipe(
      filter((m): m is PricesMessage => m.type === 'snapshot' || m.type === 'updates'),
    );
  }

  /** The signed-in guest's own updates. Opens the connection if needed. */
  userMessages(): Observable<UserMessage> {
    return this.messages.pipe(filter((m): m is UserMessage => m.type === 'account' || m.type === 'authenticated'));
  }

  private url(): string {
    return webSocketUrl(this.gatewayOrigin, '/ws/prices', location);
  }
}
