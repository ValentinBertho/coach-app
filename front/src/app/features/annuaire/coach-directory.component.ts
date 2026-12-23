import {
  ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal,
} from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import {
  CoachDirectoryService,
  CoachFacets,
  CoachSummary,
  DIRECTORY_SORTS,
  DirectoryFilters,
  DirectorySort,
  FacetValue,
} from '../../core/services/coach-directory.service';
import { AuthService } from '../../core/services/auth.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { SessionProfileComponent } from '../../shared/components/session-profile/session-profile.component';
import { profileDurationLabel } from '../../shared/components/session-profile/session-profile.model';
import { LogoComponent } from '../../shared/components/logo/logo.component';

/**
 * L'annuaire des coachs, vu par un visiteur qui n'a pas de compte.
 *
 * <h2>Le problème que cet écran doit éviter</h2>
 *
 * <p>L'ouverture est prévue à dix coachs. Croisés avec discipline, spécialité, langue, ville et
 * distanciel, la plupart des combinaisons rendent zéro — et une liste vide fait conclure au
 * visiteur que la <b>plateforme</b> est vide, pas que son filtre est trop étroit. C'est la pire
 * première impression possible, et elle est irrattrapable : il ne revient pas.</p>
 *
 * <p>Deux garde-fous, et ils sont la raison d'être de la moitié de ce composant :</p>
 * <ol>
 *   <li>chaque filtre porte son <b>nombre de coachs</b> et se désactive quand il rendrait zéro —
 *       on ne propose jamais un chemin qui ne mène nulle part ;</li>
 *   <li>quand une recherche ne rend rien malgré tout (une <em>combinaison</em> peut être vide sans
 *       qu'aucun filtre ne le soit), l'écran montre les coachs qui prennent des athlètes <b>en
 *       disant pourquoi</b>, plutôt qu'un vide.</li>
 * </ol>
 */
