import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreateOverrideBody,
  EffectiveRule,
  RulePage,
  RuleQuery,
  RuleVersion,
  RuleView,
  UpdateRuleBody,
  ValidateRuleBody,
  ServerFieldError,
} from './rules.model';

/** API de gestion des règles de détection (detection-service) via la passerelle. Le jeton est ajouté par authInterceptor. */
@Injectable({ providedIn: 'root' })
export class RulesApi {
  private http = inject(HttpClient);
  private readonly base = '/api/detection/rules';

  list(query: RuleQuery): Observable<RulePage> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.zoneId != null) params = params.set('zoneId', query.zoneId);
    if (query.scope) params = params.set('scope', query.scope);
    if (query.type) params = params.set('type', query.type);
    if (query.severity) params = params.set('severity', query.severity);
    if (query.enabled != null) params = params.set('enabled', query.enabled);
    if (query.q) params = params.set('q', query.q);
    return this.http.get<RulePage>(this.base, { params });
  }

  get(id: number): Observable<RuleView> {
    return this.http.get<RuleView>(`${this.base}/${id}`);
  }

  /** Règles effectives d'une zone : surcharge de la zone ou, à défaut, modèle par défaut. */
  effective(zoneId: number): Observable<EffectiveRule[]> {
    return this.http.get<EffectiveRule[]>(`/api/detection/zones/${zoneId}/rules/effective`);
  }

  createOverride(body: CreateOverrideBody): Observable<RuleView> {
    return this.http.post<RuleView>(this.base, body);
  }

  update(id: number, body: UpdateRuleBody): Observable<RuleView> {
    return this.http.put<RuleView>(`${this.base}/${id}`, body);
  }

  setEnabled(id: number, enabled: boolean, expectedVersion: number, reason: string): Observable<RuleView> {
    return this.http.patch<RuleView>(`${this.base}/${id}/enabled`, { enabled, expectedVersion, reason });
  }

  validate(body: ValidateRuleBody): Observable<{ valid: boolean; errors: ServerFieldError[] }> {
    return this.http.post<{ valid: boolean; errors: ServerFieldError[] }>(`${this.base}/validate`, body);
  }

  history(id: number): Observable<RuleVersion[]> {
    return this.http.get<RuleVersion[]>(`${this.base}/${id}/history`);
  }

  restore(id: number, version: number, expectedVersion: number, reason: string): Observable<RuleView> {
    return this.http.post<RuleView>(`${this.base}/${id}/restore/${version}`, { expectedVersion, reason });
  }
}
