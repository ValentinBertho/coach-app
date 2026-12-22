import { computed, signal } from '@angular/core';
import { Observable, map, tap } from 'rxjs';
import { namesLabel } from '../utils/group-session';
import {
  GroupEdit,
  GroupSessionService,
  SessionContent,
} from './group-session.service';
import { UndoStackService } from './undo-stack.service';

/**
 * Modification d'une séance pour tout le groupe, commune aux éditeurs course et renforcement.
 *
 * <p>L'éditeur montre une copie — celle de l'athlète de référence — et l'enregistrement porte sur
 * toutes. L'annulation est remise au calendrier, où le coach revient et voit l'effet.</p>
 */
export class GroupEditing {
  readonly edit = signal<GroupEdit | null>(null);
  /** Remplacer aussi les versions adaptées à la main ? Jamais sans que le coach le demande. */
  readonly includeAdapted = signal(false);

  readonly count = computed(() => {
    const e = this.edit();
    if (!e) return 0;
    return e.same.length + (this.includeAdapted() ? e.adapted.length : 0);
  });

  constructor(
    private readonly sessions: GroupSessionService,
    private readonly undo: UndoStackService,
  ) {}

  open(
    groupId: string,
    date: string,
    kind: 'course' | 'strength',
    sessionId: string,
  ): Observable<SessionContent> {
    return this.sessions.open(groupId, date, kind, sessionId).pipe(
      tap((e) => this.edit.set(e)),
      // Copie : les éditeurs retouchent les blocs en place, et l'original sert à voir ce qui change.
      map((e) => structuredClone(e.reference.content)),
    );
  }

  /** Enregistre chez chacun. Échoue seulement si rien n'est passé ; sinon le bilan nomme les refus. */
  save(next: SessionContent): Observable<unknown> {
    const e = this.edit();
    if (!e) throw new Error('Séance de groupe non chargée');
    const content = { ...next, title: next.title.trim() || e.reference.content.title };
    return this.sessions.apply(e, content, this.includeAdapted()).pipe(
      tap((r) => {
        if (!r.command) throw new Error('Aucune séance modifiée');
        const n = r.done.length;
        this.undo.handOver(
          r.command,
          `« ${content.title} » modifiée pour ${n} athlète${n > 1 ? 's' : ''}` +
            (r.failed.length
              ? `, pas chez ${namesLabel(r.failed.map((m) => m.name))}`
              : ''),
        );
      }),
    );
  }
}
