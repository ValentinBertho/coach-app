# Design.md — Darilab, « l'instrument de labo »

> Référence du système visuel **tel qu'il est dans le code** (`front/src/styles.scss`).
> Mis à jour en décembre 2026 avec l'évolution « L'instrument affirmé » : mêmes codes
> qu'avant (pétrole, Archivo / IBM Plex, papier crème, rayons, nuit), moins d'effets, et une
> signature : le **profil de séance**.
> L'ancienne version de ce fichier (« Pace Design System », bleu `#3D5AFE`, Space Grotesk)
> ne correspondait plus à l'application ; elle est remplacée.

---

## 1. Idée directrice

Un instrument de précision pour le moteur de l'athlète : du papier chaud, une encre vraie, une
seule couleur d'action (pétrole), et la séance dessinée comme un profil d'étape.

Règles :
- **Une couleur d'action** : `--primary`. Pas de deuxième bouton « coloré » concurrent.
- **Les zones ne servent qu'à l'intensité.** Les types de séance ont leur propre gamme.
- **Pas d'effets décoratifs** : ni dégradé, ni aurore « mesh », ni halo coloré sous les
  boutons, ni liseré gauche de couleur sur les cartes, ni titre en dégradé.
- **Des listes à filets plutôt qu'une carte par ligne.** Une carte regroupe, elle ne décore pas.
- **Une pastille = un statut à traiter.** L'état normal (« Prévu ») n'en a pas.
- **Les chiffres qui comptent en grand** (Archivo), l'unité en petit à côté.
- Tout passe par `var(--…)` : aucune couleur en dur dans les composants.

## 2. Couleurs

### Surfaces et encre (thème clair)
| Token | Valeur | Usage |
|---|---|---|
| `--canvas` | `#F4F2EC` | Fond de page |
| `--paper` | `#FFFEFB` | Cartes, panneaux |
| `--paper-sunk` | `#EBE7DD` | Surfaces enfoncées, champs inactifs |
| `--hairline` | `#E3DDD0` | Filets et bordures |
| `--night` / `--night-2` | `#0A1518` / `#0F2125` | Bloc « instrument », héros public |
| `--ink` … `--ink-4` | `#18191C` `#44464D` `#6B6D76` `#86888F` | Texte, du principal au discret |

### Marque
| Token | Clair | Nuit | Usage |
|---|---|---|---|
| `--primary` | `#0E6E78` | `#2FB3C0` | Action, liens, sélection |
| `--on-primary` | `#FFFFFF` (6:1) | `#08181B` (7,2:1) | Texte posé sur `--primary` |
| `--primary-light` | `#C5E6E8` | `#8FDBE3` | Texte clair sur la nuit, fonds teintés |
| `--primary-wash` | `#EDF6F6` | pétrole 14 % | États actifs (onglet, filtre) |
| `--energy` | `#E25E3A` | `#FF7A52` | Course objectif, effort |

Les noms `--gradient-*` existent encore mais valent des **aplats** ; `--mesh` vaut `none` et
`--shadow-colored` vaut `none`. Ne pas en réintroduire.

### Zones d'intensité (Z1 à Z5)
Mêmes teintes qu'avant, clartés écartées pour qu'elles restent distinctes en deutéranopie
(écart minimal ΔE 23 ; Z3 et Z4 se confondaient à 9,7).

| Zone | Token | Couleur | Texte dessus |
|---|---|---|---|
| Z1 Récupération | `--zone-1` | `#AEB9CC` | `--zone-ink` `#14161A` |
| Z2 Endurance | `--zone-2` | `#18B377` | `--zone-ink` |
| Z3 Tempo | `--zone-3` | `#F5CD3D` | `--zone-ink` |
| Z4 Seuil | `--zone-4` | `#E0701C` | `--zone-ink` |
| Z5 VO₂ | `--zone-5` | `#A8231C` | `--zone-5-ink` blanc (7,2:1) |

Un badge de zone porte toujours aussi une forme (○ ◔ ◑ ◕ ●) et le libellé « Zx » : jamais la
couleur seule.

### Types de séance
Gamme propre, plus sourde, pour ne pas faire lire une zone : `--type-easy` (endurance,
récupération), `--type-key` (= `--primary` : tempo, seuil, fractionné, sortie longue),
`--energy` (course), `--type-strength` (renforcement), `--type-cross` (croisé). Source unique :
`WORKOUT_TYPE_META` (`core/models/workout.model.ts`). La couleur du type ne teinte que l'icône
de la carte ; la forme de la séance vient du profil.

