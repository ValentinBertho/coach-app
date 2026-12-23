import {
  ChangeDetectionStrategy, Component, ElementRef, OnInit, computed, effect, inject, signal, viewChild,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Meta, Title } from '@angular/platform-browser';
import { AuthService } from '../../core/services/auth.service';
import { CoachingRequestService } from '../../core/services/coaching-request.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { ToastService } from '../../core/services/toast.service';
import { CoachDetail, CoachDirectoryService, REPORT_REASONS } from '../../core/services/coach-directory.service';
import { CoachCertification, CoachOffer, filledLinks } from '../../core/services/coach-profile.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { LogoComponent } from '../../shared/components/logo/logo.component';
import { SessionProfileComponent } from '../../shared/components/session-profile/session-profile.component';
import { profileDurationLabel } from '../../shared/components/session-profile/session-profile.model';
import { clearRequestDraft, readRequestDraft, saveRequestDraft } from '../../core/utils/request-draft';
import { FormTrap, FormTrapComponent } from '../../shared/forms/form-trap';

/** Les langues de l'annuaire, écrites en toutes lettres. */
const LANGUAGES: Record<string, string> = {
  fr: 'français', en: 'anglais', es: 'espagnol', de: 'allemand', it: 'italien', pt: 'portugais',
};

/** En dessous, une demande ne dit rien : c'est aussi le seuil du serveur. */
const MIN_MESSAGE = 20;

/**
 * La page publique d'un coach.
 *
 * <p>Sa couverture est la séance qu'il donne le plus : ce qu'aucune autre page de coach ne montre,
 * et ce qui fait que deux pages ne se ressemblent pas. Un coach sans séance dessinable garde la même
 * couverture, sans le dessin.</p>
 *
 * <p>C'est la page sur laquelle un athlète décide de confier son entraînement à quelqu'un. Elle
 * doit donc dire deux choses sans détour : ce que ce coach propose et à quel prix, et ce que la
 * plateforme <b>ne garantit pas</b>. Les diplômes sont déclaratifs, et la page l'écrit à côté
 * d'eux plutôt que dans des conditions générales que personne n'ouvre.</p>
 *
 * <p>Deux gestes y vivent, et leur poids visuel n'est pas le même. Demander un coaching est
 * l'action de la page ; signaler la page est un recours, discret et en bas — un bouton
 * « signaler » mis en évidence à côté d'un nom jette un soupçon sur tous ceux qui n'ont rien
 * fait.</p>
 */
