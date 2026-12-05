import { Incident } from '../incidents/incident.model';

/**
 * Jeux de données RÉSERVÉS AUX TESTS ET AU DÉVELOPPEMENT. Ce fichier n'est importé par aucun code de production :
 * l'application n'affiche jamais de notification fictive.
 */
export const RAW = {
  created42: 'Événement: INCIDENT_CREATED - Incident 42 (Zone 3)',
  assigned41: 'Événement: INCIDENT_ASSIGNED - Incident 41 (Zone 2)',
  resolved39: 'Événement: INCIDENT_RESOLVED - Incident 39 (Zone 1)',
  closed37: 'Événement: INCIDENT_CLOSED - Incident 37 (Zone 1)',
  unknown: 'Maintenance planifiée ce soir',
};

const base = { sensorId: '12', measuredAt: null, createdAt: '2026-11-25T10:00:00Z', updatedAt: '2026-11-25T10:00:00Z' };

export const INCIDENTS: Incident[] = [
  { ...base, id: 42, anomalyId: 'anom-42', zoneId: 3, type: 'LEAK_SUSPECTED', status: 'OPEN', priority: 'CRITICAL', description: 'Fuite probable détectée.', assignee: null },
  { ...base, id: 41, anomalyId: 'anom-41', zoneId: 2, type: 'PUMP_FAULT', status: 'ASSIGNED', priority: 'HIGH', description: null, assignee: 'test-technicien' },
  { ...base, id: 39, anomalyId: null, zoneId: 1, type: 'SENSOR_SILENT', status: 'RESOLVED', priority: 'MEDIUM', description: null, assignee: null },
  { ...base, id: 37, anomalyId: null, zoneId: 1, type: 'LOW_LEVEL', status: 'CLOSED', priority: 'LOW', description: null, assignee: null },
];

export const ZONES = [
  { id: 1, name: 'Zone Nord' },
  { id: 2, name: 'Zone Sud' },
  { id: 3, name: 'Zone Est' },
];
