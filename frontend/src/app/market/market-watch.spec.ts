import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MarketWatch } from './market-watch';
import { PriceStreamService } from './price-stream.service';
import { FakePriceStream, NOVA } from './testing';

describe('MarketWatch', () => {
  let stream: FakePriceStream;

  beforeEach(async () => {
    stream = new FakePriceStream();
    await TestBed.configureTestingModule({
      imports: [MarketWatch],
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: PriceStreamService, useValue: stream }],
    }).compileComponents();
  });

  it('shows each instrument and fills in its price when it trades', async () => {
    const fixture = TestBed.createComponent(MarketWatch);
    await fixture.whenStable();
    TestBed.inject(HttpTestingController).expectOne('/api/instruments').flush([NOVA]);
    await fixture.whenStable();

    const page = fixture.nativeElement as HTMLElement;
    const firstRow = () => page.querySelector('tbody tr')?.textContent ?? '';
    expect(firstRow()).toContain('NOVA');
    expect(firstRow()).toContain('Waiting for prices');

    stream.events.next({ kind: 'open' });
    stream.messages.next({
      type: 'updates',
      prices: [
        {
          symbol: 'NOVA',
          lastPriceCents: 10_250,
          lastQuantity: 7,
          volume: 1_200,
          tradeCount: 40,
          bestBidCents: 10_240,
          bestAskCents: 0,
          asOf: '2026-12-30T10:00:00Z',
        },
      ],
    });
    await fixture.whenStable();

    expect(firstRow()).toContain('102.50');
    expect(firstRow()).toContain('1,200');
    expect(firstRow()).toContain('102.40');
    // No sellers (best ask 0) is shown as an en dash
    expect(firstRow()).toContain('\u2013');
    expect(page.querySelector('[role="status"]')?.textContent?.trim()).toBe('Live');
  });
});
