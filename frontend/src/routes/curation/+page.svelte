<script lang="ts">
	import { goto, invalidateAll } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { api, type TriptyqueCollection } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	let name = $state('');
	let error = $state<string | null>(null);
	let removing = $state<string | null>(null);

	/** Deletes a collection; the server refuses one a schedule plays. */
	async function remove(collection: TriptyqueCollection) {
		if (!confirm(`Delete ${collection.name}? Its sources are kept where they came from.`)) return;
		removing = collection.id;
		error = null;
		try {
			await api(`curation/${collection.id}`, { method: 'DELETE' });
			await invalidateAll();
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			removing = null;
		}
	}

	async function create() {
		error = null;
		try {
			const made = await api<TriptyqueCollection>('curation', { method: 'POST', body: { name } });
			await goto(resolve('/curation/[id]', { id: made.id }));
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		}
	}
</script>

<h1 class="text-2xl font-semibold">Curation</h1>
<p class="mt-1 max-w-prose text-sm text-gray-600">
	Your own collections, made from Library collections, Meural playlists and artworks, and Photoprism
	albums, moments and places. Leave out anything you don't want shown. Schedules play these
	collections. A Photoprism photo is uploaded to your Meural account the first time it's shown.
</p>
{#if data.storage && data.storage.totalMb > 0}
	{@const used = data.storage.usedMb / data.storage.totalMb}
	<p class={`mt-2 text-sm ${used > 0.9 ? 'font-medium text-red-700' : 'text-gray-500'}`}>
		Meural storage: {(data.storage.usedMb / 1024).toFixed(1)} GB used of {(
			data.storage.totalMb / 1024
		).toFixed(0)} GB{used > 0.9 ? ': nearly full, so new photos may fail to upload' : ''}.
	</p>
{/if}

<form
	class="mt-6 flex gap-2"
	onsubmit={(e) => {
		e.preventDefault();
		void create();
	}}
>
	<input
		class="w-64 rounded border border-gray-300 px-3 py-1.5 text-sm"
		placeholder="New collection's name"
		aria-label="New collection's name"
		bind:value={name}
	/>
	<button
		class="rounded bg-gray-900 px-3 py-1.5 text-sm text-white disabled:opacity-40"
		disabled={!name.trim()}
	>
		Make it
	</button>
</form>
{#if error}<p class="mt-2 text-sm text-red-700">{error}</p>{/if}

{#if data.collections.length === 0}
	<p class="mt-8 text-sm text-gray-500">
		No collections yet. Make one here, or add a playlist from <a
			class="underline"
			href={resolve('/library/membership')}
		>
			the Library
		</a>
		or an album from <a class="underline" href={resolve('/library/photoprism')}>Photoprism</a>.
	</p>
{:else}
	<ul class="mt-6 divide-y divide-gray-200 rounded border border-gray-200">
		{#each data.collections as c (c.collection.id)}
			<li class="flex items-center hover:bg-gray-50">
				<a
					class="flex flex-1 items-baseline justify-between gap-4 px-4 py-3"
					href={resolve('/curation/[id]', { id: c.collection.id })}
				>
					<span class="font-medium">{c.collection.name}</span>
					<span class="text-sm text-gray-500">
						{c.playableCount} to show{c.itemCount !== c.playableCount ? ` of ${c.itemCount}` : ''} · {c
							.collection.sources.length}
						{c.collection.sources.length === 1 ? 'source' : 'sources'}
						{#if c.problems.length > 0}<span class="text-amber-700">
								· problems reading some
							</span>{/if}
					</span>
				</a>
				<button
					type="button"
					class="mr-3 rounded px-2 py-1 text-sm text-gray-500 hover:bg-red-50 hover:text-red-700 disabled:opacity-40"
					aria-label={`Delete ${c.collection.name}`}
					title="Delete this collection"
					disabled={removing !== null}
					onclick={() => remove(c.collection)}
				>
					{removing === c.collection.id ? 'Deleting…' : 'Delete'}
				</button>
			</li>
		{/each}
	</ul>
{/if}
