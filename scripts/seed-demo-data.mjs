#!/usr/bin/env node
/**
 * LEXORA demo / test data loader (DEVELOPMENT ONLY).
 *
 * Fills a running API with a believable set of clients, matters, parties, timeline events, documents, time entries,
 * expenses, invoices, payments, calendar events, tasks and leave requests. Everything goes through the real API as
 * the real role accounts, so permissions, audit trail, reference numbers and notifications behave exactly as in use.
 * The data stays in the database until you delete it.
 *
 * All people and organisations below are invented. Do not add real client data to this file.
 *
 * Usage (API must be running, accounts from dev-credentials-local.txt must exist):
 *   node scripts/seed-demo-data.mjs
 *   LEXORA_API=http://localhost:8085/api/v1 CREDENTIALS_FILE=dev-credentials-local.txt node scripts/seed-demo-data.mjs
 *
 * Safe to re-run: it stops when the first demo client already exists.
 */
import { readFileSync } from 'node:fs';

const RESUME = process.argv.includes('--resume'); // continue on an existing seed: skip creating clients/matters/time/expenses
const ONLY = (process.argv.find((a) => a.startsWith('--only=')) || '').slice(7).split(',').filter(Boolean);
const run = (p) => !ONLY.length || ONLY.includes(p);
const API = process.env.LEXORA_API || 'http://localhost:8085/api/v1';
const CRED_FILE = process.env.CREDENTIALS_FILE || 'dev-credentials-local.txt';

// ---------- plumbing ----------
const creds = Object.fromEntries(
  readFileSync(CRED_FILE, 'utf8').split(/\r?\n/).slice(2).filter(Boolean).map((l) => {
    const [role, email, pw] = l.trim().split(/\s+/);
    return [email, { role, email, pw }];
  }),
);

async function raw(token, method, path, body, form) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  let payload;
  if (form) payload = form;
  else if (body !== undefined) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  const r = await fetch(API + path, { method, headers, body: payload });
  const text = await r.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* not json */ }
  if (!r.ok) {
    const e = new Error(`${method} ${path} -> ${r.status} ${json?.error?.code || ''} ${json?.error?.message || text.slice(0, 200)}`);
    e.status = r.status;
    throw e;
  }
  return json?.data ?? json;
}
const rows = (d) => (Array.isArray(d) ? d : d?.items || d?.content || d?.data || []);

const sessions = {};
async function as(email) {
  if (!sessions[email]) {
    const c = creds[email];
    if (!c) throw new Error(`No credentials for ${email} in ${CRED_FILE}`);
    const d = await raw(null, 'POST', '/auth/login', { email, password: c.pw });
    if (!d.accessToken) throw new Error(`${email} needs a second factor or was refused`);
    sessions[email] = { token: d.accessToken, id: d.user?.id || d.userId };
  }
  const s = sessions[email];
  const call = (m, p, b) => raw(s.token, m, p, b);
  return { get: (p) => call('GET', p), post: (p, b) => call('POST', p, b), put: (p, b) => call('PUT', p, b), form: (p, f) => raw(s.token, 'POST', p, undefined, f), id: s.id };
}

const failures = [];
async function step(label, fn) {
  try { return await fn(); } catch (e) { failures.push(`${label}: ${e.message}`); console.log(`  ! ${label}: ${e.message}`); return undefined; }
}

const today = new Date();
const day = (off) => { const d = new Date(today); d.setDate(d.getDate() + off); return d.toISOString().slice(0, 10); };
const at = (off, h, m = 0) => { const d = new Date(today); d.setDate(d.getDate() + off); d.setHours(h, m, 0, 0); return d.toISOString(); };

