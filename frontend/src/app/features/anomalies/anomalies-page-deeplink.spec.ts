import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { AnomaliesPage } from './anomalies-page';
import { Anomaly } from './anomaly.model';

const A1: Anomaly = {
  id: 'a1', type: 'LEAK_SUSPECTED', zoneId: 1, sensorId: 12, severity: 'CRITICAL', status: 'OPEN',
  measuredAt: '2026-11-14T10:00:10Z', detectedAt: '2026-11-14T10:00:12Z', resolvedAt: null,
};

describe('AnomaliesPage : ouverture par ?anomaly= (T-14)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AnomaliesPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'u', hasAnyRole: () => false, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => ({ onopen: null, onerror: null, onmessage: null, close() {} }) },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  const flushDetails = () =>
    http.match('/api/detection/anomalies/a1').forEach((r) => r.flush({ ...A1, ruleId: null, ruleVersion: null, evidence: {} }));

  it("ouvre la fiche de l'anomalie donnée dans l'adresse", async () => {
    await TestBed.inject(Router).navigateByUrl('/?anomaly=a1');
    const fixture = TestBed.createComponent(AnomaliesPage);
    fixture.detectChanges();
    flushDetails();
    fixture.detectChanges();
    flushDetails();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="anomaly-detail"]')).not.toBeNull();
  });

  it("n'ouvre aucune fiche sans paramètre", async () => {
    await TestBed.inject(Router).navigateByUrl('/');
    const fixture = TestBed.createComponent(AnomaliesPage);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="anomaly-detail"]')).toBeNull();
    expect(http.match('/api/detection/anomalies/a1').length).toBe(0);
  });
});
