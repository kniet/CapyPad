import { currentPlatform, detectPlatform } from './platform';

describe('detectPlatform', () => {
  it('should take the platform from the address when it names one', () => {
    expect(detectPlatform('?platform=ios', 'android')).toBe('ios');
    expect(detectPlatform('?platform=android', 'ios')).toBe('android');
  });

  it('should follow the native platform otherwise', () => {
    expect(detectPlatform('', 'ios')).toBe('ios');
    expect(detectPlatform('', 'android')).toBe('android');
  });

  it('should fall back to android in the browser or for an unknown value', () => {
    expect(detectPlatform('', 'web')).toBe('android');
    expect(detectPlatform('?platform=windows', 'web')).toBe('android');
  });

  it('should read the platform marked on the document, android when unmarked', () => {
    document.documentElement.dataset['platform'] = 'ios';
    expect(currentPlatform()).toBe('ios');
    delete document.documentElement.dataset['platform'];
    expect(currentPlatform()).toBe('android');
  });
});
