import { CoachAlert } from '../services/coach-dashboard.service';

/** Un athlète à voir : sa raison principale, le geste qu'elle appelle, et ce qu'il y a d'autre. */
export interface AlertGroup {
  athleteId: string;
  athleteName: string;
  main: CoachAlert;
  others: CoachAlert[];
}

/**
 * Une ligne par athlète. Le serveur envoie une alerte par motif, déjà triées par urgence : un
 * athlète fatigué, chargé et silencieux occupait trois cartes et passait pour trois personnes.
 */
export function groupAlerts(alerts: CoachAlert[]): AlertGroup[] {
  const groups = new Map<string, AlertGroup>();
  for (const a of alerts) {
    const g = groups.get(a.athleteId);
    if (g) g.others.push(a);
    else groups.set(a.athleteId, { athleteId: a.athleteId, athleteName: a.athleteName, main: a, others: [] });
  }
  return [...groups.values()];
}
