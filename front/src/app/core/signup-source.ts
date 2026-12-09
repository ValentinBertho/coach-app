/**
 * Origine d'une future inscription : d'où venait le visiteur la première fois qu'il a ouvert le
 * site (campagne `utm_source`, site d'où vient le lien, page d'arrivée), et s'il a ouvert un essai.
 *
 * <p>Gardé dans ce seul navigateur, jamais envoyé ailleurs qu'à notre API, et seulement au moment
 * de l'inscription (en-tête `X-Signup-Source`). Le serveur en tire une catégorie (annuaire,
 * recherche, réseaux, lien partagé, essai…) pour la page Croissance du back-office.</p>
 */

const KEY = 'darilab.signup-source';

interface FirstTouch {
  utm?: string;
  ref?: string;
  landing?: string;
  trial?: 1;
}

function storage(): Storage | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage;
  } catch {
    return null;
  }
}

function read(): FirstTouch | null {
  const raw = storage()?.getItem(KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as FirstTouch;
  } catch {
    return null;
  }
}

function write(t: FirstTouch): void {
  try {
    storage()?.setItem(KEY, JSON.stringify(t));
  } catch {
    // Navigation privée pleine ou stockage refusé : on se passe de l'origine.
  }
}

/** Premier contact seulement : une visite suivante ne réécrit pas l'origine. */
export function captureFirstVisit(loc: Location = location, referrer: string = document.referrer): void {
  if (!storage() || read()) return;
  const t: FirstTouch = {};
  const params = new URLSearchParams(loc.search);
  const utm = params.get('utm_source') || params.get('ref');
  if (utm) t.utm = utm.slice(0, 80);
  try {
    if (referrer) {
      const host = new URL(referrer).hostname;
      if (host && host !== loc.hostname) t.ref = host.slice(0, 120);
    }
  } catch {
    // Référent illisible : ignoré.
  }
  t.landing = loc.pathname.slice(0, 120);
  write(t);
}

/** Le visiteur a ouvert un essai : une inscription qui suit en vient. */
export function markTrialStarted(): void {
  if (!storage()) return;
  write({ ...(read() ?? {}), trial: 1 });
}

/** La valeur de l'en-tête `X-Signup-Source`, ou `null` si l'on ne sait rien. */
export function signupSourceHeader(): string | null {
  const t = read();
  if (!t) return null;
  const p = new URLSearchParams();
  if (t.trial) p.set('trial', '1');
  if (t.utm) p.set('utm', t.utm);
  if (t.ref) p.set('ref', t.ref);
  if (t.landing) p.set('landing', t.landing);
  const s = p.toString();
  return s || null;
}

/** `standalone` quand l'app tourne installée sur l'écran d'accueil, `browser` sinon. */
export function displayMode(): 'standalone' | 'browser' | null {
  try {
    if (typeof window === 'undefined' || !window.matchMedia) return null;
    const iosStandalone = (navigator as Navigator & { standalone?: boolean }).standalone === true;
    return iosStandalone || window.matchMedia('(display-mode: standalone)').matches ? 'standalone' : 'browser';
  } catch {
    return null;
  }
}
