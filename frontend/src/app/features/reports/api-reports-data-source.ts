import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of } from 'rxjs';
import { IncidentApi } from '../incidents/incident-api';
import { Incident, ZoneInfo } from '../incidents/incident.model';
import { Intervention } from '../interventions/intervention.model';
import { InterventionApi } from '../interventions/intervention-api';
import { ReportsDataSource } from './reports-data-source';

/** Vraies données, via la passerelle : /api/incidents, /api/assets/interventions et /api/assets/zones. */
@Injectable()
export class ApiReportsDataSource extends ReportsDataSource {
  private incidentApi = inject(IncidentApi);
  private interventionApi = inject(InterventionApi);
  private http = inject(HttpClient);

  incidents(): Observable<Incident[]> {
    return this.incidentApi.list();
  }

  interventions(): Observable<Intervention[] | null> {
    return this.interventionApi.list().pipe(catchError(() => of(null)));
  }

  /** GET /api/incidents/stats : temps moyen exact (création jusqu'au premier passage à Résolu). */
  override meanResolutionSeconds(from: string | null, to: string | null): Observable<number | null> {
    let params = new HttpParams();
    if (from) params = params.set('from', from);
    if (to) params = params.set('to', to);
    return this.http.get<{ meanResolutionSeconds: number | null }>('/api/incidents/stats', { params }).pipe(
      map((s) => (typeof s?.meanResolutionSeconds === 'number' ? s.meanResolutionSeconds : null)),
      catchError(() => of(null)),
    );
  }

  /** GET /api/detection/anomalies/stats : anomalies ouvertes. */
  override openAnomalies(): Observable<number | null> {
    return this.http.get<{ open: number }>('/api/detection/anomalies/stats').pipe(
      map((s) => (typeof s?.open === 'number' ? s.open : null)),
      catchError(() => of(null)),
    );
  }

  zones(): Observable<ZoneInfo[]> {
    return this.http.get<ZoneInfo[] | { content?: ZoneInfo[] }>('/api/assets/zones').pipe(
      map((response) => (Array.isArray(response) ? response : (response.content ?? []))),
      catchError(() => of([] as ZoneInfo[])),
    );
  }
}
