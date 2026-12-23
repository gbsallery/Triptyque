import type { Device } from './api';
import { orderByName } from './order';

/** `ordered` is true once the user has arranged the room's canvases by hand. */
export type Room = {
	id: string;
	name: string;
	deviceIds: number[];
	ordered?: boolean;
	/** Whether its canvases have been told to sleep. */
	asleep?: boolean;
};

/** Pseudo-room id for devices that are not in any room. */
export const UNASSIGNED = 'unassigned';

export type RoomTab = { id: string; name: string; devices: Device[] };

/**
 * The tabs to show on the home page: one per room, in order, plus "Unassigned" when any device is in
 * no room. Device ids in a room that the account no longer has are ignored. Within a tab, canvases are
 * in the order the user arranged them; failing that, the order their names suggest (see `orderByName`);
 * failing that, the order they were assigned.
 */
export function roomTabs(rooms: Room[], devices: Device[]): RoomTab[] {
	const byId = new Map(devices.map((d) => [d.id, d]));
	const tabs: RoomTab[] = rooms.map((room) => ({
		id: room.id,
		name: room.name,
		devices: inOrder(
			room,
			room.deviceIds.flatMap((id) => byId.get(id) ?? [])
		)
	}));
	const assigned = new Set(rooms.flatMap((r) => r.deviceIds));
	const unassigned = devices.filter((d) => !assigned.has(d.id));
	if (unassigned.length > 0) {
		tabs.push({ id: UNASSIGNED, name: 'Unassigned', devices: orderByName(unassigned) });
	}
	return tabs;
}

function inOrder(room: Room, devices: Device[]): Device[] {
	return room.ordered ? devices : orderByName(devices);
}

/** `ids` with the item at `from` moved to index `to` (clamped to the list). */
export function move<T>(ids: T[], from: number, to: number): T[] {
	if (from < 0 || from >= ids.length) return ids;
	const target = Math.max(0, Math.min(ids.length - 1, to));
	const result = [...ids];
	const [item] = result.splice(from, 1);
	result.splice(target, 0, item);
	return result;
}

/** The room a device is in, if any. */
export function roomOf(rooms: Room[], deviceId: number): Room | undefined {
	return rooms.find((r) => r.deviceIds.includes(deviceId));
}
