import { describe, expect, it } from 'vitest';
import type { Schedule } from './api';
import { addable, draftOf, isChanged, playOf, until } from './schedule';

const schedule: Schedule = {
	roomId: 'r1',
	collections: ['Sea', 'Hills'],
	order: 'random',
	mode: 'all',
	intervalMinutes: 5,
	enabled: false
};

describe('drafts', () => {
	it('start unchanged and notice edits', () => {
		const draft = draftOf(schedule);
		expect(isChanged(draft, schedule)).toBe(false);
		draft.collections.reverse();
		expect(isChanged(draft, schedule)).toBe(true);
		expect(schedule.collections).toEqual(['Sea', 'Hills']);
	});
});

describe('addable', () => {
	it('offers the collections not yet chosen, alphabetically', () => {
		expect(addable(['Sea', 'Family', 'Architecture', 'Hills'], ['Sea'])).toEqual([
			'Architecture',
			'Family',
			'Hills'
		]);
	});
});

describe('until', () => {
	it('counts down in seconds, then minutes', () => {
		expect(until(1000, 940_000)).toBe('in 1 min');
		expect(until(1000, 970_000)).toBe('in 30 s');
		expect(until(1000, 1_000_000)).toBe('any moment');
		expect(until(1300, 1_000_000)).toBe('in 5 min');
	});
});

describe('play settings per collection', () => {
	it("fall back to the schedule's, and count as a change when one is set", () => {
		const draft = draftOf(schedule);
		expect(playOf(draft, 'Hills')).toEqual({ order: 'random', mode: 'all' });
		draft.plays = { ...draft.plays, Hills: { order: 'triptychs', mode: 'all' } };
		expect(isChanged(draft, schedule)).toBe(true);
		const saved = {
			...schedule,
			plays: { Hills: { order: 'triptychs', mode: 'all' } }
		} as Schedule;
		expect(isChanged(draftOf(saved), saved)).toBe(false);
		expect(playOf(draftOf(saved), 'Sea')).toEqual({ order: 'random', mode: 'all' });
	});
});