@Component({
  selector: 'app-coach-detail',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, IconComponent, LogoComponent, FormTrapComponent, SessionProfileComponent],
  templateUrl: './coach-detail.component.html',
  styleUrl: './coach-detail.component.scss',
})
export class CoachDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly service = inject(CoachDirectoryService);
  private readonly requests = inject(CoachingRequestService);
  private readonly auth = inject(AuthService);
  private readonly confirm = inject(ConfirmService);
  private readonly toast = inject(ToastService);
  private readonly title = inject(Title);
  private readonly meta = inject(Meta);

  readonly coach = signal<CoachDetail | null>(null);
  readonly links = computed(() => filledLinks(this.coach()?.links));
  readonly loading = signal(true);
  readonly sending = signal(false);

  /** Le visiteur a suivi le lien de ce coach (`/c/…`), pas l'annuaire. */
  readonly viaLink = this.route.snapshot.queryParamMap.get('via') === 'lien';
  readonly isAuthenticated = this.auth.isAuthenticated;
  readonly wrongAccount = computed(() =>
    this.auth.isAuthenticated() && this.auth.currentUser()?.role !== 'ATHLETE');

  // --- La demande : la formule se choisit dans la liste ou dans le formulaire, c'est la même ---
  readonly offerId = signal<string | null>(null);
  readonly text = signal('');
  readonly shareHistory = signal(true);
  private readonly tried = signal(false);
  readonly tooShort = computed(() => this.tried() && this.text().trim().length < MIN_MESSAGE);

  private readonly formSection = viewChild<ElementRef<HTMLElement>>('formSection');
  private readonly messageField = viewChild<ElementRef<HTMLTextAreaElement>>('message');
  readonly formVisible = signal(false);

  readonly firstName = computed(() => this.coach()?.name.trim().split(/\s+/)[0] ?? '');
  readonly initials = computed(() => (this.coach()?.name ?? '').trim().split(/\s+/)
    .slice(0, 2).map((w) => w[0] ?? '').join('').toUpperCase());
  readonly languages = computed(() => {
    const names = (this.coach()?.languages ?? []).map((l) => LANGUAGES[l] ?? l).join(', ');
    return names.charAt(0).toUpperCase() + names.slice(1);
  });

  /** « Lyon et à distance, dès 75 € par mois » : où, et combien, sans faire défiler. */
  readonly placeAndPrice = computed(() => {
    const c = this.coach();
    if (!c) return '';
    const place = [c.city && (c.inPerson || !c.remote) ? c.city : null, c.remote ? 'à distance' : null]
      .filter(Boolean).join(' et ');
    const where = place || c.city || '';
    return [where.charAt(0).toUpperCase() + where.slice(1), this.fromPrice()].filter(Boolean).join(', ');
  });

  /** La formule au mois la moins chère, d'après les formules elles-mêmes. */
  private readonly cheapestMonthly = computed(() => (this.coach()?.offers ?? [])
    .filter((o) => o.monthlyEquivalentCents !== null)
    .sort((a, b) => a.monthlyEquivalentCents! - b.monthlyEquivalentCents!)[0] ?? null);

  private readonly fromPrice = computed(() => {
    const cheapest = this.cheapestMonthly();
    if (!cheapest) return null;
    const several = this.coach()!.offers.filter((o) => o.monthlyEquivalentCents !== null).length > 1;
    return `${several ? 'dès ' : ''}${this.euros(cheapest.monthlyEquivalentCents!)} par mois`;
  });

  /** Dans la barre du téléphone : le prix de la formule choisie, sinon le premier prix. */
  readonly barPrice = computed(() => {
    const chosen = this.coach()?.offers.find((o) => o.id === this.offerId());
    if (chosen) return this.price(chosen);
    const from = this.fromPrice();
    return from ? from.charAt(0).toUpperCase() + from.slice(1) : 'Tarif à discuter';
  });

  readonly answerPromise = computed(() => {
    const hours = this.coach()?.medianResponseHours ?? null;
    return hours === null
      ? 'Sa réponse vous arrive par e‑mail, sous 14 jours au plus.'
      : `D'habitude en ${this.responseDelay(hours)}. Sa réponse vous arrive par e‑mail.`;
  });

  constructor() {
    // La barre du bas s'efface quand le formulaire est à l'écran : deux boutons pour le même geste
    // ne se superposent pas.
    effect((onCleanup) => {
      const el = this.formSection()?.nativeElement;
      if (!el || typeof IntersectionObserver === 'undefined') return;
      const observer = new IntersectionObserver(([e]) => this.formVisible.set(e.isIntersecting));
      observer.observe(el);
      onCleanup(() => observer.disconnect());
    });
  }

  readonly reasons = REPORT_REASONS;
  /** Hors du gabarit : une apostrophe dans une interpolation Angular casse la compilation. */
  readonly detailsPlaceholder =
    'Quelques phrases suffisent, mais elles sont nécessaires : sans détail, un signalement ne peut pas être traité.';
  /** Piège à robots du signalement, seul formulaire de la fiche. */
  readonly trap = new FormTrap();
  readonly reportOpen = signal(false);
  readonly reportReason = signal(REPORT_REASONS[0].value);
  readonly reportDetails = signal('');
  readonly reporting = signal(false);
  readonly reported = signal(false);

  ngOnInit(): void {
    const slug = this.route.snapshot.paramMap.get('slug');
    if (!slug) {
      this.loading.set(false);
      return;
    }
    this.service.bySlug(slug).subscribe({
      next: (c) => {
        this.coach.set(c);
        this.loading.set(false);
        const draft = readRequestDraft(c.slug);
        this.text.set(draft?.message ?? '');
        // Par défaut, la formule dont le prix est en couverture ; « À discuter » reste au choix.
        this.offerId.set(draft ? draft.offerId : this.cheapestMonthly()?.id ?? null);
        this.describe(c);
      },
      error: () => this.loading.set(false),
    });
  }

  goToForm(): void {
    const calm = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    this.formSection()?.nativeElement.scrollIntoView({ behavior: calm ? 'auto' : 'smooth' });
    this.messageField()?.nativeElement.focus({ preventScroll: true });
  }

  /**
   * Envoie la demande, ou passe à la création du compte en emportant ce qui est déjà écrit : faire
   * s'inscrire un visiteur puis le laisser chercher à nouveau le coach qu'il venait de choisir est le
   * meilleur moyen de le perdre en route.
   */
  async send(c: CoachDetail): Promise<void> {
    this.tried.set(true);
    const message = this.text().trim();
    if (message.length < MIN_MESSAGE) {
      this.messageField()?.nativeElement.focus();
      return;
    }
    if (!this.auth.isAuthenticated()) {
      saveRequestDraft({ slug: c.slug, offerId: this.offerId(), message });
      this.router.navigate(['/inscription-athlete'], { queryParams: { coach: c.slug } });
      return;
    }
    if (this.wrongAccount()) return;

    // Déjà suivi : on ne lui demande pas de « quitter puis chercher ». Il confirme le changement,
    // et son suivi actuel s'arrêtera de lui-même si ce coach accepte.
    const switching = this.auth.hasCoach();
    if (switching) {
      const confirmed = await this.confirm.ask({
        title: `Changer de coach pour ${c.name} ?`,
        message: `Votre suivi actuel continue tant que ${c.name} n'a pas répondu. Si votre demande est `
          + 'acceptée, il s\'arrête à ce moment-là : votre coach actuel est prévenu, vos séances à '
          + 'venir avec lui sont retirées, et vous gardez tout votre historique, vos montres, vos '
          + 'records et vos seuils.',
        confirmLabel: 'Oui, changer de coach',
      });
      if (!confirmed) return;
    }

    this.sending.set(true);
    this.requests.submit(c.slug, message, this.offerId(), switching, this.shareHistory()).subscribe({
      next: () => {
        this.sending.set(false);
        clearRequestDraft();
        this.toast.success('Demande envoyée. La réponse vous arrivera par e-mail.');
        this.router.navigate(['/athlete/demandes']);
      },
      error: (err) => {
        this.sending.set(false);
        this.toast.error(err?.error?.message ?? "La demande n'a pas pu être envoyée");
      },
    });
  }

  /**
   * Renseigne titre, description et Open Graph de la page.
   *
   * <p><b>Ce que ça fait, et ce que ça ne fait pas.</b> Le produit est une application Angular sans
   * rendu serveur : ces balises sont posées <em>après</em> le chargement du script. Les robots
   * modernes exécutent le JavaScript et les liront ; les aperçus de partage — messageries, Slack,
   * là où circulent réellement les recommandations de coach — ne l'exécutent pas et verront la
   * page d'accueil générique.</p>
   *
   * <p>Autrement dit : ceci est une moitié. L'autre est un pré-rendu des fiches à la compilation,
   * qui relève de l'infrastructure et non d'un composant. Poser ces balises coûte peu et servira
   * dès qu'un pré-rendu existera.</p>
   */
  private describe(c: CoachDetail): void {
    const specialties = c.specialtyLabels.slice(0, 2).join(', ');
    const title = `${c.name}, coach ${specialties || 'course à pied'}${c.city ? ` à ${c.city}` : ''} | Darilab`;
    const description = c.headline
      ?? `${c.name} accompagne des coureurs${c.city ? ` à ${c.city}` : ''}. Ses spécialités, ses `
        + 'tarifs, et comment lui demander de vous coacher.';
    this.title.setTitle(title);
    this.meta.updateTag({ name: 'description', content: description });
    this.meta.updateTag({ property: 'og:description', content: description });
    this.meta.updateTag({ property: 'og:title', content: title });
    this.meta.updateTag({ property: 'og:type', content: 'profile' });
    const photo = this.photo();
    if (photo) {
      this.meta.updateTag({ property: 'og:image', content: photo });
    }
  }

  /**
   * Envoie un signalement.
   *
   * <p>Aucune connexion n'est demandée : celui qui reconnaît un diplôme faux n'a pas de raison
   * d'avoir un compte, et l'exiger reviendrait à n'écouter que les clients.</p>
   *
   * <p>Le formulaire disparaît après l'envoi, et le message ne promet pas de réponse : l'arbitrage
   * d'un signalement porte sur une personne nommée, et ce qu'il établit n'appartient pas à celui
   * qui a signalé.</p>
   */
  submitReport(c: CoachDetail): void {
    const details = this.reportDetails().trim();
    if (details.length < 20) {
      return;
    }
    this.reporting.set(true);
    this.service.report(c.slug, this.reportReason(), details, this.trap).subscribe({
      next: () => {
        this.reporting.set(false);
        this.reported.set(true);
        this.reportDetails.set('');
      },
      error: (err) => {
        this.reporting.set(false);
        this.toast.error(err?.error?.message ?? "Le signalement n'a pas pu être envoyé");
      },
    });
  }

  /**
   * Partage par la feuille du téléphone quand elle existe, sinon copie du lien court. Le lien
   * court, et pas l'adresse de cette page : c'est lui dont l'aperçu montre le coach dans
   * WhatsApp ou un SMS.
   */
  async share(c: { slug: string; name: string }): Promise<void> {
    const url = `${window.location.origin}/c/${c.slug}`;
    if (typeof navigator.share === 'function') {
      try {
        await navigator.share({ title: `${c.name} sur Darilab`, url });
      } catch {
        // Feuille fermée : rien à signaler.
      }
      return;
    }
    try {
      await navigator.clipboard.writeText(url);
      this.toast.success('Lien copié');
    } catch {
      this.toast.error(url);
    }
  }

  photo(): string | null {
    return this.service.photoSrc(this.coach()?.photoUrl ?? null);
  }

  /**
   * Le délai de réponse, dit comme on le dirait à voix haute.
   *
   * <p>« Répond en 36 h » se comprend moins vite que « en moins de deux jours ». Et la formulation
   * reste prudente — c'est une médiane observée, pas un engagement du coach.</p>
   */
  responseDelay(hours: number): string {
    if (hours <= 1) {
      return "moins d'une heure";
    }
    if (hours < 24) {
      return `moins de ${hours} h`;
    }
    const days = Math.ceil(hours / 24);
    return days === 1 ? "moins d'un jour" : `moins de ${days} jours`;
  }

  /** Les légendes au sol tombent sous leurs marches : mêmes proportions que le dessin. */
  columns(parts: { durationS: number }[]): string {
    return parts.map((p) => `minmax(0, ${p.durationS}fr)`).join(' ');
  }

  duration(seconds: number): string {
    return profileDurationLabel(seconds);
  }

  certDetail(cert: CoachCertification): string {
    return [cert.organisation, cert.obtainedYear].filter(Boolean).join(', ');
  }

  euros(cents: number): string {
    return `${(cents / 100).toLocaleString('fr-FR')} €`;
  }

  price(o: CoachOffer): string {
    return `${this.euros(o.amountCents)} ${o.suffix}`;
  }
}
