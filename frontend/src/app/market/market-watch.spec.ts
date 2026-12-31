import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { MarketWatch } from './market-watch';
import { FRAME_SCHEDULER } from './market.store';
import { PriceStreamService } from './price-stream.service';
import { ARCO, FakePriceStream, ManualFrames, NOVA, ZETA } from './testing';

describe('MarketWatch', () => {
  let stream: FakePriceStream;

  beforeAll(() => {
    // jsdom has no layout, so it lacks scrollTo, which the virtual scroll viewport calls
    Element.prototype.scrollTo ??= () => undefined;
  });

  beforeEach(async () => {
    stream = new FakePriceStream();
    await TestBed.configureTestingModule({
      imports: [MarketWatch],
      providers: [
        provideHttpClient(),
        provideRouter([]),
        provideHttpClientTesting(),
        { provide: PriceStreamService, useValue: stream },
        { provide: FRAME_SCHEDULER, useValue: new ManualFrames().schedule },
      ],
    }).compileComponents();
  });

  async function render() {
    const fixture = TestBed.createComponent(MarketWatch);
    await fixture.whenStable();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/instruments').flush([ARCO, NOVA, ZETA]);
    http.expectOne('/api/prices/summary').flush({
      lastPriceCents: [2_100, 10_000, 450],
      bestBidCents: [2_099, 9_999, 449],
      bestAskCents: [2_101, 10_001, 451],
      volume: [10, 300, 20],
    });
    await fixture.whenStable();
    return fixture;
  }

  it('shows a table with sortable column headers and the instrument count', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('[role="table"]')?.getAttribute('aria-rowcount')).toBe('4');
    expect(page.querySelectorAll('[role="columnheader"]')).toHaveLength(8);
    expect(page.querySelector('.count')?.textContent).toContain('3 of 3 instruments');
    expect(page.querySelector('[role="columnheader"]')?.getAttribute('aria-sort')).toBe('ascending');
  });

  it('marks the sorted column for screen readers when a header is clicked', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;
    const volumeHeader = [...page.querySelectorAll('[role="columnheader"]')].find((h) => h.textContent?.includes('Volume'))!;

    volumeHeader.querySelector('button')!.click();
    await fixture.whenStable();

    expect(volumeHeader.getAttribute('aria-sort')).toBe('descending');
    expect(page.querySelector('[role="columnheader"]')?.getAttribute('aria-sort')).toBe('none');
  });

  it('filters as you type', async () => {
    const fixture = await render();
    const page = fixture.nativeElement as HTMLElement;
    const search = page.querySelector('input[type="search"]') as HTMLInputElement;

    search.value = 'zeta';
    search.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    expect(page.querySelector('.count')?.textContent).toContain('1 of 3 instruments');
  });

  it('offers every sector in the filter', async () => {
    const fixture = await render();
    const options = [...(fixture.nativeElement as HTMLElement).querySelectorAll('select option')].map((o) => o.textContent?.trim());

    expect(options).toEqual(['All sectors', 'Consumer', 'Energy', 'Technology']);
  });
});
