import {
  formatBlockDistance, formatBlockDuration, formatBlockSets, formatBlockVolume, formatSplitRange,
} from './prescription-format';

/**
 * L'écriture du volume d'un bloc de séance.
 *
 * <p>La même séance s'affichait « 2 × (8 × 30 s) » sur un écran et « 2 × (8 × 1 min) » sur un
 * autre : un formateur arrondissait à la minute. Un athlète qui suit le second court le double,
 * et rien ne le lui signale. Ces tests fixent la convention, et surtout l'interdiction d'arrondir.</p>
 */
describe('prescription-format — volume d’un bloc', () => {
  describe('durée', () => {
    it('écrit les secondes telles quelles sous la minute', () => {
      expect(formatBlockDuration(30)).toBe('30 s');
      expect(formatBlockDuration(45)).toBe('45 s');
      expect(formatBlockDuration(59)).toBe('59 s');
    });

    /** Le défaut corrigé : 30 s devenait « 1 min », 90 s devenait « 2 min ». */
    it('n’arrondit jamais à la minute', () => {
      expect(formatBlockDuration(30)).not.toBe('1 min');
      expect(formatBlockDuration(90)).toBe("1'30");
      expect(formatBlockDuration(45)).not.toBe('1 min');
      expect(formatBlockDuration(100)).toBe("1'40");
    });

    it('écrit « min » quand les minutes sont entières', () => {
      expect(formatBlockDuration(60)).toBe('1 min');
      expect(formatBlockDuration(300)).toBe('5 min');
      expect(formatBlockDuration(1200)).toBe('20 min');
    });

    it('passe en heures au-delà de soixante minutes', () => {
      expect(formatBlockDuration(3600)).toBe('1h00');
      expect(formatBlockDuration(3900)).toBe('1h05');
      expect(formatBlockDuration(5430)).toBe('1h30');
    });

    it('ne dit rien d’une durée absente ou nulle', () => {
      expect(formatBlockDuration(null)).toBe('');
      expect(formatBlockDuration(0)).toBe('');
      expect(formatBlockDuration(undefined)).toBe('');
    });
  });

  describe('distance', () => {
    it('écrit les mètres sous le kilomètre, et le kilomètre sans décimale inutile', () => {
      expect(formatBlockDistance(400)).toBe('400 m');
      expect(formatBlockDistance(1000)).toBe('1 km');
      expect(formatBlockDistance(1250)).toBe('1,25 km');
      expect(formatBlockDistance(1200)).toBe('1,2 km');
      expect(formatBlockDistance(18000)).toBe('18 km');
    });

    it('ne dit rien d’une distance absente ou nulle', () => {
      expect(formatBlockDistance(null)).toBe('');
      expect(formatBlockDistance(0)).toBe('');
    });
  });

  /** La distance prime : un bloc qui en porte une est prescrit en distance. */
  it('préfère la distance à la durée', () => {
    expect(formatBlockVolume(400, 90)).toBe('400 m');
    expect(formatBlockVolume(null, 90)).toBe("1'30");
    expect(formatBlockVolume(null, null)).toBe('');
  });

  describe('répétitions et séries', () => {
    it('compose les répétitions', () => {
      expect(formatBlockSets({ durationS: 30, reps: 8 })).toBe('8 × 30 s');
      expect(formatBlockSets({ distanceM: 400, reps: 10 })).toBe('10 × 400 m');
    });

    /** Les parenthèses distinguent deux séries de six d'une seule série de douze. */
    it('parenthèse les séries', () => {
      expect(formatBlockSets({ durationS: 30, reps: 8, sets: 2 })).toBe('2 × (8 × 30 s)');
      expect(formatBlockSets({ distanceM: 400, reps: 6, sets: 2 })).toBe('2 × (6 × 400 m)');
    });

    it('n’ajoute rien quand il n’y a ni série ni répétition', () => {
      expect(formatBlockSets({ durationS: 1200, reps: 1, sets: 1 })).toBe('20 min');
      expect(formatBlockSets({ durationS: 1200 })).toBe('20 min');
    });

    it('ne dit rien d’un bloc sans volume', () => {
      expect(formatBlockSets({ reps: 8, sets: 2 })).toBe('');
    });
  });

  describe('enchaînements', () => {
    /**
     * « 8 × (200 m / 400 m) » — la séance que le coach ne pouvait pas écrire, et qu'il faut
     * maintenant savoir relire. Les parenthèses sont indispensables : « 8 × 200 m / 400 m » se
     * lit comme une division.
     */
    it('écrit les allures enchaînées entre parenthèses', () => {
      expect(formatBlockSets({ reps: 8, steps: [{ distanceM: 200 }, { distanceM: 400 }] }))
        .toBe('8 × (200 m / 400 m)');
    });

    it('mélange distances et durées comme elles ont été saisies', () => {
      expect(formatBlockSets({ reps: 6, steps: [{ durationS: 30 }, { distanceM: 400 }] }))
        .toBe('6 × (30 s / 400 m)');
    });

    /** Les étapes priment sur le volume du bloc : lui n'en porte plus depuis la conversion. */
    it('ignore le volume du bloc quand il porte des allures', () => {
      expect(formatBlockSets({ distanceM: 1000, reps: 4, steps: [{ distanceM: 200 }] }))
        .toBe('4 × (200 m)');
    });

    it('laisse un bloc simple exactement comme avant', () => {
      expect(formatBlockSets({ distanceM: 1000, reps: 6, steps: [] })).toBe('6 × 1 km');
    });
  });
});

describe('prescription-format — durée libre (bouton Lap)', () => {
  it('écrit « libre » seul quand le coach ne donne aucun ordre d’idée', () => {
    expect(formatBlockVolume(null, null, true)).toBe('libre');
  });

  it('garde la valeur indicative entre parenthèses', () => {
    expect(formatBlockVolume(null, 1200, true)).toBe('libre (≈ 20 min)');
    expect(formatBlockSets({ durationS: 1200, open: true })).toBe('libre (≈ 20 min)');
  });

  it('ne change rien à un bloc fermé', () => {
    expect(formatBlockVolume(null, 1200, null)).toBe('20 min');
  });
});

/** Ce que l'allure donne sur une répétition — la demande d'un coach : « la durée des distances ». */
describe('prescription-format — temps ou distance d’une répétition', () => {
  it('400 m à 3:24–3:28/km → 1\'22–1\'23', () => {
    expect(formatSplitRange(204, 208, 400, null)).toBe("1'22–1'23");
  });

  it('accepte des bornes dans le désordre', () => {
    expect(formatSplitRange(208, 204, 400, null)).toBe("1'22–1'23");
  });

  it('sous la minute, une seule unité', () => {
    expect(formatSplitRange(180, 190, 200, null)).toBe('36–38 s');
  });

  it('une durée donne une distance arrondie aux 10 m', () => {
    expect(formatSplitRange(240, 250, null, 180)).toBe('720–750 m');
    expect(formatSplitRange(240, 250, null, 600)).toBe('2,4–2,5 km');
  });

  it('la distance prime quand les deux sont donnés', () => {
    expect(formatSplitRange(240, 240, 1000, 300)).toBe('4 min');
  });

  it('rien sans allure ni volume', () => {
    expect(formatSplitRange(null, null, 400, null)).toBe('');
    expect(formatSplitRange(204, 208, null, null)).toBe('');
  });
});
