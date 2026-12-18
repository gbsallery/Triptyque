import { describe, expect, it } from 'vitest';
import type { Schedule } from './api';
import { addable, draftOf, isChanged, until } from './schedule';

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
