import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of } from 'rxjs';
import { DashboardApi } from '../dashboard/data/dashboard-api';
import { ApiServiceStatusDataSource } from './api-service-status-data-source';

describe('ApiServiceStatusDataSource', () => {
  it('utilise les états remontés et ne fabrique pas les états manquants', async () => {
    TestBed.configureTestingModule({ providers: [ApiServiceStatusDataSource,
      { provide: DashboardApi, useValue: { overview: () => of({ generatedAt: '2026-12-11T14:00:00Z', sources: { telemetry: {status: 'UP'}, assets: {status: 'DOWN'} } }) } }
    ] });
    const rows = await firstValueFrom(TestBed.inject(ApiServiceStatusDataSource).getStatuses());
    expect(rows.find(r => r.key === 'telemetry')?.state).toBe('UP');
    expect(rows.find(r => r.key === 'assets')?.state).toBe('DOWN');
    expect(rows.find(r => r.key === 'gateway')).toMatchObject({state: 'UNKNOWN', checkedAt: 'Non contrôlé'});
  });
});
