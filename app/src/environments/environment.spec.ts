import { apiUrlFor, PUBLIC_API_URL } from './environment';

describe('apiUrlFor', () => {
  it('should take the public backend for every build that is not a debug one', () => {
    expect(apiUrlFor('', false)).toBe('https://capypad.sigma-kuba.top');
    expect(PUBLIC_API_URL).toMatch(/^https:/);
  });

  it('should take the local backend for a debug build, as in the emulator', () => {
    expect(apiUrlFor('', true)).toBe('http://localhost:8080');
  });

  it('should stay on its own origin under ng serve, also in the live reload of a debug build', () => {
    expect(apiUrlFor('4200', false)).toBe('');
    expect(apiUrlFor('4200', true)).toBe('');
  });
});