@Component({
  selector: 'app-coach-directory',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, IconComponent, LogoComponent, SessionProfileComponent],
  template: `
    <main class="dir">
      <header class="dir__head">
        <a routerLink="/" class="dir__brand" aria-label="Darilab, accueil">
          <app-logo [size]="36" [showText]="true" />
        </a>
        <!-- Même logique que l'accueil : un utilisateur connecté retourne à son espace, on ne lui
             propose pas de se connecter une seconde fois. -->
        @if (isAuthenticated()) {
          <a [routerLink]="home()" class="btn btn-primary btn-sm">Mon espace</a>
        } @else {
          <a routerLink="/login" class="btn btn-ghost btn-sm">Connexion</a>
        }
      </header>

      <section class="dir__hero">
        <h1 class="display-md">Trouver un coach</h1>
        <p class="lead">
          Des coachs de course à pied et de préparation physique, avec leurs spécialités et leurs
          tarifs. Vous choisissez, vous demandez ; c'est le coach qui accepte.
        </p>
      </section>

      <!-- La recherche libre vit hors du bloc des facettes : elle doit rester utilisable même
           quand celles-ci n'ont pas pu être chargées. -->
      <form class="dir__search" role="search" (submit)="$event.preventDefault(); searchNow()">
        <label class="sr-only" for="dir-q">Rechercher un coach</label>
        <app-icon name="search" [size]="18" />
        <input id="dir-q" type="search" class="dir__search-input" autocomplete="off"
               placeholder="Un nom, une ville, une spécialité…" maxlength="80"
               [value]="filters().q ?? ''" (input)="onQuery($any($event.target).value)" />
      </form>

      @if (facets(); as f) {
        <section class="dir__filters" aria-label="Filtres">
          <div class="dir__filter-row">
            <span class="dir__legend">Spécialité</span>
            <div class="dir__chips">
              @for (s of f.specialties; track s.value) {
                <button type="button" class="dir__chip"
                        [class.selected]="filters().specialty === s.value"
                        [disabled]="s.count === 0"
                        [attr.aria-pressed]="filters().specialty === s.value"
                        [title]="chipTitle(s)"
                        (click)="toggleFilter('specialty', s.value)">
                  {{ s.label }} <span class="dir__count">{{ s.count }}</span>
                </button>
              }
            </div>
          </div>

          @if (f.languages.length > 1) {
            <div class="dir__filter-row">
              <span class="dir__legend">Langue</span>
              <div class="dir__chips">
                @for (l of f.languages; track l.value) {
                  <button type="button" class="dir__chip"
                          [class.selected]="filters().language === l.value"
                          [attr.aria-pressed]="filters().language === l.value"
                          (click)="toggleFilter('language', l.value)">
                    {{ l.label }} <span class="dir__count">{{ l.count }}</span>
                  </button>
                }
              </div>
            </div>
          }

          @if (f.cities.length > 1) {
            <div class="dir__filter-row">
              <span class="dir__legend">Ville</span>
              <div class="dir__chips">
                @for (c of f.cities; track c.value) {
                  <button type="button" class="dir__chip"
                          [class.selected]="filters().city === c.value"
                          [attr.aria-pressed]="filters().city === c.value"
                          (click)="toggleFilter('city', c.value)">
                    {{ c.label }} <span class="dir__count">{{ c.count }}</span>
                  </button>
                }
              </div>
            </div>
          }

          @if (hasFilters()) {
            <button type="button" class="btn btn-ghost btn-sm dir__clear" (click)="clearFilters()">
              Tout afficher ({{ f.total }})
            </button>
          }
        </section>
      }

      @if (loading()) {
        <p class="dir__loading">Recherche…</p>
      } @else {
        <!-- Le repli. Il ne se confond jamais avec un résultat : l'écran dit d'abord que la
             recherche n'a rien donné, et seulement ensuite ce qu'il propose à la place. -->
        @if (empty()) {
          <div class="card dir__empty">
            <app-icon name="search" [size]="28" />
            <div>
              <strong>Aucun coach ne correspond à cette recherche.</strong>
              <p class="field-hint">
                Nous démarrons : l'annuaire compte encore peu de coachs. Voici ceux qui prennent
                des athlètes en ce moment.
              </p>
            </div>
            <button type="button" class="btn btn-secondary btn-sm" (click)="clearFilters()">
              Effacer la recherche
            </button>
          </div>
        }

        @if (results().length) {
          <div class="dir__bar">
            <p class="dir__total" aria-live="polite">{{ totalLabel() }}</p>
            <label class="dir__sort">
              <span>Trier par</span>
              <select class="dir__sort-select" [value]="sort()"
                      (change)="setSort($any($event.target).value)">
                @for (o of sorts; track o.value) {
                  <option [value]="o.value" [selected]="o.value === sort()">{{ o.label }}</option>
                }
              </select>
            </label>
          </div>
        }

        @if (visible().length) {
          <ul class="dir__grid">
            @for (c of visible(); track c.slug) {
              <li class="card dir__card">
                <a [routerLink]="['/coachs', c.slug]" class="dir__card-link">
                  <!-- La même silhouette que sur sa page : on reconnaît un coach à ce qu'il fait courir. -->
                  @if (c.signatureSession; as s) {
                    <div class="dir__session">
                      <p><strong>{{ s.name }}</strong><span>{{ duration(s.durationS) }}</span></p>
                      <app-session-profile [segments]="s.segments" [compact]="true" />
                    </div>
                  }
                  <div class="dir__who">
                  <div class="dir__avatar">
                    @if (photo(c); as src) {
                      <img [src]="src" [alt]="'Photo de ' + c.name" loading="lazy" />
                    } @else {
                      <app-icon name="user" [size]="28" />
                    }
                  </div>
                  <div class="dir__body">
                    <strong class="dir__name">{{ c.name }}</strong>
                    @if (c.headline) { <p class="dir__headline">{{ c.headline }}</p> }
                    <p class="dir__meta">
                      @if (c.city) { {{ c.city }} }
                      @if (c.city && c.remote) { · }
                      @if (c.remote) { à distance }
                      @if (c.experienceYears) { · {{ c.experienceYears }} ans d'expérience }
                    </p>
                    @if (c.specialtyLabels.length) {
                      <p class="dir__tags">
                        @for (s of c.specialtyLabels.slice(0, 3); track s) {
                          <span class="badge badge-neutral">{{ s }}</span>
                        }
                      </p>
                    }
                    <p class="dir__price">
                      {{ price(c) ?? 'Tarif sur demande' }}
                      @if (!c.acceptingAthletes) {
                        <span class="badge badge-neutral">Ne prend plus d'athlètes</span>
                      }
                    </p>
                  </div>
                  </div>
                </a>
              </li>
            }
          </ul>
          @if (!empty() && results().length < total()) {
            <div class="dir__more">
              <button type="button" class="btn btn-secondary" [disabled]="loadingMore()"
                      (click)="loadMore()">
                {{ loadingMore() ? 'Chargement…' : 'Voir plus de coachs' }}
              </button>
            </div>
          }
        } @else if (!empty()) {
          <div class="card dir__empty">
            <app-icon name="inbox" [size]="28" />
            <div>
              <strong>L'annuaire ouvre bientôt.</strong>
              <p class="field-hint">Aucun coach n'y est encore publié.</p>
            </div>
          </div>
        }
      }
    </main>
  `,
  styles: [`
    .dir { max-width: 1040px; margin: 0 auto; padding: var(--sp-5) var(--sp-4) var(--sp-12); }
    .dir__head { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--sp-8); }
    .dir__brand { text-decoration: none; }
    .dir__hero { margin-bottom: var(--sp-8); }
    .dir__hero .lead { color: var(--ink-2); max-width: 60ch; }
    .dir__search { display: flex; align-items: center; gap: var(--sp-2); padding: 0 var(--sp-4); margin-bottom: var(--sp-5); border: 1px solid var(--hairline); border-radius: var(--radius-full); background: var(--paper); color: var(--ink-3); max-width: 560px; }
    .dir__search:focus-within { border-color: var(--primary); box-shadow: 0 0 0 3px var(--primary-wash); }
    .dir__search-input { flex: 1; min-width: 0; border: 0; outline: 0; background: transparent; color: var(--ink); font: inherit; font-size: var(--text-md, 1rem); padding: var(--sp-3) 0; min-height: 44px; }
    .dir__bar { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-3); flex-wrap: wrap; margin-bottom: var(--sp-3); }
    .dir__total { margin: 0; color: var(--ink-2); font-size: var(--text-sm); }
    .dir__sort { display: inline-flex; align-items: center; gap: var(--sp-2); color: var(--ink-3); font-size: var(--text-sm); }
    .dir__sort-select { border: 1px solid var(--hairline); border-radius: var(--radius-md); background: var(--paper); color: var(--ink); font: inherit; font-size: var(--text-sm); padding: var(--sp-2) var(--sp-3); min-height: 36px; }
    .dir__more { display: flex; justify-content: center; margin-top: var(--sp-5); }
    .dir__filters { display: flex; flex-direction: column; gap: var(--sp-4); margin-bottom: var(--sp-6); }
    .dir__legend { display: block; font-size: var(--text-2xs); font-weight: 700; text-transform: uppercase; letter-spacing: 0.03em; color: var(--ink-3); margin-bottom: var(--sp-2); }
    .dir__chips { display: flex; flex-wrap: wrap; gap: var(--sp-2); }
    .dir__chip { display: inline-flex; align-items: center; gap: var(--sp-2); padding: var(--sp-2) var(--sp-3); border: 1px solid var(--hairline); border-radius: var(--radius-full); background: var(--paper); color: var(--ink-2); font: inherit; font-size: var(--text-sm); cursor: pointer; min-height: 36px; }
    .dir__chip:hover:not(:disabled) { border-color: var(--primary-light); }
    .dir__chip.selected { border-color: var(--primary); background: var(--primary-wash); color: var(--primary); font-weight: 600; }
    /* Grisé et non masqué : une facette qui disparaît laisse croire qu'elle n'existe pas. */
    .dir__chip:disabled { opacity: 0.45; cursor: not-allowed; }
    .dir__count { font-family: var(--font-mono); font-size: var(--text-2xs); color: var(--ink-3); }
    .dir__chip.selected .dir__count { color: var(--primary); }
    .dir__clear { align-self: flex-start; }
    .dir__loading { color: var(--ink-3); padding: var(--sp-6) 0; }
    .dir__empty { display: flex; align-items: center; gap: var(--sp-4); padding: var(--sp-5); margin-bottom: var(--sp-5); flex-wrap: wrap; }
    .dir__empty > div { flex: 1; min-width: 220px; }
    .dir__empty p { margin: var(--sp-1) 0 0; }
    .dir__grid { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: var(--sp-3); }
    .dir__card { padding: 0; overflow: hidden; }
    .dir__card-link { display: flex; flex-direction: column; height: 100%; text-decoration: none; color: inherit; }
    .dir__who { display: flex; gap: var(--sp-4); padding: var(--sp-4); }
    .dir__session { padding-top: var(--sp-3); background: var(--night); color: var(--night-text); --profile-h: 56px; }
    .dir__session p { display: flex; align-items: baseline; justify-content: space-between; gap: var(--sp-3); margin: 0 0 var(--sp-3); padding: 0 var(--sp-4); }
    .dir__session strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 600; }
    .dir__session span { flex: none; color: var(--night-text-2); font-size: var(--text-sm); font-variant-numeric: tabular-nums; }
    .dir__card-link:hover { background: var(--primary-wash); }
    .dir__avatar { flex: 0 0 auto; width: 72px; height: 72px; border-radius: var(--radius-lg); background: var(--paper-sunk); display: flex; align-items: center; justify-content: center; overflow: hidden; color: var(--ink-4); }
    .dir__avatar img { width: 100%; height: 100%; object-fit: cover; }
    .dir__body { min-width: 0; flex: 1; }
    .dir__name { display: block; font-size: var(--text-lg); color: var(--ink); }
    .dir__headline { margin: 2px 0 var(--sp-2); color: var(--ink-2); font-size: var(--text-sm); }
    .dir__meta { margin: 0 0 var(--sp-2); color: var(--ink-3); font-size: var(--text-xs); }
    .dir__tags { display: flex; flex-wrap: wrap; gap: var(--sp-1); margin: 0 0 var(--sp-2); }
    .dir__price { margin: 0; font-size: var(--text-sm); color: var(--ink); display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
  `],
})
export class CoachDirectoryComponent implements OnInit {
  private readonly service = inject(CoachDirectoryService);
  private readonly title = inject(Title);
  private readonly meta = inject(Meta);
  private readonly destroyRef = inject(DestroyRef);
  private readonly auth = inject(AuthService);

