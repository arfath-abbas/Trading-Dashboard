import { Component, inject } from '@angular/core';
import { MarketStore } from '../market/market.store';

/**
 * Shown when the page can't reach the backend (the instrument list failed to load). The hosted
 * demo runs on a free server that may be down, so a visitor gets an explanation, a short video of
 * the app and the way to run it themselves, instead of an empty table.
 */
@Component({
  selector: 'app-offline-notice',
  templateUrl: './offline-notice.html',
  styleUrl: './offline-notice.scss',
})
export class OfflineNotice {
  protected readonly store = inject(MarketStore);

  protected readonly repository = 'https://github.com/arfath-abbas/Trading-Dashboard';
  protected readonly runItYourself = `${this.repository}#run-locally`;

  protected retry(): void {
    location.reload();
  }
}
