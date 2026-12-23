/**
 * La demande commencée sur la page d'un coach, le temps de créer son compte.
 *
 * <p>Gardée dans l'onglet et nulle part ailleurs : ce texte parle souvent d'une blessure, il n'a
 * rien à faire dans l'adresse de la page ni dans un stockage qui survit à la visite.</p>
 */
export interface RequestDraft {
  slug: string;
  offerId: string | null;
  message: string;
}

const KEY = 'darilab.demande';

export function saveRequestDraft(draft: RequestDraft): void {
  try {
    sessionStorage.setItem(KEY, JSON.stringify(draft));
  } catch {
    // Stockage refusé : le visiteur réécrira son message à l'étape suivante.
  }
}

/** La demande commencée chez ce coach, ou rien : celle d'un autre coach ne se recycle pas. */
export function readRequestDraft(slug: string): RequestDraft | null {
  try {
    const draft = JSON.parse(sessionStorage.getItem(KEY) ?? 'null') as RequestDraft | null;
    return draft?.slug === slug ? draft : null;
  } catch {
    return null;
  }
}

export function clearRequestDraft(): void {
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    // Rien à effacer.
  }
}
