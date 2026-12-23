import { expect, test } from '@playwright/test';
import { login, skipInstallGuide } from './support';

/**
 * Le hub, de bout en bout, sur les comptes du jeu de démonstration (`DemoSeedService.seedHub`) :
 * un visiteur trouve une coach dans l'annuaire public, la coach accepte la demande qui l'attend,
 * et l'athlète bascule dans l'espace d'entraînement.
 *
 * Tom (tom@coachrun.fr) a une demande en attente chez Sarah (sarah@coachrun.fr). L'acceptation
 * est à usage unique : comme les autres parcours, ce test suppose une base neuve.
 */
const SOLO_COACH = 'sarah@coachrun.fr';
const HUB_ATHLETE = 'tom@coachrun.fr';

test('un visiteur trouve une coach dans l\'annuaire public, sans compte', async ({ page }) => {
  await skipInstallGuide(page);
  await page.goto('/coachs');
  await expect(page.getByRole('heading', { level: 1, name: 'Trouver un coach' })).toBeVisible();
  await page.getByText('Sarah Lemoine').first().click();
  await expect(page).toHaveURL(/\/coachs\/sarah-lemoine/);
  await expect(page.getByRole('heading', { level: 1, name: 'Sarah Lemoine' })).toBeVisible();
  // Aucune coordonnée n'est publiée : la seule porte est la demande de coaching.
  await expect(page.getByText('sarah@coachrun.fr')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Demander à Sarah' }).first()).toBeVisible();
});

test('la recherche libre et le tri de l\'annuaire répondent', async ({ page }) => {
  await skipInstallGuide(page);
  await page.goto('/coachs');
  await expect(page.getByText('Sarah Lemoine').first()).toBeVisible();

  // « grenoble », sans majuscule : seul le coach de Grenoble reste.
  await page.getByRole('searchbox', { name: 'Rechercher un coach' }).fill('grenoble');
  await expect(page.getByText('Malik Fournier').first()).toBeVisible();
  await expect(page.getByText('Sarah Lemoine')).toHaveCount(0);
  await expect(page.getByText('1 coach', { exact: true })).toBeVisible();

  // Recherche effacée, tri par tarif : le suivi mensuel le moins cher (Antoine, 60 €) passe
  // devant tous les autres.
  await page.getByRole('searchbox', { name: 'Rechercher un coach' }).fill('');
  await expect(page.getByText('Sarah Lemoine').first()).toBeVisible();
  await page.getByLabel('Trier par').selectOption('PRICE');
  await expect(page.locator('.dir__name').first()).toHaveText('Antoine Leclerc');
});

test('la coach accepte la demande, et l\'athlète entre dans son espace d\'entraînement', async ({ page, browser }) => {
  // Avant : sans coach, l'athlète a son espace personnel (calendrier compris) et l'onglet
  // « Coach » pour chercher et suivre ses demandes, mais pas de messagerie.
  const athlete = await (await browser.newContext()).newPage();
  await login(athlete, HUB_ATHLETE, /\/athlete|\/coachs/);
  await athlete.goto('/athlete/demandes');
  await expect(athlete.getByRole('navigation', { name: 'Navigation athlète' }).getByRole('link', { name: 'Coach', exact: true })).toBeVisible();
  await expect(athlete.getByRole('navigation', { name: 'Navigation athlète' }).getByRole('link', { name: 'Calendrier' })).toBeVisible();
  await expect(athlete.getByRole('navigation', { name: 'Navigation athlète' }).getByRole('link', { name: 'Messages' })).toHaveCount(0);

  await login(page, SOLO_COACH, /\/app/);
  await page.goto('/app/demandes');
  await expect(page.getByRole('heading', { level: 1, name: 'Demandes de coaching' })).toBeVisible();
  await expect(page.getByText('Tom Bertrand')).toBeVisible();
  await page.getByRole('button', { name: 'Accepter' }).first().click();
  await page.locator('.dialog').getByRole('button', { name: 'Accepter' }).click();
  await expect(page.getByText(/Tom Bertrand fait maintenant partie de tes athlètes/)).toBeVisible();
  // La suite d'une acceptation est au bout du bouton : la première semaine.
  await expect(page.getByRole('link', { name: 'Préparer sa première semaine' }).first()).toBeVisible();

  // Après : nouvelle connexion, la messagerie avec sa coach remplace l'onglet « Coach ».
  const after = await (await browser.newContext()).newPage();
  await login(after, HUB_ATHLETE, /\/athlete/);
  await expect(after.getByRole('navigation', { name: 'Navigation athlète' }).getByRole('link', { name: 'Messages' })).toBeVisible();
  await expect(after.getByRole('navigation', { name: 'Navigation athlète' }).getByRole('link', { name: 'Coach', exact: true })).toHaveCount(0);
});
