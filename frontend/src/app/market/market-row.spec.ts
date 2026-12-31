import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { MarketRow } from './market-row';
import { FRAME_SCHEDULER, MarketStore } from './market.store';
import { PriceStreamService } from './price-stream.service';
import { FakePriceStream, ManualFrames, NOVA, priceRow } from './testing';

describe('MarketRow', () => {
  let stream: FakePriceStream;
  let frames: ManualFrames;

  beforeEach(() => {
    stream = new FakePriceStream();
    frames = new ManualFrames();
    TestBed.configureTestingModule({
      imports: [MarketRow],
      providers: [
        provideHttpClient(),
        provideRouter([]),
        provideHttpClientTesting(),
        { provide: PriceStreamService, useValue: stream },
        { provide: FRAME_SCHEDULER, useValue: frames.schedule },
      ],
    });
    const store = TestBed.inject(MarketStore);
    store.start();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/instruments').flush([NOVA]);
    http.expectOne('/api/prices/summary').flush({
      lastPriceCents: [10_000],
      bestBidCents: [9_990],
      bestAskCents: [10_010],
      volume: [1_200],
    });
  });

  async function render() {
    const fixture = TestBed.createComponent(MarketRow);
    fixture.componentRef.setInput('instrument', NOVA);
    fixture.componentRef.setInput('rowIndex', 2);
    await fixture.whenStable();
    return fixture;
  }

  it('shows the instrument and its prices with row semantics', async () => {
    const fixture = await render();
    const row = fixture.nativeElement as HTMLElement;

    expect(row.getAttribute('role')).toBe('row');
    expect(row.getAttribute('aria-rowindex')).toBe('2');
    expect(row.textContent).toContain('NOVA');
    expect(row.textContent).toContain('99.90');
    expect(row.textContent).toContain('100.10');
    expect(row.textContent).toContain('1,200');
    expect(row.querySelector('.change')?.textContent?.trim()).toBe('0.00%');
  });

  it('shows the change with arrow and sign and flashes on a live move', async () => {
    const fixture = await render();
    const row = fixture.nativeElement as HTMLElement;
    expect(row.querySelector('.last')?.className).not.toContain('flash');

    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_250)] });
    frames.run();
    await fixture.whenStable();

    expect(row.querySelector('.last')?.className).toContain('flash-up-b');
    expect(row.querySelector('.change')?.textContent?.trim()).toBe('\u25B2 +2.50%');
    expect(row.querySelector('.change')?.getAttribute('data-direction')).toBe('up');

    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_100)] });
    frames.run();
    await fixture.whenStable();

    expect(row.querySelector('.last')?.className).toContain('flash-down-a');
  });

  it('does not flash for changes made before the row appeared', async () => {
    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_250)] });
    frames.run();

    const fixture = await render();

    expect((fixture.nativeElement as HTMLElement).querySelector('.last')?.className).not.toContain('flash');
  });
});
