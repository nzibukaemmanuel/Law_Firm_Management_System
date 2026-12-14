import { fileSize, MATTER_STATUSES, pretty } from './legal-models';

describe('legal-models helpers', () => {
  it('prettifies codes for display', () => {
    expect(pretty('HIGHLY_CONFIDENTIAL')).toBe('Highly confidential');
    expect(pretty(undefined)).toBe('');
  });
  it('formats file sizes', () => {
    expect(fileSize(512)).toBe('512 B');
    expect(fileSize(2048)).toBe('2.0 KB');
    expect(fileSize(5 * 1048576)).toBe('5.0 MB');
  });
  it('lists every matter status the backend supports', () => {
    expect(MATTER_STATUSES).toEqual(['NEW', 'UNDER_REVIEW', 'ACTIVE', 'PENDING', 'ON_HOLD', 'CLOSED', 'ARCHIVED']);
  });
});
