<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';

	/** The Library's sources, one tab each; a tab stays current on the pages beneath it. */
	const tabs = [
		{ label: 'Meural membership', href: resolve('/library/membership') },
		{ label: 'Photoprism', href: resolve('/library/photoprism') },
		{ label: 'Meural cloud', href: resolve('/library/cloud') }
	];
	const current = $derived(
		tabs.find((t) => page.url.pathname === t.href || page.url.pathname.startsWith(`${t.href}/`))
	);
</script>

<nav class="mb-6 flex gap-1 border-b border-gray-200" aria-label="Library sources">
	{#each tabs as tab (tab.href)}
		<a
			href={tab.href}
			aria-current={tab === current ? 'page' : undefined}
			class={tab === current
				? '-mb-px border-b-2 border-gray-900 px-3 py-2 text-sm font-medium'
				: 'px-3 py-2 text-sm text-gray-500 hover:text-gray-900'}
		>
			{tab.label}
		</a>
	{/each}
</nav>
