import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FRAME_SCHEDULER } from '../market/market.store';
import { PriceStreamService } from '../market/price-stream.service';
import { FakePriceStream, ManualFrames } from '../market/testing';
import { authInterceptor } from './auth.interceptor';
import { GuestSession, SESSION_STORAGE_KEY } from './guest-session';
import { AccountView, OrderView, SessionView } from './trading.models';
import { problemMessage, TradingStore } from './trading.store';

const SESSION: SessionView = { token: 'tok-1', accountId: 'acc-1', expiresAt: '2099-01-01T00:00:00Z' };

const ACCOUNT: AccountView = {
  accountId: 'acc-1',
  expiresAt: SESSION.expiresAt,
  cashCents: 10_000_000,
  reservedCashCents: 0,
  positions: [{ symbol: 'NOVA', quantity: 100, reservedQuantity: 0, costCents: 1_000_000 }],
};

function order(ref: string, status: OrderView['status'] = 'PENDING'): OrderView {
  return {
    orderRef: ref,
    symbol: 'NOVA',
    side: 'BUY',
    type: 'LIMIT',
    priceCents: 10_000,
    quantity: 5,
    filledQuantity: 0,
    averageFillPriceCents: 0,
    status,
    reason: null,
    createdAt: '2026-12-31T10:00:00Z',
    updatedAt: '2026-12-31T10:00:00Z',
  };
}

describe('TradingStore', () => {
  let http: HttpTestingController;
  let stream: FakePriceStream;
  let store: InstanceType<typeof TradingStore>;

  function setUp(): void {
    stream = new FakePriceStream();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: PriceStreamService, useValue: stream },
        { provide: FRAME_SCHEDULER, useValue: new ManualFrames().schedule },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(TradingStore);
    TestBed.tick();
  }

  function signIn(): void {
    store.startDemo();
    http.expectOne('/api/session').flush(SESSION);
    TestBed.tick();
    http.expectOne('/api/account').flush(ACCOUNT);
    http.expectOne('/api/orders').flush([]);
  }

  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => http.verify());

  it('starts a demo session, signs the WebSocket in and loads the account with the token', () => {
    setUp();
    expect(store.signedIn()).toBe(false);

    store.startDemo();
    expect(store.startingSession()).toBe(true);
    http.expectOne('/api/session').flush(SESSION);
    TestBed.tick();

    const account = http.expectOne('/api/account');
    expect(account.request.headers.get('Authorization')).toBe('Bearer tok-1');
    account.flush(ACCOUNT);
    http.expectOne('/api/orders').flush([]);

    expect(store.signedIn()).toBe(true);
    expect(store.startingSession()).toBe(false);
    expect(stream.token).toBe('tok-1');
    expect(store.availableCashCents()).toBe(10_000_000);
    expect(JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY)!).token).toBe('tok-1');
  });

  it('keeps a saved session across reloads until it expires', () => {
    localStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(SESSION));
    setUp();

    http.expectOne('/api/account').flush(ACCOUNT);
    http.expectOne('/api/orders').flush([]);
    expect(store.signedIn()).toBe(true);
  });

  it('ignores an expired saved session', () => {
    localStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify({ ...SESSION, expiresAt: '2000-01-01T00:00:00Z' }));
    setUp();

    expect(store.signedIn()).toBe(false);
  });

  it('sends an order once and gets a new order ref only after it succeeds', () => {
    setUp();
    signIn();
    const firstRef = store.nextOrderRef();

    store.placeOrder({ symbol: 'NOVA', side: 'BUY', type: 'LIMIT', priceCents: 10_000, quantity: 5 });
    store.placeOrder({ symbol: 'NOVA', side: 'BUY', type: 'LIMIT', priceCents: 10_000, quantity: 5 });
    const request = http.expectOne('/api/orders');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      orderRef: firstRef,
      symbol: 'NOVA',
      side: 'BUY',
      type: 'LIMIT',
      quantity: 5,
      priceCents: 10_000,
    });
    expect(store.submitting()).toBe(true);

    request.flush(order(firstRef), { status: 202, statusText: 'Accepted' });

    expect(store.submitting()).toBe(false);
    expect(store.orders()[0].orderRef).toBe(firstRef);
    expect(store.nextOrderRef()).not.toBe(firstRef);
  });

  it('keeps a fill that arrived over the WebSocket before the order reply', () => {
    setUp();
    signIn();
    const ref = store.nextOrderRef();

    store.placeOrder({ symbol: 'NOVA', side: 'BUY', type: 'MARKET', priceCents: null, quantity: 5 });
    const request = http.expectOne('/api/orders');
    stream.user.next({ type: 'account', account: ACCOUNT, orders: [order(ref, 'FILLED')] });
    request.flush(order(ref), { status: 202, statusText: 'Accepted' });

    expect(store.orders()).toHaveLength(1);
    expect(store.orders()[0].status).toBe('FILLED');
    expect(store.nextOrderRef()).not.toBe(ref);
  });

  it('keeps the order ref after a failure, so a retry cannot place the order twice', () => {
    setUp();
    signIn();
    const ref = store.nextOrderRef();

    store.placeOrder({ symbol: 'NOVA', side: 'BUY', type: 'MARKET', priceCents: 123, quantity: 5 });
    const request = http.expectOne('/api/orders');
    expect(request.request.body.priceCents).toBeUndefined();
    request.flush({ title: 'Not enough cash', detail: 'This order needs $500.00 but only $1.00 is available.' },
      { status: 422, statusText: 'Unprocessable Content' });

    expect(store.ticketError()).toBe('This order needs $500.00 but only $1.00 is available.');
    expect(store.nextOrderRef()).toBe(ref);
  });

  it('updates balances and orders from WebSocket messages', () => {
    setUp();
    signIn();

    stream.user.next({ type: 'account', account: { ...ACCOUNT, reservedCashCents: 50_000 }, orders: [order('o1', 'OPEN')] });

    expect(store.availableCashCents()).toBe(10_000_000 - 50_000);
    expect(store.openOrders()).toHaveLength(1);
  });

  it('cancels an order once, even if Cancel is pressed twice', () => {
    setUp();
    signIn();

    store.cancel('o1');
    store.cancel('o1');
    const request = http.expectOne('/api/orders/o1');
    expect(request.request.method).toBe('DELETE');
    expect(store.cancelling()).toEqual(['o1']);
    request.flush(order('o1', 'OPEN'), { status: 202, statusText: 'Accepted' });

    expect(store.cancelling()).toEqual([]);
  });

  it('ends the session when the server rejects the token', () => {
    setUp();
    signIn();

    store.loadAccount();
    http.expectOne('/api/account').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/orders').flush([]);
    TestBed.tick();

    expect(store.signedIn()).toBe(false);
    expect(store.account()).toBeNull();
    expect(store.notice()).toContain('session has ended');
    expect(TestBed.inject(GuestSession).token()).toBeNull();
  });

  it('streams prices for holdings and the selected instrument', () => {
    setUp();
    signIn();
    TestBed.tick();

    store.select('ZETA');
    TestBed.tick();

    expect(stream.watched.at(-1)).toEqual(['ZETA', 'NOVA']);
  });

  it('turns API errors into readable messages', () => {
    expect(problemMessage(new Error('x'), 'Fallback')).toBe('Fallback');
  });
});
