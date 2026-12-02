const PREFIX = 'aquaops.notifications.read.';
const MAX_KEYS = 2000;

/**
 * État de lecture enregistré dans ce navigateur, par utilisateur. Le service des notifications ne gère pas
 * encore l'état « lu » : cette classe est le seul point à remplacer quand il le fera (même interface).
 * Le stockage peut être indisponible (navigation privée, quota) : dans ce cas l'état reste en mémoire.
 */
export function loadReadKeys(user: string, storage: Storage | null = safeStorage()): Set<string> {
  try {
    const raw = storage?.getItem(PREFIX + user);
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    return new Set(Array.isArray(parsed) ? parsed.filter((k): k is string => typeof k === 'string') : []);
  } catch {
    return new Set();
  }
}

export function saveReadKeys(user: string, keys: ReadonlySet<string>, storage: Storage | null = safeStorage()): void {
  try {
    // On garde les plus récents : le Set conserve l'ordre d'insertion.
    storage?.setItem(PREFIX + user, JSON.stringify([...keys].slice(-MAX_KEYS)));
  } catch {
    /* stockage indisponible : l'état de lecture reste valable pour la session */
  }
}

function safeStorage(): Storage | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage;
  } catch {
    return null;
  }
}
