<script lang="ts">
	import { resolve } from '$app/paths';
	import { AddToCollection, api, CurateToggle, type CanvasSdCard, type SdCards } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the load; re-read after Play so "Playing now" is current.
	// svelte-ignore state_referenced_locally
	let sdCards = $state<SdCards>(data.sdCards);
	let busy = $state<number | null>(null);
	/** The video whose "Add to a collection" picker is open, as "<canvas>:<key>". */
	let adding = $state<string | null>(null);
	let error = $state<string | null>(null);
	const unreachable = $derived(Object.entries(sdCards.unreachable));

	/** "Silbury Hill.mp4" → "Silbury Hill". */
	const named = (title: string) => title.replace(/\.[a-z0-9]{2,4}$/i, '');

	async function play(card: CanvasSdCard) {
		busy = card.deviceId;
		error = null;
		try {
			await api(`devices/${card.deviceId}/sd-card/play`, { method: 'POST' });
			sdCards = await api<SdCards>('sd-cards');
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = null;
		}
	}
</script>

<nav class="text-sm" aria-label="Breadcrumb">
	<a class="text-gray-600 underline hover:text-gray-900" href={resolve('/library/cloud')}>
		Collections
	</a>
	<span class="text-gray-400">/</span>
	<span class="font-medium">SD cards</span>
</nav>

<h1 class="mt-3 text-2xl font-semibold">SD cards</h1>
<p class="mt-1 max-w-prose text-sm text-gray-600">
	Videos stored on the canvases' own SD cards. Each plays only on the canvas it's on, and the
	canvases don't share the files, so there are no previews. Play starts a canvas on its card,
	carrying on from the video it played last; a running schedule takes the canvas back at its next
	change.
</p>

{#if error}
	<p class="mt-4 text-red-700" role="alert">{error}</p>
{/if}

{#if sdCards.cards.length === 0}
	<p class="mt-6 text-gray-500">No canvas has videos on an SD card.</p>
{/if}

<div class="mt-6 space-y-6">
	{#each sdCards.cards as card (card.deviceId)}
		<section class="rounded border border-gray-200 p-5">
			<div class="flex flex-wrap items-center justify-between gap-3">
				<h2 class="text-lg font-semibold">
					{card.deviceName}
					{#if card.playing}
						<span
							class="ml-2 rounded-full bg-green-100 px-2.5 py-0.5 align-middle text-sm font-normal text-green-800"
						>
							Playing now
						</span>
					{/if}
				</h2>
				<button
					type="button"
					class="rounded border border-gray-300 px-3 py-1 text-sm hover:bg-gray-50 disabled:opacity-50"
					disabled={busy !== null}
					onclick={() => play(card)}
				>
					{busy === card.deviceId ? 'Starting…' : 'Play'}
				</button>
			</div>
			<CurateToggle
				source={{
					kind: 'sd-card',
					ref: String(card.deviceId),
					title: `${card.deviceName} SD card`
				}}
			/>
			<p class="text-xs text-gray-500">
				Ticked, schedules can play these videos on this canvas, each to its end. Or add single
				videos to one of your collections.
			</p>
			<ul class="mt-4 grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-5">
				{#each card.videos as video (video.key)}
					{@const ref = `${card.deviceId}:${video.key}`}
					<li>
						<div
							class="flex aspect-video items-center justify-center rounded bg-gray-800 text-2xl text-white/70"
							aria-hidden="true"
						>
							▶
						</div>
						<p class="mt-1.5 truncate text-sm" title={video.title}>{named(video.title)}</p>
						<button
							type="button"
							class="text-xs text-gray-600 underline hover:text-gray-900"
							aria-expanded={adding === ref}
							onclick={() => (adding = adding === ref ? null : ref)}
						>
							Add to a collection
						</button>
						{#if adding === ref}
							<AddToCollection source={{ kind: 'sd-video', ref, title: named(video.title) }} />
						{/if}
					</li>
				{/each}
			</ul>
		</section>
	{/each}
</div>

{#if unreachable.length > 0}
	<p class="mt-6 text-sm text-gray-500">
		Couldn't ask {unreachable.map(([name]) => name).join(', ')}: they didn't answer.
	</p>
{/if}
