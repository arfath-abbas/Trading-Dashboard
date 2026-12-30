import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FRAME_SCHEDULER, MarketStore } from '../market/market.store';
import { PriceStreamService } from '../market/price-stream.service';
import { FakePriceStream, ManualFrames, NOVA } from '../market/testing';
import { authInterceptor } from './auth.interceptor';
import { OrderTicket, parseDollars } from './order-ticket';
import { TradingStore } from './trading.store';

describe('parseDollars', () => {
  it('reads dollar amounts as cents', () => {
    expect(parseDollars('102.50')).toBe(10_250);
    expect(parseDollars('1,000')).toBe(100_000);
    expect(parseDollars(' 7 ')).toBe(700);
  });

  it('refuses anything that is not a positive amount with at most two decimals', () => {
    expect(parseDollars('')).toBeNull();
    expect(parseDollars('0')).toBeNull();
    expect(parseDollars('-5')).toBeNull();
    expect(parseDollars('1.234')).toBeNull();
    expect(parseDollars('abc')).toBeNull();
  });
});

describe('OrderTicket', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [OrderTicket],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: PriceStreamService, useValue: new FakePriceStream() },
        { provide: FRAME_SCHEDULER, useValue: new ManualFrames().schedule },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);

    const market = TestBed.inject(MarketStore);
    market.start();
    http.expectOne('/api/instruments').flush([NOVA]);
    http.expectOne('/api/prices/summary').flush({
      lastPriceCents: [10_000],
      bestBidCents: [9_990],
      bestAskCents: [10_010],
      volume: [0],
    });

    const trading = TestBed.inject(TradingStore);
    trading.startDemo();
    http.expectOne('/api/session').flush({ token: 't', accountId: 'a', expiresAt: '2099-01-01T00:00:00Z' });
    TestBed.tick();
    http.expectOne('/api/account').flush({
      accountId: 'a',
      expiresAt: '2099-01-01T00:00:00Z',
      cashCents: 1_000_000, // $10,000
      reservedCashCents: 0,
      positions: [{ symbol: 'NOVA', quantity: 20, reservedQuantity: 0, costCents: 200_000 }],
    });
    http.expectOne('/api/orders').flush([]);
  });

  async function render() {
    const fixture = TestBed.createComponent(OrderTicket);
    await fixture.whenStable();
    return fixture;
  }

  function type(fixture: { nativeElement: HTMLElement }, label: string, value: string): void {
    const field = [...fixture.nativeElement.querySelectorAll('label.field')].find((l) => l.textContent?.includes(label))!;
    const input = field.querySelector('input') as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('asks for an instrument first', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('.form-hint')?.textContent).toContain('Choose an instrument');
    expect((page.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('starts from the best offer of the selected instrument and shows the estimate', async () => {
    TestBed.inject(TradingStore).select('NOVA');
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    const price = page.querySelector('label.field input') as HTMLInputElement;
    expect(price.value).toBe('100.10');
    expect(page.querySelector('.summary')?.textContent).toContain('$1,001.00');
    expect(page.querySelector('button[type=submit]')?.textContent?.trim()).toBe('Place buy order for NOVA');
  });

  it('will not send an order the account cannot afford', async () => {
    TestBed.inject(TradingStore).select('NOVA');
    const fixture = await render();

    type(fixture, 'Quantity', '200'); // 200 × $100.10 > $10,000
    await fixture.whenStable();

    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('.form-hint')?.textContent).toContain('Not enough available cash');
    expect((page.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true);
  });

  it('locks the ticket and shows a loader while the order is sent', async () => {
    TestBed.inject(TradingStore).select('NOVA');
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    (page.querySelector('button[type=submit]') as HTMLButtonElement).click();
    await fixture.whenStable();

    expect(page.querySelector('.busy')?.textContent).toContain('Sending order');
    expect((page.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true);
    const request = http.expectOne('/api/orders');
    expect(request.request.body).toMatchObject({ symbol: 'NOVA', side: 'BUY', type: 'LIMIT', priceCents: 10_010, quantity: 10 });
    request.flush(null, { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();

    expect(page.querySelector('.busy')).toBeNull();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('could not be placed');
  });

  it('checks shares held when selling', async () => {
    TestBed.inject(TradingStore).select('NOVA');
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    (page.querySelector('input[value=SELL]') as HTMLInputElement).click();
    type(fixture, 'Quantity', '25');
    await fixture.whenStable();

    expect(page.querySelector('.form-hint')?.textContent).toContain('20 NOVA shares available');
  });
});
