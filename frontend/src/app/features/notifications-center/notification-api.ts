import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { NotificationDto } from '../../core/notification-stream';
import { NotificationCounts, NotificationPageDto } from './notification.model';

const BASE = '/api/notifications';

/**
 * API du centre de notifications (T-11), via la passerelle. Le jeton est ajouté par l'intercepteur.
 * Chaque réponse ne contient que ce que l'utilisateur a le droit de voir, avec son propre état de lecture.
 */
@Injectable({ providedIn: 'root' })
export class NotificationApi {
  private http = inject(HttpClient);

  list(params: Record<string, string>): Observable<NotificationPageDto<NotificationDto>> {
    return this.http.get<NotificationPageDto<NotificationDto>>(BASE, { params });
  }

  summary(): Observable<NotificationCounts> {
    return this.http.get<NotificationCounts>(`${BASE}/summary`);
  }

  detail(id: number): Observable<NotificationDto> {
    return this.http.get<NotificationDto>(`${BASE}/${id}`);
  }

  markRead(id: number): Observable<NotificationDto> {
    return this.http.put<NotificationDto>(`${BASE}/${id}/read`, null);
  }

  markUnread(id: number): Observable<NotificationDto> {
    return this.http.delete<NotificationDto>(`${BASE}/${id}/read`);
  }

  markAllRead(): Observable<{ updated: number }> {
    return this.http.post<{ updated: number }>(`${BASE}/read-all`, null);
  }
}
