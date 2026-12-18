import { api, ApiError, type Device, type Room } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch, url }) => {
	const selected = url.searchParams.get('room');
	try {
		const [devices, rooms] = await Promise.all([
			api<Device[]>('devices', { fetcher: fetch }),
			api<Room[]>('rooms', { fetcher: fetch })
		]);
		return { devices, rooms, selected, problem: null };
	} catch (e) {
		const problem =
			e instanceof ApiError && e.status === 409
				? ('not-connected' as const)
				: e instanceof Error
					? e.message
					: String(e);
		return { devices: null, rooms: [] as Room[], selected, problem };
	}
};
