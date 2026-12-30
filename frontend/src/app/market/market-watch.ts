import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, OnInit, inject } from '@angular/core';
import { MarketStore } from './market.store';

/** The market watch table: one row per instrument with its latest live price. */
@Component({
  selector: 'app-market-watch',
  imports: [DecimalPipe, DatePipe],
  templateUrl: './market-watch.html',
  styleUrl: './market-watch.scss',
})
export class MarketWatch implements OnInit {
  protected readonly store = inject(MarketStore);

  ngOnInit(): void {
    this.store.start();
  }
}
