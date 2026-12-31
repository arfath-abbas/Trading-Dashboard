import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    title: 'Market watch · Trading Dashboard',
    loadComponent: () => import('./market/market-watch').then((m) => m.MarketWatch),
  },
  {
    // The page sets its own title once it knows the instrument's name
    path: 'instrument/:symbol',
    loadComponent: () => import('./instrument/instrument-page').then((m) => m.InstrumentPage),
  },
  { path: '**', redirectTo: '' },
];
