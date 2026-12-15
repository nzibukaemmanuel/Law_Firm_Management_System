#!/usr/bin/env node
/**
 * Adds realistic TEST data to a running LEXORA backend, through its own API so every business rule, audit entry
 * and permission check still applies. It never touches the database directly.
 *
 *   node scripts/seed-test-data.mjs [--api http://localhost:8085/api/v1] [--creds dev-credentials-local.txt]
 *                                   [--factor 2] [--dry-run]
 *
 * --factor N adds N times what the system holds now, so the default (2) triples it. Run it once; run again and it
 * triples whatever is there then. Only development accounts without MFA are used (lawyers, accountant), and the
 * credentials file stays on your machine (it is git-ignored). Never point this at production.
 *
 * Not seeded: users, approvals, trust accounts, retention and scheduled reports (these need MFA-protected roles).
 */
import { readFileSync } from 'node:fs';

const arg = (name, fallback) => { const i = process.argv.indexOf(name); return i > 0 ? process.argv[i + 1] : fallback; };
const API = arg('--api', 'http://localhost:8085/api/v1');
const CREDS = arg('--creds', 'dev-credentials-local.txt');
const FACTOR = Number(arg('--factor', '2'));
const DRY = process.argv.includes('--dry-run');
const ONLY = arg('--only', '')?.split(',').filter(Boolean) ?? []; // e.g. --only tasks,events
if (/lexora\.(rw|com)|https:\/\//i.test(API)) { console.error('Refusing to seed anything but a local or test server.'); process.exit(1); }

// ---- tiny deterministic random so a run can be repeated ---------------------------------------------------------
let seed = Number(arg('--seed', Date.now() % 100000));
const rnd = () => { seed = (seed * 1664525 + 1013904223) % 4294967296; return seed / 4294967296; };
const pick = (a) => a[Math.floor(rnd() * a.length)];
const between = (lo, hi) => lo + Math.floor(rnd() * (hi - lo + 1));
const iso = (d) => d.toISOString().slice(0, 10);
const daysFrom = (n) => new Date(Date.now() + n * 86_400_000);

const FIRST = ['Jean Baptiste', 'Marie Claire', 'Eric', 'Aline', 'Patrick', 'Grace', 'Olivier', 'Divine', 'Emmanuel', 'Josiane', 'Claude', 'Providence', 'Alphonse', 'Beatrice', 'Fabrice', 'Jeanne', 'Innocent', 'Solange', 'Theogene', 'Vestine', 'Damascene', 'Clemence', 'Gaspard', 'Henriette', 'Ildephonse', 'Francine', 'Pacifique', 'Chantal'];
const LAST = ['Nsengiyumva', 'Uwimana', 'Habimana', 'Mukamana', 'Ndayisaba', 'Ingabire', 'Niyonzima', 'Uwase', 'Mugisha', 'Habyarimana', 'Mukeshimana', 'Nkurunziza', 'Uwizeye', 'Twagirayezu', 'Bizimana', 'Mutesi', 'Rukundo', 'Nyirahabimana', 'Kayitesi', 'Hakizimana', 'Munyaneza', 'Umutoni'];
const COMPANY = ['Kigali Heights Properties', 'Rwanda Coffee Exporters', 'Hillside Logistics', 'Virunga Tea Cooperative', 'Lake Kivu Hospitality', 'Umurage Construction', 'Imbuto Agro Processing', 'Nyungwe Eco Tours', 'Akagera Safari Lodge', 'Ubumwe Microfinance', 'Rubavu Fisheries', 'Gasabo Digital Services', 'Musanze Dairy', 'Huye Printing House', 'Intare Motors', 'Isoko Water Works', 'Amahoro Pharmacy', 'Inzozi Textile', 'Kivu Energy Solutions', 'Mwiza Transport'];
const SUFFIX = ['Ltd', 'Ltd', 'Group', 'Cooperative', 'S.A.'];
const CITIES = ['Kigali', 'Huye', 'Musanze', 'Rubavu', 'Rusizi', 'Nyagatare', 'Muhanga', 'Rwamagana', 'Kayonza', 'Karongi'];
const MATTER_TITLES = ['Land title dispute', 'Commercial lease review', 'Employment termination claim', 'Company incorporation', 'Debt recovery', 'Contract negotiation', 'Succession and probate', 'Tax assessment appeal', 'Intellectual property registration', 'Shareholder agreement', 'Construction contract dispute', 'Import licence appeal', 'Family property settlement', 'Insurance claim', 'Labour inspection response'];
const TASKS = ['Draft demand letter', 'Collect certified land documents', 'Prepare witness statements', 'File motion for extension of time', 'Review contract schedule', 'Update client on progress', 'Research precedent on lease termination', 'Prepare hearing bundle', 'Serve notice on opposing party', 'Obtain tax clearance certificate', 'Verify company registration', 'Draft settlement proposal'];
const WORK = ['Legal research', 'Review of client documents', 'Client meeting', 'Drafting pleadings', 'Court attendance', 'Negotiation with opposing counsel', 'Site visit and inspection', 'Preparing hearing bundle', 'Telephone conference', 'Drafting agreement'];
const COSTS = ['Court filing fee', 'Certified copies', 'Bailiff and service of documents', 'Travel to court (Huye)', 'Land registry search', 'Notary fees', 'Translation of documents', 'Courier'];
const EVENT_TYPES = ['APPOINTMENT', 'HEARING', 'DEADLINE', 'MEETING'];
const COURTS = ['Kigali Commercial Court', 'Nyarugenge Intermediate Court', 'Gasabo Intermediate Court', 'High Court of Kigali', 'Huye Intermediate Court'];

// ---- API plumbing -----------------------------------------------------------------------------------------------
const accounts = readFileSync(CREDS, 'utf8').split(/\r?\n/).map((l) => l.trim().split(/\s+/)).filter((p) => p.length === 3 && p[1].includes('@'));
async function call(token, method, path, body, form) {
  const res = await fetch(API + path, {
    method, headers: { ...(token ? { authorization: 'Bearer ' + token } : {}), ...(body ? { 'content-type': 'application/json' } : {}) },
    body: form ?? (body ? JSON.stringify(body) : undefined),
  });
  const json = await res.json().catch(() => null);
  return { status: res.status, data: json?.data, error: json?.error };
}
async function login(email) {
  const c = accounts.find((a) => a[1] === email);
  if (!c) throw new Error(`No account ${email} in ${CREDS}`);
  const r = await call(null, 'POST', '/auth/login', { email, password: c[2] });
  if (r.status !== 200) throw new Error(`Login failed for ${email} (${r.status})`);
  return r.data.accessToken;
}
const tally = {};
const note = (what, ok, why) => { tally[what] ??= { ok: 0, failed: 0, why: new Set() }; ok ? tally[what].ok++ : (tally[what].failed++, tally[what].why.add(why)); };
const total = async (token, path) => { const r = await call(token, 'GET', path); const d = r.data; return Array.isArray(d) ? d.length : d?.totalElements ?? d?.content?.length ?? 0; };

// ---- main -------------------------------------------------------------------------------------------------------
const lawyers = ['lawyer@lexora.example', 'aline.uwase@lexora.example', 'patrick.mugisha@lexora.example'].filter((e) => accounts.some((a) => a[1] === e));
const T = { acc: await login('accountant@lexora.example') };
T.lawyers = await Promise.all(lawyers.map(login));
const L0 = T.lawyers[0];

const before = {
  clients: await total(L0, '/clients?size=1'), matters: await total(L0, '/matters?size=1'), invoices: await total(T.acc, '/billing/invoices'),
  time: await total(L0, '/billing/time-entries'), expenses: await total(T.acc, '/billing/expenses'), tasks: await total(L0, '/tasks?scope=all'),
  events: await total(L0, '/calendar/events'), documents: await total(L0, '/documents?size=1'),
};
const want = Object.fromEntries(Object.entries(before).map(([k, v]) => [k, Math.max(1, Math.round(v * FACTOR))]));
if (ONLY.length) for (const k of Object.keys(want)) if (!ONLY.includes(k)) want[k] = 0;
console.log('Now   :', JSON.stringify(before));
console.log('Adding:', JSON.stringify(want));
if (DRY) process.exit(0);

const staff = (await call(L0, 'GET', '/matters/assignable-lawyers')).data ?? [];
const categories = (await call(L0, 'GET', '/matter-categories')).data ?? [];
if (!categories.length) throw new Error('No matter categories; start the backend once so they are created.');

// clients
const clients = [];
for (let i = 0; i < want.clients; i++) {
  const t = T.lawyers[i % T.lawyers.length];
  const corporate = i % 3 === 0;
  const first = pick(FIRST), last = pick(LAST), company = `${pick(COMPANY)} ${pick(SUFFIX)}`;
  const body = corporate
    ? { type: 'CORPORATE', companyName: company, registrationNumber: `RDB-${between(100000, 999999)}`, email: `info${between(100, 9999)}@${company.split(' ')[0].toLowerCase()}.example.rw`, phone: `+25078${between(1000000, 9999999)}`, city: pick(CITIES), country: 'Rwanda', status: 'ACTIVE' }
    : { type: 'INDIVIDUAL', firstName: first, lastName: last, nationalId: `1${between(1960, 2002)}8${between(10000000000, 99999999999)}`, email: `${first.split(' ')[0].toLowerCase()}.${last.toLowerCase()}${between(1, 999)}@mail.example.rw`, phone: `+25078${between(1000000, 9999999)}`, city: pick(CITIES), country: 'Rwanda', status: pick(['ACTIVE', 'ACTIVE', 'ACTIVE', 'PROSPECT']) };
  const r = await call(t, 'POST', '/clients?confirmDuplicate=true', body);
  note('clients', r.status === 201, r.error?.message ?? r.status);
  if (r.status === 201) clients.push({ id: r.data.id, token: t });
}

// matters (each needs a conflict check without matches)
const matters = [];
const existing = (await call(L0, 'GET', '/matters?size=100')).data?.items ?? [];
for (let i = 0; i < want.matters; i++) {
  const owner = clients.length ? clients[i % clients.length] : null;
  if (!owner) break;
  const t = owner.token;
  const opposing = `${pick(['Zuba', 'Kora', 'Mivu', 'Tano', 'Bwiza', 'Kamo'])}${between(100, 999)} ${pick(['Holdings', 'Trading', 'Estates', 'Ventures'])}`;
  const chk = await call(t, 'POST', '/conflicts/checks', { purpose: 'Seeded matter intake', clientId: owner.id, subjects: [{ name: opposing, role: 'OPPOSING_PARTY' }] });
  if (chk.status >= 300) { note('matters', false, 'conflict check ' + (chk.error?.message ?? chk.status)); continue; }
  const me = staff.find((s) => s.canLead) ?? staff[0];
  const body = { title: `${pick(MATTER_TITLES)} - ${opposing}`, description: 'Seeded test matter.', categoryId: pick(categories).id, clientId: owner.id, priority: pick(['LOW', 'MEDIUM', 'MEDIUM', 'HIGH', 'URGENT']),
    court: pick(COURTS), jurisdiction: 'Rwanda', conflictCheckId: chk.data.id, supportingUserIds: staff.map((s) => s.id).filter((id) => id !== me?.id).slice(0, 2) };
  let r = await call(t, 'POST', '/matters', body);
  if (r.status >= 300) r = await call(t, 'POST', '/matters', { ...body, supportingUserIds: [] });
  note('matters', r.status === 201, r.error?.message ?? r.status);
  if (r.status === 201) {
    matters.push({ id: r.data.id, token: t, clientId: owner.id });
    if (i % 4 !== 3) await call(t, 'POST', `/matters/${r.data.id}/status`, { status: 'ACTIVE' });
  }
}
for (const m of existing) if (m.id && !matters.some((x) => x.id === m.id)) matters.push({ id: m.id, token: L0, clientId: m.clientId });
const mine = (n) => matters[n % matters.length];

// time entries and expenses
for (let i = 0; i < want.time; i++) {
  const m = mine(i);
  const r = await call(m.token, 'POST', '/billing/time-entries', { matterId: m.id, workDate: iso(daysFrom(-between(1, 120))), hours: pick([0.5, 0.75, 1, 1.5, 2, 2.5, 3, 4]), hourlyRate: pick([30000, 40000, 50000, 65000, 80000, 120000]), billable: rnd() > 0.12, description: pick(WORK) });
  note('time entries', r.status === 201, r.error?.message ?? r.status);
}
for (let i = 0; i < want.expenses; i++) {
  const m = mine(i);
  let r = await call(T.acc, 'POST', '/billing/expenses', { matterId: m.id, incurredOn: iso(daysFrom(-between(1, 120))), amount: between(2, 90) * 1000, description: pick(COSTS), billable: rnd() > 0.15 });
  if (r.status >= 300) r = await call(m.token, 'POST', '/billing/expenses', { matterId: m.id, incurredOn: iso(daysFrom(-between(1, 120))), amount: between(2, 90) * 1000, description: pick(COSTS), billable: true });
  note('expenses', r.status === 201, r.error?.message ?? r.status);
}

// invoices: a mix of draft, issued, part-paid, paid and overdue
const unbilled = async (m) => ({
  time: ((await call(m.token, 'GET', `/billing/time-entries?matterId=${m.id}&unbilled=true`)).data ?? []).filter((x) => x.billable && !x.invoiceId).slice(0, 4),
  exp: ((await call(T.acc, 'GET', `/billing/expenses?matterId=${m.id}&unbilled=true`)).data ?? []).filter((x) => x.billable && !x.invoiceId).slice(0, 3),
});
let made = 0;
for (let i = 0; made < want.invoices && i < matters.length * 3; i++) {
  const m = mine(i);
  const u = await unbilled(m);
  if (!u.time.length && !u.exp.length) continue;
  const kind = made % 5; // 0 draft, 1 issued, 2 part-paid, 3 paid, 4 overdue
  const body = { matterId: m.id, taxRate: 18, dueDate: iso(daysFrom(kind === 4 ? -between(5, 40) : between(5, 45))), timeEntryIds: u.time.map((x) => x.id), expenseIds: u.exp.map((x) => x.id), notes: 'Seeded invoice' };
  const r = await call(T.acc, 'POST', '/billing/invoices', body);
  if (r.status !== 201) { note('invoices', false, r.error?.message ?? r.status); continue; }
  made++;
  note('invoices', true);
  const id = r.data.summary.id;
  if (kind === 0) continue;
  const issued = await call(T.acc, 'POST', `/billing/invoices/${id}/issue`);
  if (issued.status !== 200) { note('issued', false, issued.error?.message ?? issued.status); continue; }
  const total = issued.data.summary.total;
  const payment = kind === 2 ? Math.round(total * pick([0.3, 0.5, 0.6]) / 100) * 100 : kind === 3 ? total : 0;
  if (payment > 0) {
    const p = await call(T.acc, 'POST', `/billing/invoices/${id}/payments`, { amount: payment, method: pick(['MOBILE_MONEY', 'BANK_TRANSFER', 'CASH']), reference: `SEED-${between(10000, 99999)}`, paidOn: iso(daysFrom(-between(0, 20))), idempotencyKey: crypto.randomUUID() });
    note('payments', p.status === 200, p.error?.message ?? p.status);
  }
}

// tasks
const taskIds = [];
for (let i = 0; i < want.tasks; i++) {
  const m = mine(i);
  // Only people who can see the matter can be given its tasks, so try the others until one is accepted.
  const body = { title: pick(TASKS), description: 'Seeded test task.', matterId: m.id, priority: pick(['LOW', 'NORMAL', 'NORMAL', 'HIGH', 'URGENT']), dueDate: iso(daysFrom(between(-14, 45))) };
  let r = { status: 0 };
  for (const s of [...staff].sort(() => rnd() - 0.5)) { r = await call(m.token, 'POST', '/tasks', { ...body, assigneeId: s.id }); if (r.status === 201) break; }
  note('tasks', r.status === 201, r.error?.message ?? r.status);
  if (r.status === 201) taskIds.push({ id: r.data.id, token: m.token });
}
for (const [n, t] of taskIds.entries()) if (n % 4 === 0) await call(t.token, 'POST', `/tasks/${t.id}/status`, { status: pick(['IN_PROGRESS', 'DONE', 'DONE']) });

// calendar
for (let i = 0; i < want.events; i++) {
  const m = mine(i);
  const start = daysFrom(between(-20, 60)); start.setHours(between(8, 16), pick([0, 30]), 0, 0);
  const end = new Date(start.getTime() + pick([1, 1.5, 2, 3]) * 3_600_000);
  const type = pick(EVENT_TYPES);
  const r = await call(m.token, 'POST', '/calendar/events', { eventType: type, title: `${type[0]}${type.slice(1).toLowerCase()} - ${pick(MATTER_TITLES)}`, description: 'Seeded test event.', matterId: m.id,
    startsAt: start.toISOString(), endsAt: end.toISOString(), location: type === 'HEARING' ? pick(COURTS) : pick(['Office, Kigali', 'Client premises', 'Video call']), court: type === 'HEARING' ? pick(COURTS) : undefined });
  note('events', r.status === 201, r.error?.message ?? r.status);
}

// documents (small text and PDF files)
const pdf = (title) => `%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 300 100]>>endobj\n% ${title}\ntrailer<</Root 1 0 R>>\n%%EOF\n`;
const DOCS = ['Engagement letter', 'Power of attorney', 'Witness statement', 'Court summons', 'Lease agreement', 'Land title certificate (copy)', 'Company registration extract', 'Demand letter', 'Settlement offer', 'Hearing minutes', 'Tax clearance certificate', 'Notice of appeal'];
for (let i = 0; i < want.documents; i++) {
  const m = mine(i);
  const title = `${pick(DOCS)} ${between(1, 99)}`;
  const asPdf = i % 2 === 0;
  const form = new FormData();
  form.append('file', new Blob([asPdf ? pdf(title) : `${title}\n\nSeeded test document for matter ${m.id}.\n`], { type: asPdf ? 'application/pdf' : 'text/plain' }), `${title.replace(/[^\w]+/g, '-')}.${asPdf ? 'pdf' : 'txt'}`);
  form.append('title', title);
  form.append('matterId', m.id);
  form.append('confidentiality', pick(['INTERNAL', 'INTERNAL', 'CONFIDENTIAL']));
  const r = await call(m.token, 'POST', '/documents', undefined, form);
  note('documents', r.status === 201, r.error?.message ?? r.status);
}

console.log('\nResult');
for (const [k, v] of Object.entries(tally)) console.log(`  ${k.padEnd(14)} added ${String(v.ok).padStart(3)}${v.failed ? `, failed ${v.failed}: ${[...v.why].slice(0, 2).join(' | ')}` : ''}`);
const after = {
  clients: await total(L0, '/clients?size=1'), matters: await total(L0, '/matters?size=1'), invoices: await total(T.acc, '/billing/invoices'),
  time: await total(L0, '/billing/time-entries'), expenses: await total(T.acc, '/billing/expenses'), tasks: await total(L0, '/tasks?scope=all'),
  events: await total(L0, '/calendar/events'), documents: await total(L0, '/documents?size=1'),
};
console.log('Now   :', JSON.stringify(after));