  readonly isAuthenticated = this.auth.isAuthenticated;
  readonly home = computed(() => this.auth.homeRoute());

  readonly sorts = DIRECTORY_SORTS;
  readonly sort = signal<DirectorySort>('DEFAULT');
  /** Le nombre de coachs que la recherche rend en tout, au-delà de la page chargée. */
  readonly total = signal(0);
  readonly loadingMore = signal(false);
  private page = 0;
  private queryTimer: ReturnType<typeof setTimeout> | null = null;
  /** Numérote les recherches : une réponse en retard ne doit pas écraser la plus récente. */
  private searchSeq = 0;

  readonly facets = signal<CoachFacets | null>(null);
  readonly results = signal<CoachSummary[]>([]);
  readonly suggestions = signal<CoachSummary[]>([]);
  readonly loading = signal(true);
  readonly filters = signal<DirectoryFilters>({});

  /** La recherche n'a rien rendu alors qu'un filtre est posé : c'est le cas du repli. */
  readonly empty = computed(() => this.hasFilters() && this.results().length === 0);

  /** Les résultats, ou le repli — jamais les deux mélangés. */
  readonly visible = computed(() => (this.empty() ? this.suggestions() : this.results()));

  readonly hasFilters = computed(() =>
    Object.values(this.filters()).some((v) => v !== null && v !== undefined && v !== ''));

