import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Incident } from '../incidents/incident.model';
import { AssignInterventionBody, Intervention, InterventionPage, InterventionQuery, InterventionStatus } from './intervention.model';

/** Appels vers l'API des interventions (assets-service), toujours via la passerelle. */
@Injectable({ providedIn: 'root' })
export class InterventionApi {
  private http = inject(HttpClient);
  private readonly base = '/api/assets/interventions';

  list(incidentId?: number): Observable<Intervention[]> {
    const params = incidentId != null ? new HttpParams().set('incidentId', incidentId) : undefined;
    return this.http.get<Intervention[]>(this.base, { params });
  }

  /** Page Interventions : liste paginée et filtrée. Le serveur limite un technicien à ses propres interventions. */
  search(query: InterventionQuery): Observable<InterventionPage> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.id != null) params = params.set('id', query.id);
    if (query.status) params = params.set('status', query.status);
    if (query.team) params = params.set('team', query.team);
    if (query.assignedTo) params = params.set('assignedTo', query.assignedTo);
    if (query.incidentId != null) params = params.set('incidentId', query.incidentId);
    if (query.q) params = params.set('q', query.q);
    if (query.from) params = params.set('from', query.from);
    if (query.to) params = params.set('to', query.to);
    return this.http.get<InterventionPage>(`${this.base}/search`, { params });
  }

  technicians(): Observable<{ username: string; firstName: string; lastName: string }[]> {
    return this.http.get<{ username: string; firstName: string; lastName: string }[]>('/api/assets/users/technicians');
  }

  ensureMission(incidentId: number, technician: string): Observable<{ incident: Incident; intervention: Intervention }> {
    return this.http.put<{ incident: Incident; intervention: Intervention }>(`${this.base}/incident/${incidentId}/mission`, { technician });
  }

  create(incidentId: number): Observable<Intervention> {
    return this.http.post<Intervention>(this.base, { incidentId });
  }

  assign(id: number, body: AssignInterventionBody): Observable<Intervention> {
    return this.http.put<Intervention>(`${this.base}/${id}/assign`, body);
  }

  changeStatus(id: number, status: InterventionStatus): Observable<Intervention> {
    return this.http.put<Intervention>(`${this.base}/${id}/status`, { status });
  }
}