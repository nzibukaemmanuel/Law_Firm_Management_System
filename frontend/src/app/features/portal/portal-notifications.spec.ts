import { describe, expect, it } from 'vitest';
import { tabForNotification } from './portal-page';

describe('portal notifications', () => {
  it('sends each kind of message from the firm to the matching section', () => {
    expect(tabForNotification('PORTAL_MESSAGE')).toBe('messages');
    expect(tabForNotification('DOCUMENT_REQUEST')).toBe('send');
    expect(tabForNotification('SIGNATURE_REQUEST')).toBe('sign');
    expect(tabForNotification('DOCUMENT_SHARED')).toBe('documents');
    expect(tabForNotification('MATTER_UPDATE')).toBe('matters');
    expect(tabForNotification('APPOINTMENT_ANSWERED')).toBe('appointments');
    expect(tabForNotification('PAYMENT_RECEIVED')).toBe('invoices');
    expect(tabForNotification('SOMETHING_NEW')).toBe('home');
  });
});
