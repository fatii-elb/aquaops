import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../../core/notification-stream';
import { formatDuration } from '../incident-rules';
import { Incident, IncidentStats } from '../incident.model';
import { FakeEventSource, sampleIncident } from '../test-helpers';
import { IncidentCenter } from './incident-center';

const incidents: Incident[] = [
  { ...sampleIncident, id: 1, priority: 'LOW', status: 'CONFIRMED', zoneId: 5, type: 'LOW_LEVEL', description: null, createdAt: '2026-11-09T09:00:00Z' },
  { ...sampleIncident, id: 2, priority: 'CRITICAL', status: 'OPEN', zoneId: 3 },
  { ...sampleIncident, id: 3, priority: 'HIGH', status: 'IN_PROGRESS', zoneId: 3, type: 'PUMP_FAULT', assignee: 'tech1', description: null },
];

const stats: IncidentStats = {
  total: 3,
  active: 3,
  critical: 1,
  unassigned: 2,
  resolved: 0,
  meanResolutionSeconds: 4500,
  byStatus: { OPEN: 1, CONFIRMED: 1, ASSIGNED: 0, IN_PROGRESS: 1, RESOLVED: 0, CLOSED: 0 },
  byPriority: { LOW: 1, MEDIUM: 0, HIGH: 1, CRITICAL: 1 },
};

describe('IncidentCenter : indicateurs et filtres (T-13)', () => {
  let http: HttpTestingController;

  function create() {
    const fixture = TestBed.createComponent(IncidentCenter);
    fixture.detectChanges();
    http.expectOne('/api/incidents').flush(incidents);
    fixture.detectChanges();
    return fixture;
  }

  function flushPanel(id: number) {
    http.expectOne(`/api/incidents/${id}`).flush(incidents.find((i) => i.id === id)!);
    http.expectOne(`/api/incidents/${id}/history`).flush([]);
  }

  const ids = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('[data-testid="incident-list"] [data-incident]')).map((n) => n.getAttribute('data-incident'));
  const text = (el: HTMLElement, id: string) => el.querySelector(`[data-testid="${id}"]`)?.textContent?.trim();

  beforeEach(() => {
    const source = new FakeEventSource();
    TestBed.configureTestingModule({
      imports: [IncidentCenter],
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            get snapshot() {
              return { paramMap: convertToParamMap({}) };
            },
            get paramMap() {
              return of(convertToParamMap({}));
            },
          },
        },
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'test-superviseur', hasAnyRole: () => true, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => source },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('affiche les indicateurs reçus de /api/incidents/stats', () => {
    const fixture = create();
    http.match('/api/incidents/stats').forEach((r) => r.flush(stats));
    flushPanel(2);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(text(el, 'kpi-active')).toBe('3');
    expect(text(el, 'kpi-critical')).toBe('1');
    expect(text(el, 'kpi-unassigned')).toBe('2');
    expect(text(el, 'kpi-resolved')).toBe('0');
    expect(text(el, 'kpi-mean')).toContain('1 h 15 min');
  });

  it('affiche un tiret tant que les statistiques ne sont pas disponibles', () => {
    const fixture = create();
    http.match('/api/incidents/stats').forEach((r) => r.flush('boom', { status: 502, statusText: 'Bad Gateway' }));
    flushPanel(2);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(text(el, 'kpi-critical')).toBe('—');
    expect(text(el, 'kpi-mean')).toBe('—');
  });

  it('le filtre « Non affectés » masque les incidents déjà affectés', () => {
    const fixture = create();
    flushPanel(2);
    const el: HTMLElement = fixture.nativeElement;
    el.querySelector<HTMLButtonElement>('[data-testid="filter-unassigned"]')!.click();
    fixture.detectChanges();
    expect(ids(el)).toEqual(['2', '1']);
  });

  it('le filtre de zone ne garde que les incidents de la zone choisie', () => {
    const fixture = create();
    flushPanel(2);
    const el: HTMLElement = fixture.nativeElement;
    const select = el.querySelector<HTMLSelectElement>('[data-testid="filter-zone"]')!;
    select.value = '3';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(ids(el)).toEqual(['2', '3']);
  });
});

describe('formatDuration', () => {
  it('formate les secondes en durée lisible', () => {
    expect(formatDuration(null)).toBe('—');
    expect(formatDuration(45)).toBe('45 s');
    expect(formatDuration(600)).toBe('10 min');
    expect(formatDuration(4500)).toBe('1 h 15 min');
    expect(formatDuration(7200)).toBe('2 h 00 min');
  });
});
