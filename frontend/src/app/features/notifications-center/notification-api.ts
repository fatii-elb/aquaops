import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

/**
 * Service des notifications (via la passerelle). Aujourd'hui il n'expose que GET /api/notifications/list :
 * la liste des messages reçus depuis son démarrage, sans date, sans état de lecture et sans pagination.
 * Les évolutions prévues (liste paginée, lecture, compteur) seront ajoutées ici sans toucher aux écrans.
 */
@Injectable({ providedIn: 'root' })
export class NotificationApi {
  private http = inject(HttpClient);

  list(): Observable<string[]> {
    return this.http
      .get<unknown>('/api/notifications/list')
      .pipe(map((body) => (Array.isArray(body) ? body.filter((m): m is string => typeof m === 'string') : [])));
  }
}
