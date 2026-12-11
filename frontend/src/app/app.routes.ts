import { Routes } from '@angular/router';
import { Login } from './features/login/login';
import { Dashboard } from './features/dashboard/dashboard';
import { Forbidden } from './features/forbidden/forbidden';
import { Administration } from './features/administration/administration';
import { Audit } from './features/audit/audit';
import { RulesPage } from './features/rules/rules-page';
import { pageGuard } from './core/auth.guard';
import { IncidentCenter } from './features/incidents/incident-center/incident-center';
import { SensorList } from './features/telemetry/sensor-list';
import { SensorHistory } from './features/telemetry/sensor-history';
import { AnomalyDataSource } from './features/anomalies/anomaly-data-source';
import { ANOMALY_DATA_SOURCE_CONFIG } from './features/anomalies/anomaly-data-source.config';
import { ApiAnomalyDataSource } from './features/anomalies/api-anomaly-data-source';
import { MockAnomalyDataSource } from './features/anomalies/mock-anomaly-data-source';
import { AssetsPage } from './features/assets/assets-page/assets-page';
import { ComingSoon } from './features/placeholder/coming-soon';
import { AnomaliesPage } from './features/anomalies/anomalies-page';
import { ThresholdsPage } from './features/thresholds/thresholds-page';
import { ApiReportsDataSource } from './features/reports/api-reports-data-source';
import { MockReportsDataSource } from './features/reports/mock-reports-data-source';
import { REPORTS_DATA_SOURCE_CONFIG, ReportsDataSource } from './features/reports/reports-data-source';
import { Reports } from './features/reports/reports';
import { InterventionsPage } from './features/interventions/interventions-page';
import { Observability } from './features/observability/observability';
import { ApiServiceStatusDataSource } from './features/observability/api-service-status-data-source';
import { ServiceStatusDataSource } from './features/observability/service-status-data-source';

export const routes: Routes = [
  { path: 'login', component: Login },
  { path: 'dashboard', component: Dashboard, canActivate: [pageGuard('dashboard')] },
  { path: 'map', loadComponent: () => import('./features/network-map/network-map').then(m => m.NetworkMap), canActivate: [pageGuard('map')] },
  { path: 'incidents', component: IncidentCenter, canActivate: [pageGuard('incidents')] },
  { path: 'assets', component: AssetsPage, canActivate: [pageGuard('assets')] },
  { path: 'alerts', component: AnomaliesPage, canActivate: [pageGuard('alerts')] },
  { path: 'incidents/:id', component: IncidentCenter, canActivate: [pageGuard('incidents')] },
  {
    path: 'telemetry',
    component: SensorList,
    canActivate: [pageGuard('telemetry')],
  },
  {
    path: 'telemetry/:sensorId',
    component: SensorHistory,
    canActivate: [pageGuard('telemetry')],
    providers: [
      {
        provide: AnomalyDataSource,
        useClass: ANOMALY_DATA_SOURCE_CONFIG.mode === 'mock' ? MockAnomalyDataSource : ApiAnomalyDataSource,
      },
    ],
  },
  {
    // Observabilité : états réellement remontés par dashboard-service.
    path: 'observability',
    component: Observability,
    canActivate: [pageGuard('observability')],
    providers: [{ provide: ServiceStatusDataSource, useClass: ApiServiceStatusDataSource }],
  },
  // Chargement différé : la page n'est téléchargée qu'à son ouverture
  {
    path: 'notifications',
    loadComponent: () => import('./features/notifications-center/notifications-page').then((m) => m.NotificationsPage),
    canActivate: [pageGuard('notifications')],
  },
  { path: 'thresholds', component: ThresholdsPage, canActivate: [pageGuard('thresholds')] },
  { path: 'administration', component: Administration, canActivate: [pageGuard('administration')] },
  { path: 'audit', component: Audit, canActivate: [pageGuard('audit')] },
  {
    // Règles de détection : opérateur (lecture seule), superviseur et administrateur. Le technicien est refusé.
    path: 'rules',
    component: RulesPage,
    canActivate: [pageGuard('rules')],
  },
  {
    // Rapports & Analyses (FE-10, FE-13) : superviseur et administrateur. Source 'api' ou 'mock' : voir reports-data-source.ts.
    path: 'reports',
    component: Reports,
    canActivate: [pageGuard('reports')],
    providers: [{ provide: ReportsDataSource, useClass: REPORTS_DATA_SOURCE_CONFIG.mode === 'api' ? ApiReportsDataSource : MockReportsDataSource }],
  },
  {
    // Interventions : technicien (les siennes), superviseur et administrateur (toutes). Autres rôles : /forbidden.
    path: 'interventions',
    component: InterventionsPage,
    canActivate: [pageGuard('interventions')],
  },
  { path: 'forbidden', component: Forbidden },
  { path: '', pathMatch: 'full', redirectTo: 'login' },
  { path: '**', redirectTo: 'login' },
];
