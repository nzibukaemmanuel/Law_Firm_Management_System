import { expect, test } from '@playwright/test';

test('the sign-in page loads with its form', async ({ page }) => {
  await page.goto('/login');
  await expect(page.getByLabel('Email', { exact: true })).toBeVisible();
  await expect(page.getByLabel('Password', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: /sign in/i })).toBeVisible();
});

test('the sign-in form asks for a valid email before it submits', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Email', { exact: true }).fill('not-an-email');
  await page.getByLabel('Password', { exact: true }).click();
  await expect(page.getByText('Enter a valid email address.')).toBeVisible();
});
