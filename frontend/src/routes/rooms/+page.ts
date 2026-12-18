import { api, ApiError, type Device, type Room } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const rooms = await api<Room[]>('rooms', { fetcher: fetch });
	try {
		return { rooms, devices: await api<Device[]>('devices', { fetcher: fetch }), problem: null };
	} catch (e) {
		const problem =
			e instanceof ApiError && e.status === 409
				? ('not-connected' as const)
				: e instanceof Error
					? e.message
					: String(e);
		return { rooms, devices: [] as Device[], problem };
	}
};
