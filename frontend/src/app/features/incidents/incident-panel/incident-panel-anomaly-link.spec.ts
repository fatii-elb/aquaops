import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../../core/notification-stream';
import { Incident } from '../incident.model';
import { FakeEventSource, sampleIncident } from '../test-helpers';
import { IncidentPanel } from './incident-panel';

describe('IncidentPanel : lien vers l\'anomalie (T-14)', () => {
  let http: HttpTestingController;
  const source = new FakeEventSource();

  function create(data: Incident) {
    const fixture = TestBed.createComponent(IncidentPanel);
    fixture.componentRef.setInput('incidentId', data.id);
    fixture.detectChanges();
    http.expectOne(`/api/incidents/${data.id}`).flush(data);
    http.expectOne(`/api/incidents/${data.id}/history`).flush([]);
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IncidentPanel],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'test-superviseur', hasAnyRole: () => true } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => source },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it("l'identifiant de l'anomalie est un lien vers la page Alertes avec cette anomalie", () => {
    const el: HTMLElement = create(sampleIncident).nativeElement;
    const link = el.querySelector<HTMLAnchorElement>('[data-testid="anomaly-link"]');
    expect(link).not.toBeNull();
    expect(link!.getAttribute('href')).toBe('/alerts?anomaly=' + sampleIncident.anomalyId);
  });

  it("un incident déclaré à la main n'a pas de lien vers une anomalie", () => {
    const el: HTMLElement = create({ ...sampleIncident, anomalyId: null }).nativeElement;
    expect(el.querySelector('[data-testid="anomaly-link"]')).toBeNull();
    expect(el.textContent).toContain('Anomalie');
  });
});
