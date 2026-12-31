import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { MarketStore } from '../market/market.store';
import { OfflineNotice } from './offline-notice';

describe('OfflineNotice', () => {
  const error = signal<string | null>(null);

  beforeEach(async () => {
    error.set(null);
    await TestBed.configureTestingModule({
      imports: [OfflineNotice],
      providers: [{ provide: MarketStore, useValue: { error } }],
    }).compileComponents();
  });

  async function render(): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(OfflineNotice);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows nothing while the backend is reachable', async () => {
    const page = await render();

    expect(page.querySelector('.notice')).toBeNull();
  });

  it('explains that the live exchange is offline, with the recording and ways to try the app', async () => {
    error.set('Could not load instruments. Is the gateway running?');
    const page = await render();

    expect(page.querySelector('[role="status"]')?.textContent).toContain('offline right now');
    expect(page.querySelector('img.demo')?.getAttribute('alt')).toContain('Recording of the app');
    const links = [...page.querySelectorAll('a')].map((a) => a.getAttribute('href'));
    expect(links).toContain('https://github.com/arfath-abbas/Trading-Dashboard#run-locally');
    expect(links).toContain('https://github.com/arfath-abbas/Trading-Dashboard');
    expect(page.querySelector('button')?.textContent).toContain('Try again');
  });

  it('appears when the error shows up later and goes away when it is cleared', async () => {
    const fixture = TestBed.createComponent(OfflineNotice);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('.notice')).toBeNull();

    error.set('Could not load instruments. Is the gateway running?');
    await fixture.whenStable();
    expect(page.querySelector('.notice')).not.toBeNull();

    error.set(null);
    await fixture.whenStable();
    expect(page.querySelector('.notice')).toBeNull();
  });
});