  ngOnInit(): void {
    // Cf. la note de la fiche coach : ces balises servent les robots qui exécutent le JavaScript,
    // pas les aperçus de partage. Elles ne remplacent pas un pré-rendu.
    this.title.setTitle('Trouver un coach de course à pied — Darilab');
    this.meta.updateTag({
      name: 'description',
      content: 'Des coachs de course à pied et de préparation physique, avec leurs spécialités et '
        + "leurs tarifs. Vous choisissez, vous demandez ; c'est le coach qui accepte.",
    });
    // Sans facettes, l'annuaire reste utilisable : les filtres ne s'affichent simplement pas. Une
    // erreur non traitée ici faisait aussi échouer le pré-rendu quand l'API est injoignable.
    this.service.facets().subscribe({ next: (f) => this.facets.set(f), error: () => this.facets.set(null) });
    this.load();
    this.destroyRef.onDestroy(() => {
      if (this.queryTimer) clearTimeout(this.queryTimer);
    });
  }

  toggleFilter(key: keyof DirectoryFilters, value: string): void {
    const current = this.filters();
    this.filters.set({ ...current, [key]: current[key] === value ? null : value });
    this.load();
  }

  clearFilters(): void {
    this.filters.set({});
    this.load();
  }

  /**
   * La saisie libre, avec un court délai : une requête par lettre tapée userait pour rien le
   * plafonnement propre à l'annuaire.
   */
  onQuery(value: string): void {
    this.filters.set({ ...this.filters(), q: value.trim() ? value : null });
    if (this.queryTimer) clearTimeout(this.queryTimer);
    this.queryTimer = setTimeout(() => this.load(), 300);
  }

