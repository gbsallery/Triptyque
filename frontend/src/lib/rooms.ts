import type { Device } from './api';
import { orderByName } from './order';

export type Room = { id: string; name: string; deviceIds: number[] };

/** Pseudo-room id for devices that are not in any room. */
export const UNASSIGNED = 'unassigned';

export type RoomTab = { id: string; name: string; devices: Device[] };

/**
 * The tabs to show on the home page: one per room, in order, plus "Unassigned" when any device is in
 * no room. Device ids in a room that the account no longer has are ignored. Within a tab, canvases are
 * in the order their names suggest (see `orderByName`), else the order they were assigned.
 */
export function roomTabs(rooms: Room[], devices: Device[]): RoomTab[] {
	const byId = new Map(devices.map((d) => [d.id, d]));
	const tabs: RoomTab[] = rooms.map((room) => ({
		id: room.id,
		name: room.name,
		devices: orderByName(room.deviceIds.flatMap((id) => byId.get(id) ?? []))
	}));
	const assigned = new Set(rooms.flatMap((r) => r.deviceIds));
	const unassigned = devices.filter((d) => !assigned.has(d.id));
	if (unassigned.length > 0) {
		tabs.push({ id: UNASSIGNED, name: 'Unassigned', devices: orderByName(unassigned) });
	}
	return tabs;
}

/** The room a device is in, if any. */
export function roomOf(rooms: Room[], deviceId: number): Room | undefined {
	return rooms.find((r) => r.deviceIds.includes(deviceId));
}
