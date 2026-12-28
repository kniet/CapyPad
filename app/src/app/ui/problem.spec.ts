import { HttpErrorResponse } from '@angular/common/http';
import { problemMessage } from './problem';

describe('problemMessage', () => {
  it('should show the backend detail', () => {
    const error = new HttpErrorResponse({ status: 409, error: { detail: 'Masz już partnera.' } });

    expect(problemMessage(error, 'x')).toBe('Masz już partnera.');
  });

  it('should tell about a missing connection when the backend was not reached', () => {
    expect(problemMessage(new HttpErrorResponse({ status: 0 }), 'x')).toBe('Brak połączenia');
  });

  it('should fall back for anything else', () => {
    expect(problemMessage(new HttpErrorResponse({ status: 500 }), 'Coś poszło nie tak.')).toBe(
      'Coś poszło nie tak.',
    );
    expect(problemMessage(new Error('boom'), 'Coś poszło nie tak.')).toBe('Coś poszło nie tak.');
  });
});
