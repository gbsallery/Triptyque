import {
	api,
	type Account,
	type Device,
	type LibraryView,
	type Room,
	type ScheduleView
} from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const [account, rooms, schedules, library] = await Promise.all([
		api<Account>('meural/account', { fetcher: fetch }),
		api<Room[]>('rooms', { fetcher: fetch }),
		api<ScheduleView[]>('schedules', { fetcher: fetch }),
		api<LibraryView>('library', { fetcher: fetch })
	]);
	let devices: Device[] = [];
	if (account.connected) {
		devices = await api<Device[]>('devices', { fetcher: fetch }).catch(() => []);
	}
	return { rooms, schedules, library, devices };
};
