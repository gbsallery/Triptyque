import type { CollectionPlay, PickOrder, RefreshMode, Schedule, ScheduleUpdate } from './api';

export const ORDERS: { value: PickOrder; label: string }[] = [
	{ value: 'in-order', label: 'In order' },
	{ value: 'random', label: 'At random' },
	{ value: 'triptychs', label: 'Triptychs only' }
];

export const MODES: { value: RefreshMode; label: string }[] = [
	{ value: 'all', label: 'Change every canvas' },
	{ value: 'one-at-random', label: 'Change one canvas, at random' },
	{ value: 'oldest', label: 'Change the canvas that changed longest ago' }
];

/** How a schedule (or draft) plays a collection: its own choice, else the schedule's defaults. */
export function playOf(schedule: ScheduleUpdate, collection: string): CollectionPlay {
	return schedule.plays?.[collection] ?? { order: schedule.order, mode: schedule.mode };
}

/** The editable part of a schedule, with a play setting for every collection, in the collections' order. */
export function draftOf(schedule: ScheduleUpdate): ScheduleUpdate {
	const { collections, order, mode, intervalMinutes, enabled } = schedule;
	const plays = Object.fromEntries(collections.map((c) => [c, { ...playOf(schedule, c) }]));
	return { collections: [...collections], order, mode, intervalMinutes, enabled, plays };
}

/** Whether a draft differs from the saved schedule. */
export function isChanged(draft: ScheduleUpdate, saved: Schedule): boolean {
	return JSON.stringify(draftOf(draft)) !== JSON.stringify(draftOf(saved));
}

/** Collections that could still be added: those not already in the schedule, by name. */
export function addable(all: string[], chosen: string[]): string[] {
	return all.filter((name) => !chosen.includes(name)).sort((a, b) => a.localeCompare(b));
}

/** "in 4 min", "in 30 s" or "any moment" until the epoch-seconds `at`. */
export function until(at: number, nowMillis: number = Date.now()): string {
	const seconds = Math.round(at - nowMillis / 1000);
	if (seconds <= 0) return 'any moment';
	if (seconds < 60) return `in ${seconds} s`;
	return `in ${Math.round(seconds / 60)} min`;
}
