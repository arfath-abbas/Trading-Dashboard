import { HttpInterceptorFn } from '@angular/common/http';
import { inject, InjectionToken } from '@angular/core';

/** Set at build time with `ng build --define "BACKEND_ORIGIN='https://…'"` (Vercel, #44). */
declare const BACKEND_ORIGIN: string | undefined;

/**
 * Where the gateway is, e.g. `https://arfath-trading.duckdns.org`. Empty means "the same site as
 * the page": the dev server and the end-to-end tests forward `/api` and `/ws` to the gateway.
 */
export const GATEWAY_ORIGIN = new InjectionToken<string>('GATEWAY_ORIGIN', {
  providedIn: 'root',
  factory: () => (typeof BACKEND_ORIGIN === 'string' ? BACKEND_ORIGIN.trim().replace(/\/+$/, '') : ''),
});

/** Sends `/api/…` calls to the gateway when it is on another site. */
export const gatewayInterceptor: HttpInterceptorFn = (request, next) => {
  const origin = inject(GATEWAY_ORIGIN);
  return origin && request.url.startsWith('/api/') ? next(request.clone({ url: origin + request.url })) : next(request);
};

/** The WebSocket address for `path`: on the gateway's site if set, otherwise on this page's site. */
export function webSocketUrl(origin: string, path: string, page: Pick<Location, 'protocol' | 'host'>): string {
  if (origin) {
    return origin.replace(/^http/, 'ws') + path;
  }
  return `${page.protocol === 'https:' ? 'wss' : 'ws'}://${page.host}${path}`;
}
