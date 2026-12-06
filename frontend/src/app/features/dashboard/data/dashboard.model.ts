/** Contrat de GET /api/dashboard/* (dashboard-service, T-10). Une valeur null = source indisponible. */

export type ZoneState = 'NORMAL' | 'ALERTE' | 'CRITIQUE' | 'INCONNU';
export type SensorState = 'ACTIF' | 'SILENCIEUX' | 'INCONNU';
export type Severity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type SeriesType = 'PRESSURE' | 'FLOW' | 'LEVEL';

export interface DashboardFilters {
  zoneId: number | null;
  type: string | null;
  severity: Severity | null;
  from: string;
  to: string;
}

export interface DayCount {
  day: string;
  count: number;
}

export interface RecentIncident {
  id: number;
  zoneId: number;
  sensorId: string | null;
  type: string;
  priority: Severity;
  status: string;
  assignee: string | null;
  createdAt: string;
}

export interface Kpis {
  openIncidents: number | null;
  criticalIncidents: number | null;
  unassignedIncidents: number | null;
  meanResolutionSeconds: number | null;
  openAnomalies: number | null;
  activeSensors: number | null;
  silentSensors: number | null;
  totalSensors: number | null;
  zonesByState: Partial<Record<ZoneState, number>> | null;
}

export interface IncidentSection {
  total: number;
  resolved: number;
  byStatus: Record<string, number>;
  byPriority: Record<string, number>;
  byDay: DayCount[];
  recent: RecentIncident[];
}

export interface AnomalySection {
  total: number;
  resolved: number;
  byType: Record<string, number>;
  bySeverity: Record<string, number>;
  byDay: DayCount[];
}

export interface ZoneStatus {
  id: number;
  name: string;
  state: ZoneState;
  openIncidents: number;
  criticalIncidents: number;
  openAnomalies: number;
  sensorsTotal: number;
  sensorsActive: number;
  sensorsSilent: number;
  pressureBar: number | null;
  flowM3h: number | null;
  levelM: number | null;
  pumpState: 'NORMAL' | 'FAULT' | null;
  updatedAt: string | null;
}

export interface SourceStatus {
  status: 'UP' | 'DOWN';
  message: string | null;
}

/** Qualité de l'eau : moyenne des dernières mesures (null : aucun capteur de ce type). */
export interface WaterQuality {
  ph: number | null;
  turbidityNtu: number | null;
  chlorineMgL: number | null;
  status: 'CONFORME' | 'NON_CONFORME';
  outOfRange: string[];
  measuredAt: string | null;
}

export interface TankStatus {
  id: number;
  name: string;
  zoneId: number;
  capacityM3: number | null;
  heightM: number | null;
  levelM: number | null;
  fillPercent: number | null;
  volumeM3: number | null;
  measuredAt: string | null;
}

/** Réservoirs : remplissage = niveau mesuré / hauteur utile (null : service des actifs indisponible). */
export interface Reservoirs {
  count: number;
  fillPercent: number | null;
  storedM3: number | null;
  capacityM3: number | null;
  tanks: TankStatus[];
}

/** GET /api/dashboard/weather (Open-Meteo, cache 10 min côté serveur). */
export interface Weather {
  location: string;
  temperatureC: number | null;
  weatherCode: number | null;
  description: string;
  icon: string;
  windKmh: number | null;
  day: boolean | null;
  observedAt: string | null;
  fetchedAt: string;
  stale: boolean;
}

export interface DashboardOverview {
  generatedAt: string;
  filters: DashboardFilters;
  kpis: Kpis;
  incidents: IncidentSection | null;
  anomalies: AnomalySection | null;
  zones: ZoneStatus[];
  sources: Record<string, SourceStatus>;
  /** Absents avec un dashboard-service antérieur : traités comme null. */
  waterQuality?: WaterQuality | null;
  reservoirs?: Reservoirs | null;
}

export interface SensorStatus {
  id: number;
  name: string;
  type: string;
  zoneId: number;
  state: SensorState;
  value: number | null;
  unit: string | null;
  pumpState: string | null;
  measuredAt: string | null;
}

export interface SeriesPoint {
  t: string;
  avg: number;
  min: number;
  max: number;
  count: number;
}

export interface Series {
  type: SeriesType;
  zoneId: number | null;
  sensorId: number | null;
  from: string;
  to: string;
  stepSeconds: number;
  points: SeriesPoint[];
}

/** Choix de l'écran (période relative). */
export type Period = '1h' | '24h' | '7j' | '30j';

export interface FilterState {
  zoneId: number | null;
  type: string | null;
  severity: Severity | null;
  period: Period;
}

export const PERIOD_SECONDS: Record<Period, number> = {
  '1h': 3600,
  '24h': 86_400,
  '7j': 7 * 86_400,
  '30j': 30 * 86_400,
};
