<script lang="ts">
	import './layout.css';
	import favicon from '#lib/assets/favicon.svg';
	import { page } from '$app/state';
	import { resolve } from '$app/paths';
	import type { LayoutProps } from './$types';

	let { children }: LayoutProps = $props();

	const links = [
		{ href: resolve('/'), label: 'Home' },
		{ href: resolve('/library'), label: 'Library' },
		{ href: resolve('/curation'), label: 'Curation' },
		{ href: resolve('/schedule'), label: 'Schedule' },
		{ href: resolve('/devices'), label: 'Devices' },
		{ href: resolve('/health'), label: 'Health' }
	];
	/** A section's link stays current on the pages beneath it (the Library's tabs, a collection). */
	const isCurrent = (href: string) =>
		page.url.pathname === href ||
		(href !== resolve('/') && page.url.pathname.startsWith(`${href}/`));
</script>

<svelte:head>
	<link rel="icon" href={favicon} />
	<title>Triptyque</title>
</svelte:head>

<header class="border-b border-gray-200 bg-white">
	<nav class="mx-auto flex max-w-6xl items-center gap-6 px-6 py-3">
		<span class="text-lg font-semibold">Triptyque</span>
		{#each links as link (link.href)}
			<a
				href={link.href}
				class={isCurrent(link.href) ? 'font-medium text-gray-900' : 'text-gray-500'}
				aria-current={isCurrent(link.href) ? 'page' : undefined}
			>
				{link.label}
			</a>
		{/each}
	</nav>
</header>

<main class="mx-auto max-w-6xl px-6 py-8">
	{@render children()}
</main>
