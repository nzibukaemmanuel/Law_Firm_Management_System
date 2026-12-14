import { rwf } from './legal-models';

describe('rwf', () => {
  it('formats whole francs with grouping', () => {
    expect(rwf(118000)).toBe('RWF 118,000');
    expect(rwf(0)).toBe('RWF 0');
    expect(rwf(undefined)).toBe('RWF 0');
  });
});
