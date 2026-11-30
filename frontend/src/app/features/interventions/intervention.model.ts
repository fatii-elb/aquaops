export type InterventionStatus = 'PLANNED' | 'IN_PROGRESS' | 'DONE';

export interface Intervention {
  id: number;
  incidentId: number;
  team: string | null;
  assignedTo: string | null;
  status: InterventionStatus;
  createdAt: string;
}

export interface AssignInterventionBody {
  team: string;
  assignedTo?: string | null;
}

export const INTERVENTION_STATUS_LABELS: Record<InterventionStatus, string> = {
  PLANNED: 'Planifiée',
  IN_PROGRESS: 'En cours',
  DONE: 'Terminée',
};

/** Seule transition permise : Planifiée -> En cours -> Terminée (pas de retour, pas de saut). */
export function nextStatus(status: InterventionStatus): InterventionStatus | null {
  switch (status) {
    case 'PLANNED':
      return 'IN_PROGRESS';
    case 'IN_PROGRESS':
      return 'DONE';
    default:
      return null;
  }
}

/** Filtres de la page Interventions. La page est comptée à partir de 0. Les dates sont des instants ISO 8601. */
export interface InterventionQuery {
  id?: number;
  status?: InterventionStatus;
  team?: string;
  assignedTo?: string;
  incidentId?: number;
  q?: string;
  from?: string;
  to?: string;
  page: number;
  size: number;
}

/** Réponse de GET /api/assets/interventions/search. */
export interface InterventionPage {
  content: Intervention[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
