import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Anomaly } from '../anomaly.model';
import { AnomalyDetail } from './anomaly-detail';

const A1: Anomaly = {
  id: 'a1', type: 'LEAK_SUSPECTED', zoneId: 1, sensorId: 12, severity: 'CRITICAL', status: 'OPEN',
  measuredAt: '2026-11-14T10:00:10Z', detectedAt: '2026-11-14T10:00:12Z', resolvedAt: null,
};

describe('AnomalyDetail : règle et preuves (T-14)', () => {
  let http: HttpTestingController;

  function create() {
    const fixture = TestBed.createComponent(AnomalyDetail);
    fixture.componentRef.setInput('anomaly', A1);
    fixture.componentRef.setInput('zoneName', 'Zone Nord');
    fixture.componentRef.setInput('sensorName', 'Pression P-12');
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AnomalyDetail],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('affiche la règle, sa version et les preuves reçues du service', () => {
    const fixture = create();
    http.expectOne('/api/detection/anomalies/a1').flush({
      ...A1, ruleId: 'c0a80123-4567-489a-8abc-1234567890ab', ruleVersion: 2, evidence: { pressure: 1.1, flow: 48 },
    });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="detail-rule-id"]')?.textContent).toContain('c0a80123');
    expect(el.querySelector('[data-testid="detail-rule-version"]')?.textContent).toContain('2');
    const rows = Array.from(el.querySelectorAll('[data-testid="detail-evidence"]')).map((n) => n.textContent ?? '');
    expect(rows.length).toBe(2);
    expect(rows.join(' ')).toContain('pressure');
    expect(rows.join(' ')).toContain('1.1');
  });

  it("indique qu'aucune mesure n'est enregistrée quand les preuves sont vides", () => {
    const fixture = create();
    http.expectOne('/api/detection/anomalies/a1').flush({ ...A1, ruleId: null, ruleVersion: null, evidence: {} });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="detail-no-evidence"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="detail-rule-id"]')?.textContent).toContain('—');
  });

  it('reste utilisable quand le service des fiches ne répond pas', () => {
    const fixture = create();
    http.expectOne('/api/detection/anomalies/a1').flush('boom', { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[data-testid="detail-rule-unavailable"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="detail-zone"]')?.textContent).toContain('Zone Nord');
  });
});
