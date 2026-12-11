import { Injectable, inject } from '@angular/core';
import { map, Observable } from 'rxjs';
import { DashboardApi } from '../dashboard/data/dashboard-api';
import { ServiceStatusDataSource } from './service-status-data-source';
import { SERVICE_LABELS, ServiceStatus, ServiceKey } from './service-status.model';

@Injectable()
export class ApiServiceStatusDataSource implements ServiceStatusDataSource {
  private readonly api = inject(DashboardApi);
  getStatuses(): Observable<ServiceStatus[]> {
    return this.api.overview({ zoneId: null, type: null, severity: null, period: '1h' }).pipe(
      map(overview => (Object.keys(SERVICE_LABELS) as ServiceKey[]).map(key => ({
        key, label: SERVICE_LABELS[key],
        state: overview.sources[key]?.status ?? 'UNKNOWN',
        checkedAt: overview.sources[key] ? overview.generatedAt : 'Non contrôlé',
      })))
    );
  }
}
