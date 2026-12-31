import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('shows the brand and a page heading', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('.brand')?.textContent).toContain('Trading Dashboard');
    expect(page.querySelector('h1')?.textContent).toContain('Trading Dashboard');
  });

  it('has a theme toggle that says what it will switch to', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const toggle = (fixture.nativeElement as HTMLElement).querySelector('.theme-toggle') as HTMLButtonElement;
    const before = toggle.getAttribute('aria-label');

    toggle.click();
    await fixture.whenStable();

    expect(before).toMatch(/Switch to (light|dark) theme/);
    expect(toggle.getAttribute('aria-label')).not.toBe(before);
  });
});
