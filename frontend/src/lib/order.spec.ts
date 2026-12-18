import { describe, expect, it } from 'vitest';
import type { Device } from './api';
import { nameRank, orderByName } from './order';

const device = (id: number, name: string): Device =>
	({ id, name, status: 'online', orientation: 'horizontal' }) as Device;
const names = (devices: Device[]) => devices.map((d) => d.name);

describe('orderByName', () => {
	it('orders left, middle, right', () => {
		const devices = [
			device(1, 'Dining Room middle'),
			device(2, 'Dining room right'),
			device(3, 'Dining room left')
		];
		expect(names(orderByName(devices))).toEqual([
			'Dining room left',
			'Dining Room middle',
			'Dining room right'
		]);
	});

	it('orders by number, numerically', () => {
		const devices = [device(1, 'Hall 10'), device(2, 'Hall 2'), device(3, 'Hall 1')];
		expect(names(orderByName(devices))).toEqual(['Hall 1', 'Hall 2', 'Hall 10']);
	});

	it('treats centre and center as middle', () => {
		const devices = [device(1, 'Right'), device(2, 'Centre'), device(3, 'Left')];
		expect(names(orderByName(devices))).toEqual(['Left', 'Centre', 'Right']);
	});

	it('leaves the order alone when not every name suggests a position', () => {
		const devices = [device(1, 'Landing'), device(2, 'Dining room left')];
		expect(orderByName(devices)).toEqual(devices);
	});

	it('leaves the order alone when names suggest different kinds of position', () => {
		const devices = [device(1, 'Right'), device(2, 'Hall 1')];
		expect(orderByName(devices)).toEqual(devices);
	});

	it('matches whole words only', () => {
		expect(nameRank('Bright room')).toBeNull();
		expect(nameRank('Leftover')).toBeNull();
	});
});
