/**
 * Libellé lisible d'un modèle de route, pour les écrans de pilotage.
 *
 * <p>Le serveur ne connaît que des modèles (`/app/athletes/:athleteId/zones`). On les traduit
 * segment par segment ; un segment inconnu reste tel quel plutôt que d'être deviné.</p>
 */
const SEGMENTS: Record<string, string> = {
  app: 'Coach',
  athlete: 'Athlète',
  admin: 'Admin',
  journee: 'Ma journée',
  today: "Aujourd'hui",
  athletes: 'Athlètes',
  new: 'Nouveau',
  edit: 'Modifier',
  calendar: 'Calendrier',
  messages: 'Messages',
  library: 'Bibliothèque',
  course: 'Course',
  strength: 'Renfo',
  drills: 'Éducatifs',
  templates: 'Modèles',
  structure: 'Structure',
  sessions: 'Séances',
  groups: 'Groupes',
  analytics: 'Analyse',
  activities: 'Sorties',
  map: 'Carte',
  workouts: 'Séance',
  pp: 'Prépa physique',
  scheduled: 'Planifiée',
  session: 'Séance',
  club: 'Club',
  demandes: 'Demandes',
  help: 'Aide',
  aide: 'Aide',
  history: 'Historique',
  invitations: 'Invitations',
  lactate: 'Lactate',
  load: 'Charge',
  notifications: 'Notifications',
  performances: 'Performances',
  profile: 'Profil',
  programme: 'Programme',
  progress: 'Progrès',
  races: 'Courses',
  resume: 'Résumé',
  settings: 'Réglages',
  sync: 'Montres',
  tests: 'Tests',
  'training-zones': 'Zones',
  zones: 'Zones',
  vitrine: 'Ma fiche publique',
  coachs: 'Annuaire coachs',
  'not-found': 'Page introuvable',
};

export function routeLabel(route: string): string {
  const parts = route.split('/').filter((p) => p && !p.startsWith(':'));
  if (parts.length === 0) return 'Accueil';
  if (parts.length === 1) return `${SEGMENTS[parts[0]] ?? parts[0]} › Accueil`;
  return parts.map((p) => SEGMENTS[p] ?? p).join(' › ');
}

/** Espace d'un écran : `app` est l'espace coach, `athlete` celui de l'athlète. */
export function routeSpace(route: string): 'coach' | 'athlete' | 'other' {
  const first = route.split('/').filter(Boolean)[0];
  if (first === 'app') return 'coach';
  if (first === 'athlete') return 'athlete';
  return 'other';
}

/** « 1 h 12 », « 4 min », « 35 s ». */
export function formatDuration(seconds: number): string {
  if (seconds < 60) return `${Math.round(seconds)} s`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m ? `${h} h ${m.toString().padStart(2, '0')}` : `${h} h`;
}