function pdf(title, lines) {
  const esc = (s) => s.replace(/[()\\]/g, String.raw`\s.replace(/[()\\]/g, '\\$&')`);
  const content = ['BT /F1 14 Tf 60 780 Td 18 TL', `(${esc(title)}) Tj`, ...lines.map((l) => `T* (${esc(l)}) Tj`), 'ET'].join('\n');
  const objs = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
    `<< /Length ${content.length} >>\nstream\n${content}\nendstream`,
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
  ];
  let out = '%PDF-1.4\n'; const off = [];
  objs.forEach((o, i) => { off.push(out.length); out += `${i + 1} 0 obj\n${o}\nendobj\n`; });
  const xref = out.length;
  out += `xref\n0 ${objs.length + 1}\n0000000000 65535 f \n${off.map((o) => String(o).padStart(10, '0') + ' 00000 n \n').join('')}`;
  out += `trailer\n<< /Size ${objs.length + 1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;
  return Buffer.from(out, 'latin1');
}

// ---------- the invented dataset ----------
const E = {
  lawyer1: 'lawyer@lexora.example',
  lawyer2: 'aline.uwase@lexora.example',
  lawyer3: 'patrick.mugisha@lexora.example',
  reception: 'receptionist@lexora.example',
  accountant: 'accountant@lexora.example',
};

const INDIVIDUALS = [
  ['Jean Baptiste', 'Nsengiyumva', '1198580012345678', '1985-04-12', 'jb.nsengiyumva@example.rw', '+250 788 310 101', 'KG 11 Ave, Kimironko', 'Kigali'],
  ['Marie Claire', 'Uwimana', '1199280023456789', '1992-09-03', 'mc.uwimana@example.rw', '+250 788 310 102', 'KN 5 Rd, Nyarugenge', 'Kigali'],
  ['Eric', 'Habimana', '1197880034567890', '1978-01-25', 'eric.habimana@example.rw', '+250 788 310 103', 'Rue du Lac, Gisenyi', 'Rubavu'],
  ['Chantal', 'Mukamana', '1199080045678901', '1990-11-17', 'chantal.mukamana@example.rw', '+250 788 310 104', 'KK 15 Ave, Kicukiro', 'Kigali'],
  ['Olivier', 'Ndayisaba', '1198280056789012', '1982-06-30', 'olivier.ndayisaba@example.rw', '+250 788 310 105', 'Avenue de la Paix, Huye', 'Huye'],
  ['Grace', 'Ingabire', '1199580067890123', '1995-02-08', 'grace.ingabire@example.rw', '+250 788 310 106', 'KG 7 Ave, Gisozi', 'Kigali'],
];

const COMPANIES = [
  ['Rwanda Coffee Exporters Ltd', 'RDB-120400101', 'info@rwcoffee-exporters.example', '+250 788 320 201', 'KN 3 Ave, Nyarugenge', 'Kigali',
    [['Diane Uwera', 'Managing Director', 'diane.uwera@rwcoffee-exporters.example', '+250 788 320 211', true], ['Samuel Gatera', 'Finance Manager', 'samuel.gatera@rwcoffee-exporters.example', '+250 788 320 212', false]]],
  ['Kigali Heights Properties Ltd', 'RDB-120400102', 'legal@kheights-properties.example', '+250 788 320 202', 'KG 9 Ave, Kacyiru', 'Kigali',
    [['Alice Mutesi', 'Head of Legal', 'alice.mutesi@kheights-properties.example', '+250 788 320 221', true]]],
  ['Umurage Microfinance SA', 'RDB-120400103', 'compliance@umurage-mfi.example', '+250 788 320 203', 'KN 82 St, Kiyovu', 'Kigali',
    [['Joseph Kamanzi', 'Compliance Officer', 'joseph.kamanzi@umurage-mfi.example', '+250 788 320 231', true]]],
  ['Nyungwe Eco Tours Ltd', 'RDB-120400104', 'office@nyungwe-ecotours.example', '+250 788 320 204', 'Main Road, Rusizi', 'Rusizi',
    [['Beatrice Nyirahabimana', 'Owner', 'beatrice@nyungwe-ecotours.example', '+250 788 320 241', true]]],
  ['Hillside Logistics Rwanda Ltd', 'RDB-120400105', 'admin@hillside-logistics.example', '+250 788 320 205', 'KK 31 Ave, Masaka', 'Kigali',
    [['Patrick Rutayisire', 'Operations Director', 'patrick.rutayisire@hillside-logistics.example', '+250 788 320 251', true]]],
];

// [clientKey, lawyer, category, title, priority, court, caseNumber, opposing[], status, description]
const MATTERS = [
  ['Rwanda Coffee Exporters Ltd', E.lawyer1, 'CONTRACT_LAW', 'Supply agreement dispute with Gisagara Cooperative', 'HIGH', 'Commercial Court of Nyarugenge', 'RCOM 00231/2026/TC', ['Gisagara Coffee Growers Cooperative'], 'ACTIVE',
    'Breach of the 2025 green-coffee supply agreement: short deliveries and disputed price adjustments.'],
  ['Kigali Heights Properties Ltd', E.lawyer2, 'LAND_PROPERTY', 'Title registration and boundary dispute, Kacyiru plot 4412', 'MEDIUM', 'Intermediate Court of Gasabo', 'RC 00118/2026/TGI', ['Mugabo Family Estate'], 'ACTIVE',
    'Boundary encroachment claim and rectification of the land register entry.'],
  ['Umurage Microfinance SA', E.lawyer3, 'CORPORATE_COMMERCIAL', 'Regulatory licence renewal and governance review', 'MEDIUM', null, null, [], 'ACTIVE',
    'Annual central bank licence renewal and update of the board charter.'],
  ['Jean Baptiste Nsengiyumva', E.lawyer1, 'EMPLOYMENT_LABOUR', 'Unfair dismissal claim against former employer', 'HIGH', 'Intermediate Court of Nyarugenge', 'RS 00402/2026/TGI', ['Savannah Hospitality Group Ltd'], 'ACTIVE',
    'Claim for unlawful termination without notice and unpaid terminal benefits.'],
  ['Marie Claire Uwimana', E.lawyer2, 'FAMILY_LAW', 'Divorce and custody arrangement', 'HIGH', 'Intermediate Court of Kicukiro', 'RC 00077/2026/TGI', ['Landry Mwiza'], 'ACTIVE',
    'Contested divorce with a request for joint custody and maintenance.'],
  ['Eric Habimana', E.lawyer3, 'CRIMINAL_LAW', 'Defence in fraud allegation', 'URGENT', 'Intermediate Court of Rubavu', 'RP 00315/2026/TGI', ['Public Prosecution (Rubavu)'], 'ACTIVE',
    'Defence against an allegation of fraud relating to a trading account.'],
  ['Nyungwe Eco Tours Ltd', E.lawyer1, 'INTELLECTUAL_PROPERTY', 'Trade mark registration for the Nyungwe Trails brand', 'LOW', null, null, [], 'PENDING',
    'Filing and prosecution of a word-and-device mark with RDB.'],
  ['Hillside Logistics Rwanda Ltd', E.lawyer2, 'TAX_LAW', 'Customs valuation appeal', 'HIGH', 'Tax Appeals Committee', 'TAC 0054/2026', ['Rwanda Revenue Authority (Customs)'], 'ACTIVE',
    'Appeal against a reassessment of customs value on imported vehicle parts.'],
  ['Chantal Mukamana', E.lawyer3, 'LAND_PROPERTY', 'Succession and transfer of a family house in Kicukiro', 'MEDIUM', null, null, ['Estate of the late Sylvestre Mukamana'], 'ON_HOLD',
    'Succession certificate and transfer of title; waiting for the sector land office.'],
  ['Olivier Ndayisaba', E.lawyer1, 'CONTRACT_LAW', 'Residential lease review and recovery of deposit', 'LOW', null, null, ['Huye Residences Ltd'], 'CLOSED',
    'Deposit recovered after negotiation; matter concluded.'],
  ['Grace Ingabire', E.lawyer2, 'ALTERNATIVE_DISPUTE_RESOLUTION', 'Mediation of a shop rental disagreement', 'LOW', 'Kigali International Arbitration Centre', 'KIAC-M/2026/019', ['Remera Commercial Centre Ltd'], 'ACTIVE',
    'Mediation of a rent increase dispute for a retail unit.'],
];

const supporting = { 0: E.lawyer2, 1: E.lawyer3, 3: E.lawyer3, 4: E.lawyer1, 7: E.lawyer1 };
const RELATED = {
  'Regulatory licence renewal and governance review': 'National Bank of Rwanda Supervision Department',
  'Trade mark registration for the Nyungwe Trails brand': 'Rwanda Development Board IP Registry',
};

const STATUS_REASONS = {
  CLOSED: 'Deposit recovered and client satisfied; file concluded.',
  ON_HOLD: 'Waiting for the sector land office to issue the certificate.',
  PENDING: 'Awaiting the registry examination report.',
};

// ---------- run ----------
console.log(`Seeding ${API}`);
const lawyer1 = await as(E.lawyer1);
const reception = await as(E.reception);
const accountant = await as(E.accountant);

const existing = rows(await lawyer1.get('/matters?q=' + encodeURIComponent('Gisagara Cooperative')));
if (existing.length && !RESUME) {
  console.log('Demo data is already present (found the Gisagara Cooperative matter). Nothing to do.');
  process.exit(0);
}
async function findClient(name) {
  const hit = rows(await lawyer1.get('/clients?q=' + encodeURIComponent(name))).find((c) => (c.displayName || '').toLowerCase() === name.toLowerCase());
  return hit;
}

const cats = Object.fromEntries(rows(await lawyer1.get('/matter-categories')).map((c) => [c.code, c.id]));
const docCats = Object.fromEntries(rows(await lawyer1.get('/document-categories')).map((c) => [c.code, c.id]));
const departments = rows(await lawyer1.get('/departments'));
const lawyerOptions = rows(await lawyer1.get('/matters/assignable-lawyers'));
const lawyerId = (email) => lawyerOptions.find((l) => l.email.toLowerCase() === email)?.id;

// ---- clients (receptionist registers individuals, lawyer registers companies) ----
console.log('Clients');
const clients = {};
for (const [first, last, nid, dob, email, phone, address, city] of INDIVIDUALS) {
  const c = await step(`client ${first} ${last}`, async () => (await findClient(`${first} ${last}`)) || reception.post('/clients', { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    type: 'INDIVIDUAL', firstName: first, lastName: last, nationalId: nid, dateOfBirth: dob, email, phone, address, city, country: 'Rwanda', status: 'ACTIVE',
  }));
  if (c) clients[`${first} ${last}`] = c;
}
for (const [name, reg, email, phone, address, city, contacts] of COMPANIES) {
  const c = await step(`client ${name}`, async () => (await findClient(name)) || lawyer1.post('/clients', { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    type: 'CORPORATE', companyName: name, registrationNumber: reg, email, phone, address, city, country: 'Rwanda', status: 'ACTIVE',
    contacts: contacts.map(([fullName, position, cemail, cphone, primary]) => ({ fullName, position, email: cemail, phone: cphone, primary })),
  }));
  if (c) clients[name] = c;
}
console.log(`  ${Object.keys(clients).length} clients created`);

// ---- matters ----
const matters = [];
if (!RESUME) {
console.log('Matters');
for (const [clientName, lawyerEmail, cat, title, priority, court, caseNumber, opposing, status, description] of MATTERS) {
  const client = clients[clientName];
  if (!client) continue;
  const lw = await as(lawyerEmail); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  const m = await step(`matter ${title}`, async () => { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    const check = await lw.post('/conflicts/checks', {
      purpose: `New matter: ${title}`, clientId: client.id,
      subjects: [...opposing, ...(opposing.length ? [] : [RELATED[title] || 'Registry of the relevant authority'])].map((n) => ({ name: n, role: opposing.includes(n) ? 'OPPOSING_PARTY' : 'RELATED_ORGANIZATION' })),
    });
    const created = await lw.post('/matters', {
      title, description, categoryId: cats[cat], clientId: client.id, priority,
      departmentId: departments[0]?.id, court: court || undefined, jurisdiction: 'Rwanda', caseNumber: caseNumber || undefined,
      leadUserId: lawyerId(lawyerEmail), supportingUserIds: [], conflictCheckId: check.id,
    });
    return { ...created, lw, lawyerEmail, status, opposing };
  });
  if (m) matters.push(m);
}
console.log(`  ${matters.length} matters created`);

// supporting lawyers, parties, status, timeline
for (const [i, m] of matters.entries()) {
  if (supporting[i] && lawyerId(supporting[i])) {
    await step(`team ${m.reference}`, () => m.lw.put(`/matters/${m.id}/lawyers`, { leadUserId: lawyerId(m.lawyerEmail), supportingUserIds: [lawyerId(supporting[i])] })); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  }
  for (const [pi, name] of m.opposing.entries()) {
    await step(`party ${name}`, () => m.lw.post(`/matters/${m.id}/parties`, { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
      type: name.startsWith('Public') || name.startsWith('Rwanda Revenue') ? 'OTHER' : 'OPPOSING_PARTY', name, description: pi === 0 ? 'Principal adverse party' : undefined,
    }));
  }
  if (m.court) {
    await step(`counsel ${m.reference}`, () => m.lw.post(`/matters/${m.id}/parties`, { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
      type: 'OPPOSING_COUNSEL', name: ['Me. Claudine Ingabire', 'Me. Théophile Karekezi', 'Me. Jeanne Murekatete'][i % 3], email: `counsel${i + 1}@advocates.example`,
    }));
  }
  const status = m.status;
  if (status !== 'NEW') {
    const path = { ACTIVE: ['ACTIVE'], PENDING: ['ACTIVE', 'PENDING'], ON_HOLD: ['ACTIVE', 'ON_HOLD'], CLOSED: ['ACTIVE', 'CLOSED'] }[status];
    for (const s of path) {
      await step(`status ${m.reference} ${s}`, () => m.lw.post(`/matters/${m.id}/status`, { status: s, reason: STATUS_REASONS[s] })); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    }
  }
  const events = [
    ['MILESTONE', 'Instruction letter signed', 'Engagement terms and fee estimate agreed with the client.', -60 + i],
    ['NOTE', 'Initial client meeting', 'Client briefed us on the facts; key documents requested and a chronology agreed.', -55 + i],
    ['FILING', 'Pleadings prepared', 'First draft of the filing reviewed internally before lodging.', -40 + i],
  ];
  if (m.court) events.push(['PROCEEDING', 'First hearing', 'Parties appeared; the court set a timetable for exchange of submissions.', -20 + i]);
  if (status === 'CLOSED') events.push(['OUTCOME', 'Settlement reached', 'Deposit refunded in full; both parties signed a release.', -5]);
  for (const [type, title, body, off] of events) {
    await step(`event ${m.reference}`, () => m.lw.post(`/matters/${m.id}/events`, { type, title, body, eventDate: day(off), privileged: type === 'NOTE' })); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  }
}

}
if (RESUME) {
  for (const [, lawyerEmail, , title, , court, , opposing, status] of MATTERS) {
    const lw = await as(lawyerEmail); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    const hit = rows(await lw.get('/matters?size=100')).find((x) => x.title === title); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    if (hit) matters.push({ ...hit, lw, lawyerEmail, status, opposing, court });
  }
  console.log(`Resuming with ${matters.length} existing matters`);
}

// ---- documents ----
if (run('docs')) {
console.log('Documents');
const confLevels = ['GENERAL', 'INTERNAL', 'CONFIDENTIAL', 'HIGHLY_CONFIDENTIAL'];
let docCount = 0;
for (const [i, m] of matters.entries()) {
  const docs = [
    ['Engagement letter', 'CONTRACT', 'INTERNAL'],
    ['Client identification (KYC)', 'IDENTIFICATION', 'CONFIDENTIAL'],
    ['Case chronology and legal research note', 'RESEARCH', i % 4 === 0 ? 'HIGHLY_CONFIDENTIAL' : 'CONFIDENTIAL'],
  ];
  if (m.court) docs.push(['Statement of claim / defence', 'PLEADING', 'INTERNAL']);
  for (const [title, cat, conf] of docs) {
    const form = new FormData();
    const bytes = pdf(`${title} - ${m.reference}`, [`Matter: ${m.title}`, `Reference: ${m.reference}`, 'Demonstration document created by the LEXORA seed script.', 'It contains no real client information.']);
    form.append('file', new Blob([bytes], { type: 'application/pdf' }), `${title.replace(/[^A-Za-z0-9]+/g, '-').toLowerCase()}-${m.reference}.pdf`);
    form.append('title', `${title} (${m.reference})`);
    form.append('matterId', m.id);
    if (docCats[cat]) form.append('categoryId', docCats[cat]);
    form.append('confidentiality', conf);
    form.append('description', `Seeded demo document, ${confLevels.indexOf(conf) >= 2 ? 'restricted' : 'general'} access.`);
    const d = await step(`document ${title}`, () => m.lw.form('/documents', form)); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    if (d) docCount++;
  }
}
console.log(`  ${docCount} documents uploaded`);

}
// ---- time, expenses, invoices ----
if (run('billing')) {
console.log('Billing');
const rates = { [E.lawyer1]: 150000, [E.lawyer2]: 130000, [E.lawyer3]: 120000 };
const work = ['Review of client documents', 'Drafting of pleadings', 'Client conference call', 'Legal research', 'Court attendance', 'Negotiation with opposing counsel', 'Preparation of submissions'];
const timeIds = {};
for (const [i, m] of matters.entries()) {
  timeIds[m.id] = [];
  const n = RESUME || m.status === 'NEW' ? 0 : 4 + (i % 3);
  for (let k = 0; k < n; k++) {
    const t = await step(`time ${m.reference}`, () => m.lw.post('/billing/time-entries', { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
      matterId: m.id, workDate: day(-50 + k * 6 + i), hours: [1, 1.5, 2, 2.5, 3, 0.75][(i + k) % 6], hourlyRate: rates[m.lawyerEmail] || 120000,
      billable: k !== 3, description: work[(i + k) % work.length],
    }));
    if (t?.id) timeIds[m.id].push(t.id);
  }
}
const expenseIds = {};
for (const [i, m] of matters.entries()) {
  expenseIds[m.id] = [];
  if (!m.court || RESUME) continue;
  for (const [desc, amount] of [['Court filing fee', 25000 + i * 1000], ['Bailiff and service of documents', 15000], ['Certified copies', 8000]]) {
    const e = await step(`expense ${m.reference}`, () => accountant.post('/billing/expenses', { matterId: m.id, incurredOn: day(-30 + i), amount, description: desc, billable: true })); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    if (e?.id) expenseIds[m.id].push(e.id);
  }
}
if (!RESUME) await step('office expense', () => accountant.post('/billing/expenses', { incurredOn: day(-10), amount: 180000, description: 'Library subscription - legal databases', billable: false }));

const invoicePlan = [
  [0, 'issue-pay-full'], [1, 'issue-pay-partial'], [3, 'issue-overdue'], [4, 'issue'], [5, 'draft'], [7, 'issue-pay-partial'], [9, 'issue-pay-full'], [10, 'void'],
];
let invoices = 0;
for (const [idx, plan] of invoicePlan) {
  const m = matters[idx];
  if (!m) continue;
  const tIds = rows(await accountant.get(`/billing/time-entries?unbilled=true&matterId=${m.id}`)).filter((t) => t.billable).map((t) => t.id); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  const eIds = rows(await accountant.get(`/billing/expenses?unbilled=true&matterId=${m.id}`)).filter((x) => x.billable).map((x) => x.id); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  const inv = await step(`invoice ${m.reference}`, () => accountant.post('/billing/invoices', { // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    matterId: m.id, dueDate: plan === 'issue-overdue' ? day(-12) : day(21), taxRate: 18, notes: 'Professional fees and disbursements. Payment by bank transfer or mobile money.',
    timeEntryIds: tIds, expenseIds: eIds,
    items: [{ description: 'Retainer and administration', quantity: 1, unitAmount: 50000 }],
  }));
  if (!inv) continue;
  invoices++;
  const id = inv.summary?.id || inv.id;
  if (plan === 'draft') continue;
  if (plan === 'void') {
    await step('void invoice', () => accountant.post(`/billing/invoices/${id}/issue`, {}).then(() => accountant.post(`/billing/invoices/${id}/void`, { reason: 'Issued to the wrong billing entity; reissued separately.' }))); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
    continue;
  }
  const issued = await step('issue invoice', () => accountant.post(`/billing/invoices/${id}/issue`, {})); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  const total = issued?.summary?.total ?? issued?.total ?? inv.summary?.total ?? 0;
  const pay = (amount, method, ref, off) => step('payment', () => accountant.post(`/billing/invoices/${id}/payments`, {
    amount, method, reference: ref, paidOn: day(off), idempotencyKey: `seed-${id}-${ref}`,
  }));
  if (plan === 'issue-pay-full' && total > 0) await pay(total, 'BANK_TRANSFER', 'BK-TRF-' + Math.floor(Math.random() * 90000 + 10000), -8); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  if (plan === 'issue-pay-partial' && total > 0) { await pay(Math.round(total * 0.4), 'MOBILE_MONEY', 'MTN-MOMO-' + Math.floor(Math.random() * 900000 + 100000), -6); } // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
}
console.log(`  ${invoices} invoices created`);

}
// ---- calendar ----
if (run('calendar')) {
console.log('Calendar');
let events = 0;
const matterEventResults = await Promise.all(matters.flatMap((m, i) => {
  if (m.status === 'CLOSED') return [];
  const rows2 = [];
  rows2.push(
    ...(m.court ? [['HEARING', `Hearing: ${m.title.slice(0, 60)}`, m.court, 6 + i * 2, 9, m.court]] : []),
    ['DEADLINE', `Filing deadline: ${m.reference}`, 'Court registry', 3 + i, 16, undefined],
    ['MEETING', `Client strategy meeting: ${m.reference}`, 'Lexora boardroom', 1 + (i % 5), 14, undefined],
  );
  return rows2.map(([type, title, location, off, hour, court]) => step(`event ${title}`, () => m.lw.post('/calendar/events', {
    eventType: type, title, description: 'Seeded demo event', matterId: m.id, clientId: m.clientId, startsAt: at(off, hour), endsAt: at(off, hour + 1), location, court,
  })));
}));
events += matterEventResults.filter(Boolean).length;
const receptionEvents = await Promise.all([
  ['Initial consultation: Théogène Bizimana', 1, 10, 'Reception meeting room'],
  ['Walk-in consultation (property)', 2, 11, 'Reception meeting room'],
  ['Document collection: client courier', 3, 15, 'Front desk'],
  ['Firm partners meeting', 4, 8, 'Boardroom'],
].map(([title, off, hour, loc]) => step(`event ${title}`, () => reception.post('/calendar/events', { eventType: title.startsWith('Firm') ? 'MEETING' : 'APPOINTMENT', title, startsAt: at(off, hour), endsAt: at(off, hour + 1), location: loc }))));
events += receptionEvents.filter(Boolean).length;
console.log(`  ${events} calendar events created`);

}
// ---- tasks ----
if (run('tasks')) {
console.log('Tasks');
let tasks = 0;
const taskTitles = ['Prepare witness statements', 'Collect certified land documents', 'Draft demand letter', 'File motion for extension of time', 'Review contract schedule', 'Update client on progress', 'Prepare hearing bundle'];
const taskResults = await Promise.all(matters.flatMap((m, i) => {
  if (m.status === 'CLOSED') return [];
  const team = [m.lawyerEmail, supporting[i]].filter(Boolean);
  return [0, 1].map((k) => {
    const assignee = lawyerId(team[k % team.length]);
    return step(`task ${m.reference}`, () => m.lw.post('/tasks', {
      title: `${taskTitles[(i + k) % taskTitles.length]} - ${m.reference}`, description: `Seeded task for ${m.title}`, matterId: m.id, assigneeId: assignee,
      priority: ['LOW', 'NORMAL', 'HIGH', 'URGENT'][(i + k) % 4], dueDate: day(-3 + (i * 2) + k * 4),
    }));
  });
}));
tasks = taskResults.filter(Boolean).length;
console.log(`  ${tasks} tasks created`);

}
// ---- leave ----
if (run('leave')) {
console.log('Leave');
for (const [who, type, from, to, reason] of [
  [E.lawyer1, 'ANNUAL', day(30), day(40), 'Family holiday'],
  [E.lawyer2, 'ANNUAL', day(1), day(3), 'Personal travel'],
  [E.reception, 'COMPASSIONATE', day(7), day(8), 'Family bereavement'],
  [E.accountant, 'ANNUAL', day(45), day(52), 'Annual leave after year-end close'],
]) {
  const u = await as(who); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
  await step(`leave ${who}`, () => u.post('/leave/requests', { type, startDate: from, endDate: to, reason })); // NOSONAR: seeding is deliberately sequential (reference numbers, dependencies)
}

}
console.log(failures.length ? `\nDone with ${failures.length} problem(s):\n- ${failures.join('\n- ')}` : '\nDone. No problems.');
