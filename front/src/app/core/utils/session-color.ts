import { WORKOUT_TYPE_META, WorkoutType } from '../models/workout.model';

/**
 * Palette proposée au coach pour colorer ses séances. Dix teintes franches, lisibles en clair
 * comme en sombre, et assez éloignées pour se distinguer d'un coup d'œil sur une carte de
 * calendrier de 80 px. Pas de sélecteur libre : un code couleur se lit parce qu'il est court.
 */
export const SESSION_COLORS: { value: string; label: string }[] = [
  { value: '#64748b', label: 'Ardoise' },
  { value: '#16a34a', label: 'Vert' },
  { value: '#0d9488', label: 'Turquoise' },
  { value: '#0284c7', label: 'Bleu' },
  { value: '#4f46e5', label: 'Indigo' },
  { value: '#8b5cf6', label: 'Violet' },
  { value: '#db2777', label: 'Rose' },
  { value: '#dc2626', label: 'Rouge' },
  { value: '#ea580c', label: 'Orange' },
  { value: '#ca8a04', label: 'Jaune' },
];

/**
 * Couleur d'une séance à l'écran : celle choisie par le coach, sinon celle de son type (le
 * comportement d'avant, pour toutes les séances jamais recolorées).
 */
export function workoutColor(w: { type: WorkoutType; color?: string | null }): string {
  return w.color || WORKOUT_TYPE_META[w.type].color;
}
