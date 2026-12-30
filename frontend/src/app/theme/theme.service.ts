import { DOCUMENT, effect, inject, Injectable, signal } from '@angular/core';

export type Theme = 'dark' | 'light';

export const THEME_STORAGE_KEY = 'td-theme';

/**
 * Dark/light theme (#26). First visit follows the device setting; after that the user's choice is
 * remembered in localStorage. The theme is the {@code data-theme} attribute on {@code <html>}, which
 * switches the design tokens in styles.scss. A small script in index.html applies the saved theme
 * before Angular starts, so the page never flashes the wrong colours.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly document = inject(DOCUMENT);
  private readonly current = signal<Theme>(this.initialTheme());

  readonly theme = this.current.asReadonly();

  constructor() {
    effect(() => {
      const root = this.document.documentElement;
      root.dataset['theme'] = this.current();
      root.style.colorScheme = this.current();
    });
  }

  toggle(): void {
    const next: Theme = this.current() === 'dark' ? 'light' : 'dark';
    this.current.set(next);
    try {
      this.document.defaultView?.localStorage.setItem(THEME_STORAGE_KEY, next);
    } catch {
      // Storage can be unavailable (private mode, blocked cookies); the choice then lasts for this visit
    }
  }

  private initialTheme(): Theme {
    const view = this.document.defaultView;
    try {
      const saved = view?.localStorage.getItem(THEME_STORAGE_KEY);
      if (saved === 'dark' || saved === 'light') {
        return saved;
      }
    } catch {
      // fall through to the device setting
    }
    return view?.matchMedia?.('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
  }
}
