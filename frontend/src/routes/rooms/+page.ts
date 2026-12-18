import { redirect } from '@sveltejs/kit';
import { resolve } from '$app/paths';
import type { PageLoad } from './$types';

/** Rooms are managed on the Devices page now; keep old links working. */
export const load: PageLoad = () => {
	redirect(308, resolve('/devices'));
};
