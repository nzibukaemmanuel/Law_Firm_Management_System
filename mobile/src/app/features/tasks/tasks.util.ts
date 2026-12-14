import { TaskItem } from '../../core/models';

export type TaskFilter = 'open' | 'overdue' | 'done';

/** What each filter shows. "Open" means not finished; "overdue" is the subset that is past its due date. */
export function filterTasks(tasks: TaskItem[], filter: TaskFilter): TaskItem[] {
  switch (filter) {
    case 'overdue': return tasks.filter((t) => t.overdue && (t.status === 'OPEN' || t.status === 'IN_PROGRESS'));
    case 'done': return tasks.filter((t) => t.status === 'DONE');
    default: return tasks.filter((t) => t.status === 'OPEN' || t.status === 'IN_PROGRESS');
  }
}

export function counts(tasks: TaskItem[]): Record<TaskFilter, number> {
  return { open: filterTasks(tasks, 'open').length, overdue: filterTasks(tasks, 'overdue').length, done: filterTasks(tasks, 'done').length };
}
