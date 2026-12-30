import { DOCUMENT, inject, Injectable, signal } from '@angular/core';
import { SessionView } from './trading.models';

export const SESSION_STORAGE_KEY = 'td-session';

/**
 * The guest's token, kept in localStorage so a reload keeps the demo account until it expires.
 *
 * Kept separate from TradingStore (no HttpClient here), so the HTTP interceptor can read and clear
 * it without a circular dependency. Trade-off: a token in localStorage is readable by any script
 * on the page; acceptable for throwaway guest accounts with fake money, and the app loads no
 * third-party scripts.
 */
@Injectable({ providedIn: 'root' })
export class GuestSession {
  private readonly storage = inject(DOCUMENT).defaultView?.localStorage;
  private readonly current = signal<SessionView | null>(this.load());

  readonly session = this.current.asReadonly();

  set(session: SessionView): void {
    this.current.set(session);
    try {
      this.storage?.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
    } catch {
      // storage unavailable: the session lasts for this page only
    }
  }

  clear(): void {
    this.current.set(null);
    try {
      this.storage?.removeItem(SESSION_STORAGE_KEY);
    } catch {
      // nothing to remove
    }
  }

  token(): string | null {
    return this.current()?.token ?? null;
  }

  private load(): SessionView | null {
    try {
      const saved = this.storage?.getItem(SESSION_STORAGE_KEY);
      if (!saved) {
        return null;
      }
      const session = JSON.parse(saved) as SessionView;
      return session.token && Date.parse(session.expiresAt) > Date.now() ? session : null;
    } catch {
      return null;
    }
  }
}
