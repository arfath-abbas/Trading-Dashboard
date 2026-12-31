import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, DestroyRef, effect, inject } from '@angular/core';
import { patchState, signalStore, withComputed, withHooks, withMethods, withProps, withState } from '@ngrx/signals';
import { finalize } from 'rxjs';
import { MarketStore } from '../market/market.store';
import { PriceStreamService } from '../market/price-stream.service';
import { GuestSession } from './guest-session';
import {
  AccountView,
  isOpen,
  OrderSide,
  OrderType,
  OrderView,
  PlaceOrderRequest,
  Problem,
  SessionView,
  UserMessage,
} from './trading.models';

export interface OrderForm {
  symbol: string;
  side: OrderSide;
  type: OrderType;
  /** Limit price in cents; ignored for market orders. */
  priceCents: number | null;
  quantity: number;
}

interface TradingState {
  account: AccountView | null;
  orders: OrderView[];
  /** Selected instrument for the order ticket. */
  selected: string | null;
  startingSession: boolean;
  submitting: boolean;
  /** Orders being cancelled, so their Cancel button can't be pressed twice. */
  cancelling: string[];
  ticketError: string | null;
  notice: string | null;
  /** Ref for the next order. Kept after a failed attempt, so retrying can't place it twice. */
  nextOrderRef: string;
}

function newRef(): string {
  return crypto.randomUUID();
}

/** The readable message from an API error. */
export function problemMessage(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse) {
    const problem = error.error as Problem | null;
    if (problem?.detail) {
      return problem.detail;
    }
    if (error.status === 0) {
      return 'The server could not be reached. Please try again.';
    }
  }
  return fallback;
}

/**
 * The guest's trading (#17, #18): demo session, balances, holdings, orders and the order ticket.
 *
 * Balances and orders come from the REST API once, then from the WebSocket whenever they change
 * (fills arrive there). Live prices for the holdings and the selected instrument are streamed even
 * when those rows are scrolled out of view, so profit/loss stays live.
 */
export const TradingStore = signalStore(
  { providedIn: 'root' },
  withState<TradingState>({
    account: null,
    orders: [],
    selected: null,
    startingSession: false,
    submitting: false,
    cancelling: [],
    ticketError: null,
    notice: null,
    nextOrderRef: newRef(),
  }),
  withProps(() => ({
    _http: inject(HttpClient),
    _session: inject(GuestSession),
    _stream: inject(PriceStreamService),
    _market: inject(MarketStore),
  })),
  withComputed((store) => ({
    signedIn: computed(() => store._session.session() !== null),
    availableCashCents: computed(() => {
      const account = store.account();
      return account ? account.cashCents - account.reservedCashCents : 0;
    }),
    openOrders: computed(() => store.orders().filter(isOpen)),
    /** Holdings and the selected instrument, for live prices outside the visible rows. */
    watchedSymbols: computed(() => {
      const held = store.account()?.positions.map((p) => p.symbol) ?? [];
      const selected = store.selected();
      return selected ? [selected, ...held] : held;
    }),
  })),
  withMethods((store) => {
    const loadAccount = (): void => {
      store._http.get<AccountView>('/api/account').subscribe({
        next: (account) => patchState(store, { account }),
        error: () => undefined, // a 401 ends the session in the interceptor
      });
      store._http.get<OrderView[]>('/api/orders').subscribe({
        next: (orders) => patchState(store, { orders }),
        error: () => undefined,
      });
    };

    return {
      loadAccount,

      applyUserMessage(message: UserMessage): void {
        if (message.type === 'account') {
          patchState(store, { account: message.account, orders: message.orders });
        }
      },

      /** Creates a guest account. The button is disabled while this runs, so it can't be pressed twice. */
      startDemo(): void {
        if (store.startingSession()) {
          return;
        }
        patchState(store, { startingSession: true, notice: null });
        store._http
          .post<SessionView>('/api/session', {})
          .pipe(finalize(() => patchState(store, { startingSession: false })))
          .subscribe({
            next: (created) => store._session.set(created),
            error: (error: unknown) =>
              patchState(store, { notice: problemMessage(error, 'Could not start a demo session. Please try again.') }),
          });
      },

      endSession(notice: string | null = null): void {
        store._session.clear();
        patchState(store, { account: null, orders: [], notice });
      },

      select(symbol: string): void {
        patchState(store, { selected: symbol, ticketError: null });
      },

      clearTicketError(): void {
        patchState(store, { ticketError: null });
      },

      /**
       * Sends an order. While it is in flight the ticket is locked (no double submit); the order
       * ref is only replaced after success, so a retry after a network error reuses it and the
       * server returns the same order instead of placing a second one.
       */
      placeOrder(form: OrderForm): void {
        if (store.submitting()) {
          return;
        }
        const request: PlaceOrderRequest = {
          orderRef: store.nextOrderRef(),
          symbol: form.symbol,
          side: form.side,
          type: form.type,
          quantity: form.quantity,
          ...(form.type === 'LIMIT' && form.priceCents !== null ? { priceCents: form.priceCents } : {}),
        };
        patchState(store, { submitting: true, ticketError: null });
        store._http
          .post<OrderView>('/api/orders', request)
          .pipe(finalize(() => patchState(store, { submitting: false })))
          .subscribe({
            next: (order) => {
              // The live feed can report the order (even filled) before this reply arrives; that
              // version is newer than the 202 reply, so keep it rather than going back to "Sending"
              const known = store.orders().some((o) => o.orderRef === order.orderRef);
              patchState(store, {
                orders: known ? store.orders() : [order, ...store.orders()],
                nextOrderRef: newRef(),
              });
            },
            error: (error: unknown) =>
              patchState(store, { ticketError: problemMessage(error, 'The order could not be placed.') }),
          });
      },

      cancel(orderRef: string): void {
        if (store.cancelling().includes(orderRef)) {
          return;
        }
        patchState(store, { cancelling: [...store.cancelling(), orderRef] });
        store._http
          .delete<OrderView>(`/api/orders/${orderRef}`)
          .pipe(finalize(() => patchState(store, { cancelling: store.cancelling().filter((r) => r !== orderRef) })))
          .subscribe({
            error: (error: unknown) =>
              patchState(store, { notice: problemMessage(error, 'The order could not be cancelled.') }),
          });
      },
    };
  }),
  withHooks({
    onInit(store, destroyRef = inject(DestroyRef)) {
      const subscription = store._stream.userMessages().subscribe((message) => store.applyUserMessage(message));
      destroyRef.onDestroy(() => subscription.unsubscribe());

      // Sign the WebSocket in or out as the session changes, and load the account on sign-in
      effect(() => {
        const token = store._session.session()?.token ?? null;
        store._stream.authenticate(token);
        if (token) {
          store.loadAccount();
        }
      });

      // A session that ends on its own (expired, rejected token) clears the panel
      effect(() => {
        if (!store._session.session() && store.account()) {
          store.endSession('Your demo session has ended. Start a new one to keep trading.');
        }
      });

      effect(() => store._market.watchAlso(store.watchedSymbols()));
    },
  }),
);
