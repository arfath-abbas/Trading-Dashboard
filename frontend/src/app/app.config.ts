import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';
import { gatewayInterceptor } from './backend';
import { authInterceptor } from './trading/auth.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // Route parameters (e.g. :symbol) arrive as component inputs
    provideRouter(routes, withComponentInputBinding()),
    // The auth interceptor matches on /api paths, so it runs before the gateway's address is added
    provideHttpClient(withFetch(), withInterceptors([authInterceptor, gatewayInterceptor])),
  ],
};
