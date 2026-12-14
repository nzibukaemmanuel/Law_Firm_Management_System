import { CalendarEvent, TaskItem, UserSummary } from '../core/models';
import { groupByDay, nextTwoWeeks } from './calendar/calendar.util';
import { whyNotAllowed } from './login/login.page';
import { counts, filterTasks } from './tasks/tasks.util';
import { buildTimeEntry } from './time/time.util';

const ev = (id: string, startsAt: string, status = 'SCHEDULED'): CalendarEvent => ({ id, eventType: 'HEARING', title: id, startsAt, status, attendees: [] });
const task = (id: string, status: TaskItem['status'], overdue = false): TaskItem => ({ id, title: id, priority: 'MEDIUM', status, overdue, canChangeStatus: true });
const user = (over: Partial<UserSummary>): UserSummary => ({ id: 'u', email: 'e', fullName: 'F', roles: [], permissions: ['TASK_READ'], mfaEnabled: false, ...over });

describe('calendar grouping', () => {
  const today = new Date(2026, 11, 14, 9, 0);
  it('groups by local day, labels today and tomorrow, sorts, and drops cancelled events', () => {
    const groups = groupByDay([
      ev('c', new Date(2026, 11, 16, 8, 0).toISOString()),
      ev('b', new Date(2026, 11, 14, 15, 0).toISOString()),
      ev('a', new Date(2026, 11, 14, 8, 0).toISOString()),
      ev('x', new Date(2026, 11, 15, 8, 0).toISOString(), 'CANCELLED'),
      ev('t', new Date(2026, 11, 15, 10, 0).toISOString()),
    ], today);
    expect(groups.map((g) => g.label).slice(0, 2)).toEqual(['Today', 'Tomorrow']);
    expect(groups[0].events.map((e) => e.id)).toEqual(['a', 'b']);
    expect(groups[1].events.map((e) => e.id)).toEqual(['t']);
    expect(groups).toHaveLength(3);
  });
  it('asks for the next two weeks from the start of today', () => {
    const r = nextTwoWeeks(new Date(2026, 11, 14, 15, 30));
    expect(new Date(r.from).getHours()).toBe(0);
    expect((new Date(r.to).getTime() - new Date(r.from).getTime()) / 86400000).toBeGreaterThanOrEqual(13.9);
  });
});

describe('task filters', () => {
  const all = [task('1', 'OPEN'), task('2', 'IN_PROGRESS', true), task('3', 'DONE', true), task('4', 'CANCELLED')];
  it('separates open, overdue and done', () => {
    expect(filterTasks(all, 'open').map((t) => t.id)).toEqual(['1', '2']);
    expect(filterTasks(all, 'overdue').map((t) => t.id)).toEqual(['2']); // a finished task is never overdue
    expect(filterTasks(all, 'done').map((t) => t.id)).toEqual(['3']);
    expect(counts(all)).toEqual({ open: 2, overdue: 1, done: 1 });
  });
});

describe('time entry validation', () => {
  const ok = { matterId: 'm1', workDate: '2026-12-14T00:00:00', hours: '1.5', hourlyRate: '50000', billable: true, description: ' Drafted the reply ' };
  it('builds the request body', () => {
    const r = buildTimeEntry(ok);
    expect(r).toEqual({ ok: true, payload: { matterId: 'm1', workDate: '2026-12-14', hours: 1.5, hourlyRate: 50000, billable: true, description: 'Drafted the reply' } });
  });
  it.each([
    [{ matterId: '' }, 'Choose a matter.'],
    [{ workDate: '' }, 'Choose the date you worked.'],
    [{ hours: '0' }, 'Hours must be between 0.01 and 24.'],
    [{ hours: '25' }, 'Hours must be between 0.01 and 24.'],
    [{ hours: 'abc' }, 'Hours must be between 0.01 and 24.'],
    [{ hourlyRate: '1.5' }, 'The hourly rate must be a whole number of RWF.'],
    [{ hourlyRate: '-1' }, 'The hourly rate must be a whole number of RWF.'],
    [{ description: '   ' }, 'Say what you did.'],
    [{ description: 'x'.repeat(501) }, 'Keep the description under 500 characters.'],
  ])('rejects %j', (change, message) => {
    expect(buildTimeEntry({ ...ok, ...change })).toEqual({ ok: false, message });
  });
});

describe('who may use the app', () => {
  it('lets staff in', () => expect(whyNotAllowed(user({}))).toBeNull());
  it('sends a client away from the staff app', () => expect(whyNotAllowed(user({ permissions: ['PORTAL_ACCESS'] }))).toContain('firm staff'));
  it('asks a partner to set up MFA on the web first', () => expect(whyNotAllowed(user({ mfaSetupRequired: true, permissions: [] }))).toContain('multi-factor'));
});