  /** Entrée : on n'attend pas le délai. */
  searchNow(): void {
    if (this.queryTimer) clearTimeout(this.queryTimer);
    this.queryTimer = null;
    this.load();
  }

  setSort(value: DirectorySort): void {
    this.sort.set(value);
    this.load();
  }

  totalLabel(): string {
    const n = this.total();
    return n > 1 ? `${n} coachs` : `${n} coach`;
  }

  loadMore(): void {
    const seq = this.searchSeq;
    this.loadingMore.set(true);
    this.service.search(this.filters(), this.page + 1, 12, this.sort()).subscribe({
      next: (page) => {
        if (seq !== this.searchSeq) return;
        this.page = page.page;
        this.results.set([...this.results(), ...page.content]);
        this.total.set(page.totalElements);
        this.loadingMore.set(false);
      },
      error: () => this.loadingMore.set(false),
    });
  }

  /** Ce que dit un filtre désactivé : pourquoi il l'est, et non qu'il n'existe pas. */
  chipTitle(f: FacetValue): string {
    return f.count === 0 ? `Aucun coach sur « ${f.label} » pour l'instant` : `${f.count} coach(s)`;
  }

  photo(c: CoachSummary): string | null {
    return this.service.photoSrc(c.photoUrl);
  }

  duration(seconds: number): string {
    return profileDurationLabel(seconds);
  }

  price(c: CoachSummary): string | null {
    return this.service.fromPrice(c.fromMonthlyCents);
  }

  private load(): void {
    const seq = ++this.searchSeq;
    this.page = 0;
    this.loading.set(true);
    this.loadingMore.set(false);
    this.service.search(this.filters(), 0, 12, this.sort()).subscribe({
      next: (page) => {
        if (seq !== this.searchSeq) return;
        this.results.set(page.content);
        this.total.set(page.totalElements);
        this.loading.set(false);
        // Le repli n'est chargé que s'il va servir : une requête de plus sur chaque recherche
        // fructueuse n'apporterait rien.
        if (page.content.length === 0 && this.hasFilters() && this.suggestions().length === 0) {
          this.service.suggestions().subscribe({
            next: (s) => this.suggestions.set(s.content),
            error: () => this.suggestions.set([]),
          });
        }
      },
      error: () => {
        if (seq !== this.searchSeq) return;
        this.results.set([]);
        this.total.set(0);
        this.loading.set(false);
      },
    });
  }
}
