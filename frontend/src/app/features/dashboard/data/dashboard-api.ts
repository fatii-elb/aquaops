import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, from, map, switchMap } from 'rxjs';
import { loadAppConfig } from '../../../core/app-config';
import {
  DashboardOverview,
  FilterState,
  PERIOD_SECONDS,
  SensorStatus,
  Series,
  SeriesType,
  Weather,
} from './dashboard.model';

/** Nombre de points demandés pour une série : assez pour une courbe lisible, jamais tout le brut. */
export const SERIES_POINTS = 96;

/** Bornes ISO de la période choisie, calculées à l'instant de l'appel. */
export function periodBounds(
  state: FilterState,
  now: Date = new Date(),
): { from: string; to: string } {
  const to = now;
  const fromDate = new Date(to.getTime() - PERIOD_SECONDS[state.period] * 1000);
  return { from: fromDate.toISOString(), to: to.toISOString() };
}

/** Accès à dashboard-service (T-10). Le jeton est ajouté par authInterceptor. */
@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = from(loadAppConfig()).pipe(
    map((c) => c.dashboardBaseUrl ?? '/api/dashboard'),
  );

  overview(state: FilterState, now: Date = new Date()): Observable<DashboardOverview> {
    const { from: start, to } = periodBounds(state, now);
    let params = new HttpParams().set('from', start).set('to', to);
    if (state.zoneId !== null) params = params.set('zoneId', state.zoneId);
    if (state.type) params = params.set('type', state.type);
    if (state.severity) params = params.set('severity', state.severity);
    return this.baseUrl.pipe(
      switchMap((base) => this.http.get<DashboardOverview>(`${base}/overview`, { params })),
    );
  }

  /** Météo actuelle (503 si indisponible ou désactivée). */
  weather(): Observable<Weather> {
    return this.baseUrl.pipe(switchMap((base) => this.http.get<Weather>(`${base}/weather`)));
  }

  sensors(zoneId: number | null): Observable<SensorStatus[]> {
    const params = zoneId === null ? new HttpParams() : new HttpParams().set('zoneId', zoneId);
    return this.baseUrl.pipe(
      switchMap((base) => this.http.get<SensorStatus[]>(`${base}/sensors`, { params })),
    );
  }

  series(type: SeriesType, state: FilterState, now: Date = new Date()): Observable<Series> {
    const { from: start, to } = periodBounds(state, now);
    let params = new HttpParams()
      .set('type', type)
      .set('from', start)
      .set('to', to)
      .set('points', SERIES_POINTS);
    if (state.zoneId !== null) params = params.set('zoneId', state.zoneId);
    return this.baseUrl.pipe(
      switchMap((base) => this.http.get<Series>(`${base}/series`, { params })),
    );
  }
}
