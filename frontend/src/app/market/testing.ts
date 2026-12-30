import { Observable, Subject } from 'rxjs';
import { PricesMessage } from './market.models';
import { StreamEvent } from './price-stream.service';

/** Stand-in for PriceStreamService in tests: lets a test push messages and connection events. */
export class FakePriceStream {
  readonly messages = new Subject<PricesMessage>();
  readonly events = new Subject<StreamEvent>();
  readonly connectionEvents: Observable<StreamEvent> = this.events.asObservable();
  subscribedSymbols: string[] | null = null;

  prices(symbols: string[]): Observable<PricesMessage> {
    this.subscribedSymbols = symbols;
    return this.messages.asObservable();
  }
}

export const NOVA = { symbol: 'NOVA', name: 'Nova Robotics plc', sector: 'Technology', startPriceCents: 10_000 };
