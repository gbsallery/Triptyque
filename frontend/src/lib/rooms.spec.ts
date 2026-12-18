import { describe, expect, it } from 'vitest';
import type { Device } from './api';
import { roomOf, roomTabs, UNASSIGNED, type Room } from './rooms';

const device = (id: number, name: string): Device => ({
	id,
	name,
	status: 'online',
	orientation: 'vertical',
	localIp: null,
	currentImage: null
});

const devices = [device(1, 'Left'), device(2, 'Middle'), device(3, 'Right'), device(4, 'Landing')];

describe('roomTabs', () => {
	it('gives one tab per room, in room order, with canvases in the order their names suggest', () => {
		const rooms: Room[] = [
			{ id: 'd', name: 'Dining', deviceIds: [3, 1, 2] },
			{ id: 'l', name: 'Landing', deviceIds: [4] }
		];

		const tabs = roomTabs(rooms, devices);

		expect(tabs.map((t) => t.name)).toEqual(['Dining', 'Landing']);
		expect(tabs[0].devices.map((d) => d.name)).toEqual(['Left', 'Middle', 'Right']);
	});

	it('keeps the assigned order when the names suggest none', () => {
		const named = [device(1, 'Hall'), device(2, 'Stairs'), device(3, 'Study')];
		const tabs = roomTabs([{ id: 'h', name: 'House', deviceIds: [3, 1, 2] }], named);

		expect(tabs[0].devices.map((d) => d.name)).toEqual(['Study', 'Hall', 'Stairs']);
	});

	it('adds an Unassigned tab only when needed', () => {
		const tabs = roomTabs([{ id: 'd', name: 'Dining', deviceIds: [1, 2] }], devices);

		expect(tabs.at(-1)).toMatchObject({ id: UNASSIGNED, name: 'Unassigned' });
		expect(tabs.at(-1)?.devices.map((d) => d.id)).toEqual([3, 4]);
	});

	it('ignores devices the account no longer has', () => {
		const tabs = roomTabs([{ id: 'd', name: 'Dining', deviceIds: [1, 99] }], [device(1, 'Left')]);

		expect(tabs).toHaveLength(1);
		expect(tabs[0].devices.map((d) => d.id)).toEqual([1]);
	});
});

describe('roomOf', () => {
	it('finds the room holding a device', () => {
		const rooms: Room[] = [{ id: 'd', name: 'Dining', deviceIds: [1] }];
		expect(roomOf(rooms, 1)?.name).toBe('Dining');
		expect(roomOf(rooms, 2)).toBeUndefined();
	});
});
