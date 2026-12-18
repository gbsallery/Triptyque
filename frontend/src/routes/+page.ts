import { api, ApiError, type Device, type NowShowing, type Room } from '#lib';
import type { PageLoad } from './$types';

type NowShowingByDevice = Record<number, Promise<NowShowing | null>>;

export const load: PageLoad = async ({ fetch, url }) => {
	const selected = url.searchParams.get('room');
	try {
		const [devices, rooms] = await Promise.all([
			api<Device[]>('devices', { fetcher: fetch }),
			api<Room[]>('rooms', { fetcher: fetch })
		]);
		// Not awaited: each frame's text arrives when its canvas answers, without holding up the page.
		const nowShowing: NowShowingByDevice = {};
		for (const d of devices) {
			nowShowing[d.id] = api<NowShowing>(`devices/${d.id}/now-showing`, { fetcher: fetch }).catch(
				() => null
			);
		}
		return { devices, rooms, selected, nowShowing, problem: null };
	} catch (e) {
		const nowShowing: NowShowingByDevice = {};
		const problem =
			e instanceof ApiError && e.status === 409
				? ('not-connected' as const)
				: e instanceof Error
					? e.message
					: String(e);
		return {
			devices: null,
			rooms: [] as Room[],
			selected,
			nowShowing,
			problem
		};
	}
};
