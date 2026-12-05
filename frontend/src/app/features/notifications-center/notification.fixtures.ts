import { NotificationDto } from '../../core/notification-stream';
import { NotificationCounts, NotificationPageDto } from './notification.model';

/**
 * Jeux de données RÉSERVÉS AUX TESTS. Ce fichier n'est importé par aucun code de production :
 * l'application n'affiche jamais de notification fictive.
 */
export function dto(partial: Partial<NotificationDto> & { id: number }): NotificationDto {
  return {
    type: 'INCIDENT_CREATED',
    category: 'INCIDENT',
    severity: null,
    title: `Notification ${partial.id}`,
    message: `Message ${partial.id}.`,
    source: 'incident-events',
    zoneId: null,
    incidentId: null,
    anomalyId: null,
    sensorId: null,
    incidentStatus: null,
    assignedTo: null,
    actor: null,
    occurredAt: '2026-11-25T10:00:00Z',
    createdAt: '2026-11-25T10:00:00Z',
    read: false,
    readAt: null,
    ...partial,
  };
}

export function page(content: NotificationDto[], total = content.length, pageIndex = 0, size = 20): NotificationPageDto<NotificationDto> {
  return { content, page: pageIndex, size, totalElements: total, totalPages: Math.ceil(total / size) };
}

export function counts(partial: Partial<NotificationCounts> = {}): NotificationCounts {
  return { total: 0, unread: 0, read: 0, critical: 0, criticalUnread: 0, last24h: 0, ...partial };
}

/** Quatre notifications : incident critique 42 (zone 3), affectation 42, anomalie zone 2, clôture 37 (lue). */
export function sample(nowIso: (offsetMs: number) => string): NotificationDto[] {
  return [
    dto({ id: 104, type: 'INCIDENT_CLOSED', title: 'Incident #37 clos', message: 'Incident #37 dans la zone 1 a été clos.', zoneId: 1, incidentId: 37, incidentStatus: 'CLOSED', occurredAt: nowIso(-60_000), read: true, readAt: nowIso(-30_000) }),
    dto({ id: 103, type: 'ANOMALY_DETECTED', category: 'ANOMALY', source: 'anomaly-detected', severity: 'HIGH', title: 'Anomalie : pompe en défaut', message: 'Pompe en défaut détectée dans la zone 2 (capteur 9).', zoneId: 2, sensorId: 9, anomalyId: 'anom-9', occurredAt: nowIso(-2 * 3_600_000) }),
    dto({ id: 102, type: 'INCIDENT_ASSIGNED', title: 'Incident #42 affecté', message: 'Incident #42 dans la zone 3 a été affecté à tech1.', zoneId: 3, incidentId: 42, incidentStatus: 'ASSIGNED', assignedTo: 'tech1', occurredAt: nowIso(-26 * 3_600_000) }),
    dto({ id: 101, type: 'INCIDENT_CREATED', severity: 'CRITICAL', title: 'Nouvel incident #42', message: 'Incident #42 ouvert dans la zone 3 (priorité critique).', zoneId: 3, incidentId: 42, anomalyId: 'anom-42', incidentStatus: 'OPEN', occurredAt: nowIso(-27 * 3_600_000) }),
  ];
}

export const ZONES = [
  { id: 1, name: 'Zone Nord' },
  { id: 2, name: 'Zone Sud' },
  { id: 3, name: 'Zone Est' },
];
