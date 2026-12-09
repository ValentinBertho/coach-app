import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { environment } from '../../../environments/environment';
import { AuthService } from '../services/auth.service';
import { displayMode, signupSourceHeader } from '../signup-source';

/** Inscriptions : on y joint l'origine du premier contact (cf. `signup-source.ts`). */
const SIGNUP = ['/auth/register', '/public/athlete-registration'];

/** Routes qui ne doivent pas recevoir le Bearer (entrée publique de l'auth). */
const NO_AUTH = ['/public/', '/auth/login', '/auth/register', '/auth/refresh'];

/**
 * Ajoute le Bearer JWT et `withCredentials`, sauf sur les routes publiques — et annonce la
 * version du front sur **toutes** les requêtes.
 *
 * <p><b>Pourquoi la version voyage ici.</b> Le front est une PWA à service worker : un téléphone
 * peut rester des jours sur une version antérieure (cf. Claude.md §4 bis). Quand quelqu'un
 * signale « ça ne marche pas », la première question est « tu es sur quelle version ? » — et
 * personne ne sait y répondre. L'en-tête la donne sans avoir à demander ; le serveur la garde
 * sur le compte, dans une écriture qui avait déjà lieu.</p>
 *
 * <p>Posée aussi sur les routes publiques : une connexion qui échoue est précisément le moment
 * où l'on veut savoir depuis quelle version elle a été tentée.</p>
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const bypass = NO_AUTH.some((p) => req.url.includes(p));

  // Cookies joints à tous les appels de l'API : c'est ce qui permet au navigateur de recevoir
  // puis de renvoyer le cookie de session (connexion, rafraîchissement, déconnexion), y compris
  // en développement où front et API sont sur deux ports. Sans effet en production : même origine.
  // Le mode d'affichage (PWA installée ou onglet) : un `User-Agent` ne le dit pas, et c'est ce
  // qui distingue un téléphone resté sur une vieille version d'une simple page en cache.
  const headers: Record<string, string> = { 'X-App-Version': environment.appVersion };
  const mode = displayMode();
  if (mode) headers['X-App-Display'] = mode;
  if (req.method === 'POST' && SIGNUP.some((p) => req.url.endsWith(p))) {
    const source = signupSourceHeader();
    if (source) headers['X-Signup-Source'] = source;
  }
  req = req.clone({
    setHeaders: headers,
    withCredentials: req.withCredentials || req.url.startsWith(environment.apiUrl),
  });

  const token = auth.token();
  if (token && !bypass) {
    req = req.clone({
      setHeaders: { Authorization: `Bearer ${token}` },
      withCredentials: true,
    });
  }
  return next(req);
};
