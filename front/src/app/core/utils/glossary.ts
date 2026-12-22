/** Les mots de spécialiste que l'application affiche encore, expliqués en deux phrases. */
export const GLOSSARY = {
  acwr: {
    title: 'Charge par rapport à l’habitude (ACWR)',
    text: 'Compare les 7 derniers jours à une semaine moyenne du dernier mois. 1 veut dire « comme d’habitude », 1,3 « 30 % de plus ». Au-delà de 1,5, le risque de blessure monte.',
  },
  ua: {
    title: 'Unités de charge (UA)',
    text: 'Ce que coûte une séance : sa durée en minutes multipliée par l’effort ressenti sur 10. 45 minutes à 6/10 donnent 270 UA.',
  },
  acute: {
    title: 'Charge de la semaine',
    text: 'La somme des charges des 7 derniers jours. Une séance vaut sa durée en minutes multipliée par l’effort ressenti sur 10 (en UA).',
  },
  chronic: {
    title: 'Charge habituelle',
    text: 'La charge d’une semaine moyenne sur les 28 derniers jours : ce que le corps a appris à encaisser. En UA, durée en minutes multipliée par l’effort ressenti sur 10.',
  },
  monotony: {
    title: 'Monotonie',
    text: 'Dit si les journées se ressemblent trop. Sous 1,5, jours durs et jours faciles alternent bien. À partir de 2, il manque un vrai jour facile ou du repos.',
  },
  vdot: {
    title: 'Niveau de course (VDOT)',
    text: 'Un score de niveau calculé à partir d’un chrono en course. Plus il est haut, plus on court vite. Il sert à estimer les allures d’entraînement.',
  },
  lt1: {
    title: 'Premier seuil (LT1)',
    text: 'La vitesse jusqu’à laquelle on court facilement et longtemps. Les footings se font en dessous.',
  },
  lt2: {
    title: 'Deuxième seuil (LT2)',
    text: 'La vitesse qu’on tient environ une heure à fond. Au-delà, l’effort devient vite intenable. C’est l’allure des séances au seuil.',
  },
} as const;

export type GlossaryKey = keyof typeof GLOSSARY;
