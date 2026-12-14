import { CalendarEvent } from '../../core/models';

export interface DayGroup { key: string; label: string; events: CalendarEvent[]; }

const dayKey = (d: Date): string => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

/** Groups events by the day they start, in the device's time zone, earliest first. Cancelled events are left out. */
export function groupByDay(events: CalendarEvent[], today: Date = new Date()): DayGroup[] {
  const sorted = events.filter((e) => e.status !== 'CANCELLED').sort((a, b) => a.startsAt.localeCompare(b.startsAt));
  const tomorrow = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 1);
  const groups = new Map<string, DayGroup>();
  for (const e of sorted) {
    const d = new Date(e.startsAt);
    const key = dayKey(d);
    if (!groups.has(key)) {
      const label = key === dayKey(today) ? 'Today' : key === dayKey(tomorrow) ? 'Tomorrow'
        : d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' });
      groups.set(key, { key, label, events: [] });
    }
    groups.get(key)!.events.push(e);
  }
  return [...groups.values()];
}

/** The next two weeks, from the start of today, as the ISO times the API expects. */
export function nextTwoWeeks(now: Date = new Date()): { from: string; to: string } {
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const end = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 14);
  return { from: start.toISOString(), to: end.toISOString() };
}
