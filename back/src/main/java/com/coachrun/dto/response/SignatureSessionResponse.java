package com.coachrun.dto.response;

import java.util.List;

/**
 * La séance dessinée en couverture de la page d'un coach.
 *
 * <p>Une <b>forme</b>, pas une prescription : aucune allure, aucune note de la bibliothèque. Les
 * durées des blocs écrits en distance sont estimées pour un coureur moyen, d'où l'arrondi que fait
 * l'écran.</p>
 *
 * @param name      nom affiché : celui de la bibliothèque si le coach l'a choisie, sinon ses efforts
 *                  (« 6 × 1000 m »), un nom de travail pouvant porter celui d'un athlète
 * @param caption   ce que cette séance est pour ce coach
 * @param note      le mot du coach sur cette séance, s'il en a écrit un
 * @param durationS durée totale, en secondes
 * @param segments  les marches du dessin, dans l'ordre : largeur = durée, hauteur = intensité 1–5
 * @param parts     les légendes au sol : échauffement, corps, retour au calme
 */
public record SignatureSessionResponse(
        String name,
        String caption,
        String note,
        int durationS,
        List<Segment> segments,
        List<Part> parts) {

    public record Segment(int durationS, int level) {
    }

    public record Part(String label, int durationS) {
    }
}
