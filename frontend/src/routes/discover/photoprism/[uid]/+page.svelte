<script lang="ts">
	import { resolve } from '$app/paths';
	import { AddToCollection, api, type PhotoprismAlbumPage, type PhotoprismPhoto } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Starts with the first page from the load, then grows as more are fetched.
	// svelte-ignore state_referenced_locally
	let photos = $state<PhotoprismPhoto[]>(data.first.photos);
	// svelte-ignore state_referenced_locally
	let next = $state<number | null>(data.first.nextOffset);
	let loading = $state(false);
	let error = $state<string | null>(null);
	const album = $derived(data.first.album);

	async function more() {
		if (next == null) return;
		loading = true;
		try {
			const page = await api<PhotoprismAlbumPage>(`photoprism/albums/${album.uid}?offset=${next}`);
			photos = [...photos, ...page.photos];
			next = page.nextOffset;
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			loading = false;
		}
	}

	function when(takenAt: string | null): string {
		if (!takenAt) return '';
		const date = new Date(takenAt);
		return Number.isNaN(date.getTime()) ? '' : date.toLocaleDateString();
	}
</script>

<nav class="text-sm" aria-label="Breadcrumb">
	<a class="text-gray-600 underline hover:text-gray-900" href={resolve('/discover/photoprism')}>
		Photoprism
	</a>
	<span class="text-gray-400">/</span>
	<span class="font-medium">{album.title}</span>
</nav>

<h1 class="mt-3 text-2xl font-semibold">{album.title}</h1>
{#if album.photoCount != null}
	<p class="mt-1 text-sm text-gray-500">{album.photoCount} items</p>
{/if}
<div class="mt-3">
	<AddToCollection source={{ kind: 'photoprism-album', ref: album.uid, title: album.title }} />
</div>
{#if album.description}
	<p class="mt-2 max-w-prose text-sm text-gray-700">{album.description}</p>
{/if}

<ul class="mt-6 grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6">
	{#each photos as photo (photo.uid)}
		<li class="min-w-0">
			<div class="relative aspect-square overflow-hidden rounded bg-gray-100">
				{#if photo.hash}
					<img
						src={`/api/photoprism/previews/${photo.hash}`}
						alt=""
						loading="lazy"
						class="h-full w-full object-contain"
						onerror={(e) => e.currentTarget.classList.add('invisible')}
					/>
				{/if}
				{#if photo.type === 'video' || photo.type === 'live'}
					<span
						class="absolute bottom-1.5 left-1.5 rounded bg-black/70 px-1.5 py-0.5 text-xs text-white"
					>
						{photo.type === 'live' ? 'Live' : 'Video'}
					</span>
				{/if}
			</div>
			<p class="mt-1 truncate text-sm" title={photo.title ?? ''}>{photo.title ?? 'Untitled'}</p>
			<p class="text-xs text-gray-500">{when(photo.takenAt)}</p>
		</li>
	{/each}
</ul>

{#if next != null}
	<div class="mt-6 text-center">
		<button
			type="button"
			class="rounded border border-gray-300 px-4 py-2 text-sm hover:bg-gray-50 disabled:opacity-50"
			disabled={loading}
			onclick={more}
		>
			{loading ? 'Loading…' : 'Show more'}
		</button>
	</div>
{/if}
{#if error}
	<p class="mt-3 text-sm text-red-700" role="alert">{error}</p>
{/if}