### Statuts
`--success`, `--warning`, `--danger`, `--info`, chacun avec `-bg` et `-text` (texte AA sur
papier). Forme de l'athlète : `--form-green`, `--form-orange`, `--form-red`.
Les anciennes teintes `--dari-*` sont ramenées dans cette palette ; ne pas en ajouter.

## 3. Typographie

| Rôle | Police | Usage |
|---|---|---|
| Titres, grands chiffres | **Archivo** (600–800), `--font-display` | h1–h3, chiffres clés (34 px sur la séance du jour) |
| Texte d'interface | **IBM Plex Sans**, `--font-ui` | Tout le reste |
| Données alignées | **IBM Plex Mono**, `--font-mono` / `--font-data` | Colonnes d'allures, axes, heures alignées, sur-titres courts |

Polices auto-hébergées (`assets/fonts`, OFL). Tailles : `--text-2xs` 11 px (minimum, y compris
axes) à `--text-3xl` 32 px. Chiffres toujours en `tabular-nums`. Le mono ne sert pas au texte
courant ni aux chiffres héros. La classe `.metric` met un chiffre en Plex Sans à chasse fixe ;
`.metric-mono` existe pour les rares chiffres qui doivent rester en machine à écrire.

**Étiquettes** (`.badge`) : petits coins (`--radius-sm`), jamais en gélule. Seuls les statuts
(succès, alerte, danger, info) ont un fond teinté ; `.badge-neutral` est un simple texte gris.
**Répartition par zone** (Progrès, analyses) : chaque zone garde sa couleur `--zone-n`, même
quand le modèle de zones du coach n'en définit pas (`themeZoneColor`).

## 4. Formes, espaces, mouvement

- Rayons : `--radius-sm` 8, `--radius` 10 (boutons, champs), `--radius-lg` 14 (cartes),
  `--radius-xl` 20, `--radius-full` (pastilles, à réserver aux statuts).
- Espacements : échelle de 4 px (`--sp-1` 4 → `--sp-16` 64).
- Ombres neutres et serrées (`--shadow-xs` à `--shadow-lg`). Aucune ombre colorée.
- Boutons : hauteur 48 (40 en `btn-sm`, 56 en `btn-lg`), pas de soulèvement au survol,
  `:active` à 0,97. Cible tactile ≥ 44 px.
- Durées : 110 / 200 / 320 ms, courbe `--ease`.

## 5. Signature : le profil de séance

`app-session-profile` (`shared/components/session-profile`) dessine la séance comme un profil
d'étape : **largeur = durée, hauteur et couleur = intensité** (Z1 28 % … Z5 100 % de la hauteur).

- Sources : `profileFromCalculated()` pour une séance structurée (intensité lue sur l'effort
  perçu visé, sinon sur le type de bloc) et `profileFromSteps()` / le pipe `sessionProfile`
  pour l'ancien format « pas ». Un bloc écrit en distance seule reçoit une largeur estimée.
- Tailles : 64 px avec axe (séance du jour, détail), compact 28 px sans axe, réglable par
  `--profile-h` (20 px dans le calendrier, 22 px en bibliothèque et sur Ma journée).
- Où : Aujourd'hui, détail de séance, débrief, calendrier coach, bibliothèque, Ma journée.
- Accessibilité : `role="img"` et une phrase (« environ 50 min, 8 efforts, intensité maximale
  VO₂ »).

## 6. Le bloc « instrument » (nuit)

La nuit pétrole est réservée à **la séance** : carte du jour sur Aujourd'hui (sur-titre mono,
titre, km et minutes en Archivo, profil, liste des blocs à filets, bouton principal) et en-tête
du débrief. Le reste de l'app suit le thème choisi ; sans choix, le mode « Système » suit le
téléphone, pour le coach comme pour l'athlète.

## 7. Accessibilité

- Contraste AA vérifié : texte courant ≥ 4,5:1, bouton principal ≥ 6:1 dans les deux thèmes.
- Zones distinctes pour les trois daltonismes courants ; jamais l'information par la couleur
  seule.
- Pas de texte sous 11 px. Focus visible (`outline` 2 px `--primary`).

## 8. Ce qu'on ne fait plus

Dégradés et aurores, halos colorés, liserés gauches de couleur, titres en dégradé, rangées de
pastilles Z1–Z5 décoratives, fonds teintés par type de séance, une carte par ligne de liste.
À éviter dans les nouveaux écrans : les emoji dans les libellés d'interface (« vu 👏 » reste :
c'est le nom d'un geste du produit).

## 9. Nom

La marque s'écrit **Darilab** dans l'interface. Les mentions légales gardent leur libellé
juridique.
