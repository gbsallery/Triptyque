import { redirect } from '@sveltejs/kit';
import { resolve } from '$app/paths';
import type { PageLoad } from './$types';

/** The Library opens on its first tab. */
export const load: PageLoad = () => redirect(307, resolve('/library/membership'));
