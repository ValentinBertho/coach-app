import { HttpClient } from '@angular/common/http';
import { Injectable, NgZone, inject } from '@angular/core';
import { ActivatedRouteSnapshot, NavigationEnd, Router } from '@angular/router';
import { filter } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';

/** Un écran : secondes actives et arrivées depuis le dernier envoi. */
interface Bucket {
  seconds: number;
  views: number;
}

/**
 * Mesure le temps actif passé sur chaque écran, pour le hub de pilotage du back-office.
 *
 * <h2>Ce qui est mesuré, et ce qui ne l'est pas</h2>
 *
 * <ul>
 *   <li>Le <b>modèle</b> de route (`/coach/athletes/:id`), jamais l'URL : aucun identifiant
 *       d'athlète ni de séance ne quitte le navigateur par ce canal.</li>
 *   <li>Du temps <b>actif</b> : onglet visible ET interaction (clic, touche, défilement) dans les
 *       deux dernières minutes. Un onglet oublié ouvert ne compte pas.</li>
 *   <li>Rien n'est écrit dans le navigateur (ni cookie ni stockage) : le compteur vit en mémoire
 *       et part au serveur toutes les minutes, ou quand l'onglet passe en arrière-plan.</li>
 *   <li>Ni les comptes d'administration ni les sessions empruntées : le serveur les écarte aussi,
 *       mais inutile d'envoyer ce qui sera jeté.</li>
 * </ul>
 *
 * <p>Un envoi qui échoue est perdu sans bruit : une mesure d'usage ne doit jamais gêner
 * l'utilisateur, ni afficher d'erreur.</p>
 */
@Injectable({ providedIn: 'root' })
export class UsageTrackerService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly zone = inject(NgZone);

  /** Pas de l'horloge : chaque tic actif ajoute ce nombre de secondes à l'écran courant. */
  static readonly TICK_SECONDS = 5;
  /** Sans interaction depuis ce délai, on cesse de compter. */
  static readonly IDLE_MS = 2 * 60 * 1000;
  static readonly FLUSH_MS = 60 * 1000;

  private buckets = new Map<string, Bucket>();
  private current: string | null = null;
  private lastInteraction = Date.now();
  private started = false;

  /** À appeler une fois, dans le navigateur. */
  init(): void {
    if (this.started) return;
    this.started = true;

    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe(() => {
        this.current = UsageTrackerService.routePattern(this.router.routerState.snapshot.root);
        this.bucket(this.current).views += 1;
        this.lastInteraction = Date.now();
      });

    const touch = () => (this.lastInteraction = Date.now());
    // Hors zone Angular : ces écouteurs et ces minuteries ne doivent déclencher aucune détection
    // de changements — ils tournent toutes les cinq secondes sur chaque écran.
    this.zone.runOutsideAngular(() => {
      for (const type of ['pointerdown', 'keydown', 'touchstart', 'wheel']) {
        window.addEventListener(type, touch, { passive: true, capture: true });
      }
      window.addEventListener('scroll', touch, { passive: true, capture: true });
      setInterval(() => this.tick(), UsageTrackerService.TICK_SECONDS * 1000);
      setInterval(() => this.flush(), UsageTrackerService.FLUSH_MS);
      document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'hidden') this.flush();
      });
    });
  }

  private tick(): void {
    if (!this.current || document.visibilityState !== 'visible') return;
    if (Date.now() - this.lastInteraction > UsageTrackerService.IDLE_MS) return;
    this.bucket(this.current).seconds += UsageTrackerService.TICK_SECONDS;
  }

  private bucket(route: string): Bucket {
    let b = this.buckets.get(route);
    if (!b) {
      b = { seconds: 0, views: 0 };
      this.buckets.set(route, b);
    }
    return b;
  }

  private measured(): boolean {
    const user = this.auth.currentUser();
    return (
      this.auth.isAuthenticated() &&
      !!user &&
      user.role !== 'PLATFORM_ADMIN' &&
      !this.auth.isImpersonating()
    );
  }

  flush(): void {
    if (this.buckets.size === 0) return;
    const entries = [...this.buckets.entries()]
      .filter(([, b]) => b.seconds > 0 || b.views > 0)
      .map(([route, b]) => ({
        route,
        seconds: Math.min(b.seconds, 3600),
        views: Math.min(b.views, 200),
      }))
      .slice(0, 40);
    this.buckets = new Map();
    // Écrans publics, compte d'administration, session empruntée : on oublie, sans rien envoyer.
    if (entries.length === 0 || !this.measured()) return;
    this.http
      .post<void>(`${environment.apiUrl}/usage/pages`, { entries })
      .subscribe({ error: () => undefined });
  }

  /**
   * Modèle de route de l'écran affiché : les `path` déclarés, segment par segment, en suivant la
   * branche active. `/coach/athletes/:id/zones`, jamais `/coach/athletes/3f2…/zones`.
   */
  static routePattern(root: ActivatedRouteSnapshot): string {
    const parts: string[] = [];
    let node: ActivatedRouteSnapshot | null = root;
    while (node) {
      const path = node.routeConfig?.path;
      if (path) parts.push(path);
      node = node.firstChild;
    }
    const pattern = '/' + parts.join('/');
    // Le serveur n'accepte que lettres, chiffres, « / : _ - » : le joker « ** » devient un mot.
    return pattern.replace(/\*\*/g, 'not-found').replace(/[^A-Za-z0-9/:_-]/g, '').slice(0, 160);
  }
}
