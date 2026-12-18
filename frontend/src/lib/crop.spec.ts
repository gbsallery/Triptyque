import { describe, expect, it } from 'vitest';
import { cropBox } from './crop';

describe('cropBox', () => {
	it('shows all of a 16:9 image', () =>
		expect(cropBox(1920, 1080)).toEqual({ left: 0, top: 0, width: 100, height: 100 }));
	it('cuts the top and bottom off a 4:3 landscape', () => {
		const box = cropBox(4000, 3000);
		expect(box.width).toBe(100);
		expect(box.height).toBeCloseTo(75);
		expect(box.top).toBeCloseTo(12.5);
	});
	it('cuts the sides off a 3:4 portrait, on a portrait canvas', () => {
		const box = cropBox(3000, 4000);
		expect(box.height).toBe(100);
		expect(box.width).toBeCloseTo(75);
		expect(box.left).toBeCloseTo(12.5);
	});
	it('cuts the sides off a panorama', () => {
		const box = cropBox(3600, 1000);
		expect(box.height).toBe(100);
		expect(box.width).toBeCloseTo(49.38, 1);
		expect(box.left).toBeCloseTo(25.31, 1);
	});
	it('puts a square on a landscape canvas', () =>
		expect(cropBox(1000, 1000).height).toBeCloseTo(56.25));
});
