import { captureFirstVisit, markTrialStarted, signupSourceHeader } from './signup-source';

describe('signup-source', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  function at(url: string): Location {
    const u = new URL(url);
    return { search: u.search, pathname: u.pathname, hostname: u.hostname } as Location;
  }

  it('garde le premier contact et ne le réécrit pas', () => {
    captureFirstVisit(at('https://darilab.fr/coachs/claire?utm_source=newsletter'), 'https://www.google.com/');
    captureFirstVisit(at('https://darilab.fr/'), 'https://facebook.com/');
    const header = new URLSearchParams(signupSourceHeader() ?? '');
    expect(header.get('utm')).toBe('newsletter');
    expect(header.get('ref')).toBe('www.google.com');
    expect(header.get('landing')).toBe('/coachs/claire');
  });

  it('ignore un référent du site lui-même et note un essai', () => {
    captureFirstVisit(at('https://darilab.fr/'), 'https://darilab.fr/aide');
    markTrialStarted();
    const header = new URLSearchParams(signupSourceHeader() ?? '');
    expect(header.get('ref')).toBeNull();
    expect(header.get('trial')).toBe('1');
  });

  it('ne dit rien quand on ne sait rien', () => {
    expect(signupSourceHeader()).toBeNull();
  });
});
