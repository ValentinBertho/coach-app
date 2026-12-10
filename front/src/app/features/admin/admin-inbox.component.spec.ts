import { initials } from './admin-inbox.component';

describe('Messagerie : initiales du contact', () => {
  it('prend le prénom et le nom', () => {
    expect(initials('Marie Dupont', 'm@x.fr')).toBe('MD');
    expect(initials('Jean-Pierre Martin', 'j@x.fr')).toBe('JM');
  });

  it("se rabat sur l'adresse quand le nom manque", () => {
    expect(initials(null, 'lea.martin@trail.fr')).toBe('LM');
    expect(initials('  ', 'contact@club.fr')).toBe('C');
  });
});
