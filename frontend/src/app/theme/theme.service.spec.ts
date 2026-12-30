import { TestBed } from '@angular/core/testing';
import { THEME_STORAGE_KEY, ThemeService } from './theme.service';

describe('ThemeService', () => {
  const realMatchMedia = window.matchMedia;

  function prefersLight(light: boolean): void {
    window.matchMedia = ((query: string) => ({ matches: light && query.includes('light') })) as typeof window.matchMedia;
  }

  beforeEach(() => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
  });

  afterEach(() => {
    window.matchMedia = realMatchMedia;
  });

  function create(): ThemeService {
    const service = TestBed.inject(ThemeService);
    TestBed.tick();
    return service;
  }

  it('follows the device setting on a first visit', () => {
    prefersLight(true);
    expect(create().theme()).toBe('light');
  });

  it('defaults to dark when the device has no preference', () => {
    prefersLight(false);
    const service = create();
    expect(service.theme()).toBe('dark');
    expect(document.documentElement.dataset['theme']).toBe('dark');
  });

  it('uses a saved choice over the device setting', () => {
    prefersLight(true);
    localStorage.setItem(THEME_STORAGE_KEY, 'dark');
    expect(create().theme()).toBe('dark');
  });

  it('toggling switches the page theme and remembers it', () => {
    prefersLight(false);
    const service = create();

    service.toggle();
    TestBed.tick();

    expect(service.theme()).toBe('light');
    expect(document.documentElement.dataset['theme']).toBe('light');
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('light');
  });
});
