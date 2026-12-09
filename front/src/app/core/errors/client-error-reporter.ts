import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ErrorHandler, Injector } from '@angular/core';
import { Router } from '@angular/router';
import { environment } from '../../../environments/environment';
import { AuthService } from '../services/auth.service';
import { UsageTrackerService } from '../services/usage-tracker.service';

/**
 * Remonte au back-office les erreurs JavaScript non rattrapées, puis passe la main au gestionnaire
 * suivant (Sentry quand il est configuré, celui d'Angular sinon).
 *
 * <p><b>Pourquoi, alors que Sentry existe.</b> Sentry n'est actif que si un DSN est posé, et son
 * tableau vit ailleurs. Le journal d'erreurs du back-office est la file où l'on <i>traite</i> :
 * à traiter, résolue, ignorée — avec les erreurs serveur au même endroit.</p>
 *
 * <p><b>Ce qui n'est pas remonté.</b> Les réponses HTTP en erreur (le serveur a déjà consigné ses
 * 500 ; une 4xx est une réponse, pas un défaut du front), les visiteurs non connectés, les
 * sessions empruntées. Au plus dix envois par onglet, et une même erreur une seule fois : un
 * écran qui lève en boucle ne doit pas saturer le réseau de l'utilisateur.</p>
 *
 * <p>L'injecteur est lu au moment de l'envoi, pas à la construction : le gestionnaire d'erreurs
 * se construit avant `HttpClient`, et l'exiger d'emblée créerait une dépendance circulaire.</p>
 */
export class ClientErrorReporter implements ErrorHandler {
  private static readonly MAX_PER_TAB = 10;
  private readonly sent = new Set<string>();

  constructor(
    private readonly delegate: ErrorHandler,
    private readonly injector: Injector,
  ) {}

  handleError(error: unknown): void {
    try {
      this.report(error);
    } catch {
      // Le signalement ne doit jamais masquer l'erreur qu'il signale.
    }
    this.delegate.handleError(error);
  }

  private report(error: unknown): void {
    const original = (error as { rejection?: unknown })?.rejection ?? error;
    if (original instanceof HttpErrorResponse) return;
    if (this.sent.size >= ClientErrorReporter.MAX_PER_TAB) return;

    const auth = this.injector.get(AuthService, null);
    if (!auth?.isAuthenticated() || auth.isImpersonating()) return;

    const err = original instanceof Error ? original : null;
    const name = (err?.name || 'Error').slice(0, 120);
    const message = (err?.message || String(original ?? '')).slice(0, 1000);
    const key = `${name}|${message}`;
    if (this.sent.has(key)) return;
    this.sent.add(key);

    const router = this.injector.get(Router, null);
    const route = router
      ? UsageTrackerService.routePattern(router.routerState.snapshot.root)
      : null;
    this.injector
      .get(HttpClient)
      .post<void>(`${environment.apiUrl}/usage/client-errors`, {
        name,
        message,
        stack: (err?.stack || '').slice(0, 8000) || null,
        route,
        appVersion: environment.appVersion,
      })
      .subscribe({ error: () => undefined });
  }
}
