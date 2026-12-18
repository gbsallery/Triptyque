<script lang="ts">
	import { resolve } from '$app/paths';
	import { AddToCollection, paragraphs } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	const playlist = $derived(data.detail.playlist);
	const items = $derived(data.detail.items);
	const about = $derived(paragraphs(playlist.description));
</script>

<nav class="text-sm" aria-label="Breadcrumb">
	<a class="text-gray-600 underline hover:text-gray-900" href={resolve('/discover')}>Discover</a>
	<span class="text-gray-400">/</span>
	<span class="font-medium">{playlist.name}</span>
</nav>

<div class="mt-4 flex flex-col gap-6 md:flex-row">
	<img
		src={`/api/discover/covers/${playlist.id}`}
		alt=""
		class="aspect-[4/3] w-full max-w-xs shrink-0 rounded bg-gray-100 object-contain"
		onerror={(e) => e.currentTarget.classList.add('invisible')}
	/>
	<div class="min-w-0">
		<h1 class="text-2xl font-semibold">{playlist.name}</h1>
		<p class="mt-1 text-sm text-gray-500">
			{items.length} artworks{playlist.orientation
				? ` · ${playlist.orientation}`
				: ''}{playlist.premium ? ' · Premium' : ''}
		</p>
		<div class="mt-3">
			<AddToCollection
				source={{ kind: 'meural-playlist', ref: String(playlist.id), title: playlist.name }}
			/>
		</div>
		{#if playlist.categories.length > 0}
			<ul class="mt-3 flex flex-wrap gap-1.5 text-xs">
				{#each playlist.categories as category (category)}
					<li class="rounded bg-gray-100 px-2 py-0.5">{category}</li>
				{/each}
			</ul>
		{/if}
		<!-- Only http(s) links from Meural's Markdown are kept; nothing is injected as HTML. -->
		<!-- eslint-disable svelte/no-navigation-without-resolve -->
		{#each about as paragraph, i (i)}
			<p class="mt-3 max-w-prose text-sm text-gray-700">
				{#each paragraph as segment, j (j)}
					{#if segment.href}
						<a class="underline" href={segment.href} target="_blank" rel="noopener noreferrer">
							{segment.text}
						</a>
					{:else}
						{segment.text}
					{/if}
				{/each}
			</p>
		{/each}
		<p class="mt-3 text-sm">
			<a
				class="text-gray-600 underline"
				href={`https://my.meural.netgear.com/playlists/${playlist.id}`}
				target="_blank"
				rel="noopener noreferrer"
			>
				Open on Meural's site
			</a>
		</p>
		<!-- eslint-enable svelte/no-navigation-without-resolve -->
	</div>
</div>

<ul class="mt-8 grid grid-cols-2 gap-5 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6">
	{#each items as item (item.id)}
		<li class="min-w-0">
			<div class="aspect-square overflow-hidden rounded bg-gray-100">
				<img
					src={`/api/discover/thumbs/${item.id}`}
					alt=""
					loading="lazy"
					class="h-full w-full object-contain"
					onerror={(e) => e.currentTarget.classList.add('invisible')}
				/>
			</div>
			<p class="mt-1.5 truncate text-sm font-medium" title={item.title ?? ''}>
				{item.title ?? 'Untitled'}
			</p>
			<p class="truncate text-xs text-gray-500" title={item.artist ?? ''}>
				{[item.artist, item.year].filter(Boolean).join(', ') || '—'}
			</p>
		</li>
	{/each}
</ul>
