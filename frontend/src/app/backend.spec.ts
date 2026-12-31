import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { GATEWAY_ORIGIN, gatewayInterceptor, webSocketUrl } from './backend';

describe('gateway address', () => {
  function setUp(origin?: string): { http: HttpClient; backend: HttpTestingController } {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([gatewayInterceptor])),
        provideHttpClientTesting(),
        ...(origin === undefined ? [] : [{ provide: GATEWAY_ORIGIN, useValue: origin }]),
      ],
    });
    return { http: TestBed.inject(HttpClient), backend: TestBed.inject(HttpTestingController) };
  }

  it('defaults to the page’s own site when no address was set at build time', () => {
    setUp();
    expect(TestBed.inject(GATEWAY_ORIGIN)).toBe('');
  });

  it('sends API calls to the gateway’s site when it is set', () => {
    const { http, backend } = setUp('https://gw.example.org');
    http.get('/api/instruments').subscribe();
    backend.expectOne('https://gw.example.org/api/instruments').flush([]);
    backend.verify();
  });

  it('leaves API calls on the same site when it is empty, and other URLs alone', () => {
    const { http, backend } = setUp('');
    http.get('/api/instruments').subscribe();
    http.get('/assets/x.json').subscribe();
    backend.expectOne('/api/instruments').flush([]);
    backend.expectOne('/assets/x.json').flush({});
    backend.verify();
  });

  it('builds the WebSocket address from the gateway’s site, or from the page', () => {
    const page = { protocol: 'https:', host: 'app.example.org' };
    expect(webSocketUrl('https://gw.example.org', '/ws/prices', page)).toBe('wss://gw.example.org/ws/prices');
    expect(webSocketUrl('http://localhost:8080', '/ws/prices', page)).toBe('ws://localhost:8080/ws/prices');
    expect(webSocketUrl('', '/ws/prices', page)).toBe('wss://app.example.org/ws/prices');
    expect(webSocketUrl('', '/ws/prices', { protocol: 'http:', host: 'localhost:4200' })).toBe('ws://localhost:4200/ws/prices');
  });
});
