import { Pipe, PipeTransform } from '@angular/core';
import { ProfileSegment, ProfileStep, profileFromSteps } from './session-profile.model';

/**
 * Pas d'une séance → morceaux du profil. Pipe pur : recalculé seulement quand la liste change,
 * pas à chaque rendu d'un calendrier qui affiche cinquante séances.
 */
@Pipe({ name: 'sessionProfile', standalone: true, pure: true })
export class SessionProfilePipe implements PipeTransform {
  transform(steps: readonly ProfileStep[] | null | undefined): ProfileSegment[] {
    return profileFromSteps(steps);
  }
}
