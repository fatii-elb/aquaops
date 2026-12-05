import { TestBed } from '@angular/core/testing';
import { ZoneStatus } from '../data/dashboard.model';
import { ZoneCards } from './zone-cards';

const zone = (id: number, state: ZoneStatus['state']): ZoneStatus => ({
  id,
  name: `Zone ${id}`,
  state,
  openIncidents: state === 'CRITIQUE' ? 1 : 0,
  criticalIncidents: state === 'CRITIQUE' ? 1 : 0,
  openAnomalies: 0,
  sensorsTotal: 2,
  sensorsActive: 2,
  sensorsSilent: 0,
  pressureBar: 2.5,
  flowM3h: null,
  levelM: 3,
  pumpState: 'FAULT',
  updatedAt: '2026-11-02T10:00:00Z',
});

describe('ZoneCards', () => {
  function render(zones: ZoneStatus[]) {
    const fixture = TestBed.createComponent(ZoneCards);
    fixture.componentRef.setInput('zones', zones);
    fixture.detectChanges();
    return fixture;
  }

  it('affiche une carte par zone avec son état calculé par le backend', () => {
    const el: HTMLElement = render([
      zone(1, 'NORMAL'),
      zone(2, 'CRITIQUE'),
      zone(3, 'INCONNU'),
    ]).nativeElement;
    const cards = el.querySelectorAll('[data-state]');
    expect(cards.length).toBe(3);
    expect(cards[1].getAttribute('data-state')).toBe('CRITIQUE');
    expect(cards[1].textContent).toContain('Critique');
    expect(cards[0].textContent).toContain('2.5 bar');
    expect(cards[0].textContent).toContain('—'); // débit absent
    expect(cards[0].textContent).toContain('En défaut');
  });

  it('affiche un état vide', () => {
    const el: HTMLElement = render([]).nativeElement;
    expect(el.querySelector('[data-testid="zones-empty"]')).not.toBeNull();
  });

  it('émet la zone cliquée', () => {
    const fixture = render([zone(7, 'ALERTE')]);
    const seen: number[] = [];
    fixture.componentInstance.select.subscribe((id) => seen.push(id));
    (fixture.nativeElement.querySelector('[data-state]') as HTMLButtonElement).click();
    expect(seen).toEqual([7]);
  });
});
