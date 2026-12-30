import { ScrollingModule, CdkVirtualScrollViewport } from '@angular/cdk/scrolling';
import { DecimalPipe } from '@angular/common';
import { afterNextRender, Component, DestroyRef, inject, OnInit, viewChild } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { combineLatest, debounceTime, switchMap } from 'rxjs';
import { Instrument, SortKey } from './market.models';
import { TradingPanel } from '../trading/trading-panel';
import { MarketRow } from './market-row';
import { MarketStore } from './market.store';

/** Height of one row in pixels; must match --row-height in the styles. */
export const ROW_HEIGHT = 32;

interface Column {
  key: SortKey;
  label: string;
  numeric: boolean;
}

/**
 * The market watch (#10, #20): all 10,000 instruments in a virtual-scrolling table (only the rows
 * on screen exist in the page), with search, sector filter and sortable columns. Whenever the
 * rows on screen change (scrolling, filtering, sorting), the live subscription is switched to
 * exactly those rows (#11).
 */
@Component({
  selector: 'app-market-watch',
  imports: [ScrollingModule, MarketRow, DecimalPipe, TradingPanel],
  templateUrl: './market-watch.html',
  styleUrl: './market-watch.scss',
})
export class MarketWatch implements OnInit {
  protected readonly store = inject(MarketStore);
  private readonly destroyRef = inject(DestroyRef);
  private readonly viewport = viewChild.required(CdkVirtualScrollViewport);

  protected readonly rowHeight = ROW_HEIGHT;
  protected readonly columns: Column[] = [
    { key: 'symbol', label: 'Symbol', numeric: false },
    { key: 'name', label: 'Name', numeric: false },
    { key: 'sector', label: 'Sector', numeric: false },
    { key: 'bid', label: 'Bid', numeric: true },
    { key: 'ask', label: 'Ask', numeric: true },
    { key: 'last', label: 'Last', numeric: true },
    { key: 'change', label: 'Change', numeric: true },
    { key: 'volume', label: 'Volume', numeric: true },
  ];

  private readonly visible$ = toObservable(this.store.visible);

  constructor() {
    afterNextRender(() => {
      // Follow the rows on screen; a short pause avoids re-subscribing on every pixel of a fast scroll
      this.viewport()
        .renderedRangeStream.pipe(
          switchMap((range) => combineLatest([[range], this.visible$])),
          debounceTime(150),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe(([range, rows]) => this.store.watch(rows.slice(range.start, range.end).map((i) => i.symbol)));
    });
  }

  ngOnInit(): void {
    this.store.start();
  }

  protected ariaSort(key: SortKey): 'ascending' | 'descending' | 'none' {
    if (this.store.sortKey() !== key) {
      return 'none';
    }
    return this.store.sortDirection() === 'asc' ? 'ascending' : 'descending';
  }

  protected sort(key: SortKey): void {
    this.store.toggleSort(key);
    this.viewport().scrollToIndex(0);
  }

  protected onSearch(event: Event): void {
    this.store.setSearch((event.target as HTMLInputElement).value);
    this.viewport().scrollToIndex(0);
  }

  protected onSector(event: Event): void {
    this.store.setSector((event.target as HTMLSelectElement).value || null);
    this.viewport().scrollToIndex(0);
  }

  protected trackSymbol(_index: number, instrument: Instrument): string {
    return instrument.symbol;
  }
}
