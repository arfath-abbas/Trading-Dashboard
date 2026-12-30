import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    title: 'Market watch · Trading Dashboard',
    loadComponent: () => import('./market/market-watch').then((m) => m.MarketWatch),
  },
  { path: '**', redirectTo: '' },
];
