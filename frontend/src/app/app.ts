import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { OfflineNotice } from './offline/offline-notice';
import { ThemeService } from './theme/theme.service';

@Component({
  imports: [RouterOutlet, OfflineNotice],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly theme = inject(ThemeService);
}
