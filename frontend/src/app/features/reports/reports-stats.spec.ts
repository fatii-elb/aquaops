import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { FakeEventSource } from '../incidents/test-helpers';
import { Incident, ZoneInfo } from '../incidents/incident.model';
import { Intervention } from '../interventions/intervention.model';
import { CSV_DOWNLOAD } from './csv-download';
import { ReportsDataSource } from './reports-data-source';
import { SAMPLE_ZONES, sampleIncidents, sampleInterventions } from './reports-sample-data';
import { Reports } from './reports';

/** Source qui renvoie les statistiques du serveur données au constructeur. */
class StatsSource extends ReportsDataSource {
  constructor(
    private mean: number | null,
    private anomalies: number | null,
  ) {
    super();
  }
  incidents(): Observable<Incident[]> {
    return of(sampleIncidents(new Date()));
  }
  interventions(): Observable<Intervention[] | null> {
    return of(sampleInterventions(new Date()));
  }
  zones(): Observable<ZoneInfo[]> {
    return of(SAMPLE_ZONES);
  }
  override meanResolutionSeconds(): Observable<number | null> {
    return of(this.mean);
  }
  override openAnomalies(): Observable<number | null> {
    return of(this.anomalies);
  }
}

async function render(source: ReportsDataSource) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: ReportsDataSource, useValue: source },
      { provide: CSV_DOWNLOAD, useValue: () => undefined },
      { provide: AuthService, useValue: { username: 'test-superviseur', hasAnyRole: () => true, logout() {} } },
      { provide: EVENT_SOURCE_FACTORY, useValue: () => new FakeEventSource() },
    ],
  });
  const fixture = TestBed.createComponent(Reports);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  return (id: string) => el.querySelector(`[data-testid="${id}"]`)?.textContent?.trim() ?? null;
}

describe('Reports : statistiques du serveur (T-15)', () => {
  it('le temps moyen exact du serveur remplace l\'estimation', async () => {
    const q = await render(new StatsSource(4500, 3));
    expect(q('kpi-resolution')).toContain('1 h 15');
    expect(q('kpi-resolution-note')).toContain('historique');
  });

  it("sans statistiques du serveur, l'estimation du navigateur reste affichée", async () => {
    const q = await render(new StatsSource(null, 3));
    expect(q('kpi-resolution-note')).toContain('dernière mise à jour');
  });

  it('affiche le nombre d\'anomalies ouvertes', async () => {
    const q = await render(new StatsSource(null, 3));
    expect(q('kpi-anomalies')).toBe('3');
  });

  it('affiche un tiret quand le service de détection ne répond pas', async () => {
    const q = await render(new StatsSource(null, null));
    expect(q('kpi-anomalies')).toBe('—');
  });
});
