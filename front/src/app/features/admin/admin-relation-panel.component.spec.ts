import { fillTemplate } from './admin-relation-panel.component';

describe('E-mails types', () => {
  it('remplace {prenom} par le premier mot du nom', () => {
    expect(fillTemplate('Bonjour {prenom},', 'Claire Vasseur')).toBe('Bonjour Claire,');
  });

  it('retire la formule proprement quand le nom manque', () => {
    expect(fillTemplate('Bonjour {prenom},', null)).toBe('Bonjour,');
    expect(fillTemplate('Bonjour {prenom},', '  ')).toBe('Bonjour,');
  });
});
