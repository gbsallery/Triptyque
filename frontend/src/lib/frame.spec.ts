import { describe, expect, it } from 'vitest';
import { screenColour } from './frame';

describe('screenColour', () => {
	it("maps Meural's background names", () => {
		expect(screenColour('grey')).toBe('#6b6b6b');
		expect(screenColour('Gray')).toBe('#6b6b6b');
		expect(screenColour('white')).toBe('#f4f4f2');
		expect(screenColour('black')).toBe('#0b0b0b');
	});

	it('falls back to black', () => {
		expect(screenColour(null)).toBe('#0b0b0b');
		expect(screenColour('chartreuse')).toBe('#0b0b0b');
	});
});
