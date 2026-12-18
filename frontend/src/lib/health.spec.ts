import { describe, expect, it } from 'vitest';
import { ago, describeFailure, percent } from './health';

describe('ago', () => {
	const now = 1_000_000;
	it('reads naturally', () => {
		expect(ago(null, now)).toBe('never');
		expect(ago(now - 20, now)).toBe('just now');
		expect(ago(now - 26 * 60, now)).toBe('26 min ago');
		expect(ago(now - 5 * 3600, now)).toBe('5 h ago');
		expect(ago(now - 3 * 86400, now)).toBe('3 days ago');
	});
});

describe('percent', () => {
	it('rounds, and has nothing to say without checks', () => {
		expect(percent(2, 3)).toBe(67);
		expect(percent(0, 0)).toBeNull();
	});
});

describe('describeFailure', () => {
	it('explains known codes and tidies unknown ones', () => {
		expect(describeFailure('NO_ROUTE')).toBe('nothing answered at the address');
		expect(describeFailure('SOMETHING_NEW')).toBe('something new');
		expect(describeFailure(null)).toBe('failed');
	});
});
