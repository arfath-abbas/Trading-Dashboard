import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { FRAME_SCHEDULER } from '../market/market.store';
import { PriceStreamService } from '../market/price-stream.service';
import { FakePriceStream, ManualFrames, NOVA, priceRow } from '../market/testing';
import { authInterceptor } from '../trading/auth.interceptor';
import { TradingStore } from '../trading/trading.store';
import { InstrumentPage } from './instrument-page';

describe('InstrumentPage', () => {
  let stream: FakePriceStream;
  let frames: ManualFrames;
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    stream = new FakePriceStream();
    frames = new ManualFrames();
    await TestBed.configureTestingModule({
      imports: [InstrumentPage],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: PriceStreamService, useValue: stream },
        { provide: FRAME_SCHEDULER, useValue: frames.schedule },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  async function render() {
    const fixture = TestBed.createComponent(InstrumentPage);
    fixture.componentRef.setInput('symbol', 'NOVA');
    await fixture.whenStable();
    http.expectOne('/api/instruments').flush([NOVA]);
    http.expectOne('/api/prices/summary').flush({
      lastPriceCents: [10_000],
      bestBidCents: [9_990],
      bestAskCents: [10_010],
      volume: [500],
    });
    http.expectOne((r) => r.url === '/api/candles/NOVA' && r.params.get('minutes') === '240').flush([
      { time: 1_798_000_020, openCents: 9_900, highCents: 10_050, lowCents: 9_850, closeCents: 10_000, volume: 300 },
    ]);
    await fixture.whenStable();
    return fixture;
  }

  it('shows the instrument, picks it for the order ticket and follows its order book', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('h2')?.textContent).toContain('Nova Robotics plc');
    expect(page.querySelector('.figures')?.textContent).toContain('100.00');
    expect(TestBed.inject(TradingStore).selected()).toBe('NOVA');
    expect(stream.followed.at(-1)).toBe('NOVA');

    stream.depth.next({
      type: 'depth',
      symbol: 'NOVA',
      depth: { symbol: 'NOVA', bids: [{ priceCents: 9_990, quantity: 40, orders: 1 }], asks: [], asOf: '2026-12-31T10:00:00Z' },
    });
    await fixture.whenStable();

    expect(page.querySelector('app-order-book')?.textContent).toContain('99.90');
  });

  it('extends the chart with each live price change', async () => {
    const fixture = await render();
    const component = fixture.componentInstance as unknown as { candles: () => { closeCents: number; volume: number }[] };
    expect(component.candles()).toHaveLength(1);

    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_200, { volume: 520 })] });
    frames.run();
    await fixture.whenStable();

    const candles = component.candles();
    expect(candles.at(-1)?.closeCents).toBe(10_200);
    expect(candles.at(-1)?.volume).toBe(20);
  });

  it('stops following the order book when leaving the page', async () => {
    const fixture = await render();

    fixture.destroy();

    expect(stream.followed.at(-1)).toBeNull();
  });
});
