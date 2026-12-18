<script lang="ts">
	import { api, type LibraryItem, type LibraryItemDetail, type PlayCount } from './api';
	import AddToCollection from './AddToCollection.svelte';
	import CropPreview from './CropPreview.svelte';
	import { paragraphs } from './markdown';

	let { item, onclose }: { item: LibraryItem; onclose: () => void } = $props();

	let dialog: HTMLDialogElement;
	let detail = $state<LibraryItemDetail | null>(null);
	let error = $state<string | null>(null);
	let plays = $state<PlayCount | null>(null);

	$effect(() => {
		dialog.showModal();
		detail = null;
		error = null;
		api<LibraryItemDetail>(`library/items/${item.id}`).then(
			(d) => (detail = d),
			(e: unknown) => (error = e instanceof Error ? e.message : String(e))
		);
		plays = null;
		api<PlayCount[]>('schedules/plays').then(
			(all) => (plays = all.find((p) => p.itemId === item.id) ?? null),
			() => {}
		);
	});

	/** Long free text reads better on its own row, and Markdown descriptions get their links. */
	const WIDE = new Set(['description', 'collections', 'categoryNames']);
</script>

<dialog
	bind:this={dialog}
	class="m-auto w-full max-w-3xl rounded-lg p-0 shadow-xl backdrop:bg-black/40"
	aria-labelledby="library-item-title"
	{onclose}
	onclick={(e) => {
		if (e.target === dialog) dialog.close();
	}}
>
	<div class="flex max-h-[85vh] flex-col">
		<header class="flex items-start gap-4 border-b border-gray-200 p-5">
			<div class="h-32 w-32 shrink-0 overflow-hidden rounded bg-gray-100">
				<CropPreview src={`/api/library/thumbs/${item.id}`} />
			</div>
			<div class="min-w-0 flex-1">
				<h2 id="library-item-title" class="text-lg font-semibold">{item.title ?? 'Untitled'}</h2>
				<p class="text-sm text-gray-600">{item.artist ?? 'Unknown artist'}</p>
				<div class="mt-2">
					<AddToCollection
						source={{ kind: 'meural-item', ref: String(item.id), title: item.title ?? 'Untitled' }}
					/>
				</div>
			</div>
			<button
				type="button"
				class="rounded px-2 py-1 text-gray-500 hover:bg-gray-100"
				aria-label="Close"
				onclick={() => dialog.close()}
			>
				✕
			</button>
		</header>

		<div class="overflow-y-auto p-5">
			{#if error}
				<p class="text-red-700" role="alert">Couldn't load the metadata: {error}</p>
			{:else if !detail}
				<p class="text-gray-500">Loading…</p>
			{:else}
				<p class="mb-3 text-sm text-gray-700">
					{plays
						? `Shown by a schedule ${plays.count} ${plays.count === 1 ? 'time' : 'times'}, last on ${new Date(plays.lastShownAt * 1000).toLocaleString()}.`
						: 'Not yet shown by a schedule.'}
				</p>
				<p class="mb-3 text-xs text-gray-500">
					Everything Meural has for this item ({detail.metadata.length} fields with values).
				</p>
				<dl class="grid grid-cols-[minmax(9rem,auto)_1fr] gap-x-6 gap-y-2 text-sm">
					{#each detail.metadata as field (field.key)}
						<dt class="text-gray-500" title={field.key}>{field.label}</dt>
						<dd class="min-w-0 break-words">
							{#if field.key === 'description'}
								<!-- Only http(s) links from Meural's Markdown; nothing is injected as HTML. -->
								<!-- eslint-disable svelte/no-navigation-without-resolve -->
								{#each paragraphs(field.values.join('\n\n')) as paragraph, i (i)}
									<p class="mb-2">
										{#each paragraph as segment, j (j)}
											{#if segment.href}
												<a
													class="underline"
													href={segment.href}
													target="_blank"
													rel="noopener noreferrer"
												>
													{segment.text}
												</a>
											{:else}
												{segment.text}
											{/if}
										{/each}
									</p>
								{/each}
								<!-- eslint-enable svelte/no-navigation-without-resolve -->
							{:else if WIDE.has(field.key) || field.values.length > 1}
								<ul class="flex flex-wrap gap-1.5">
									{#each field.values as value, i (i)}
										<li class="rounded bg-gray-100 px-2 py-0.5">{value}</li>
									{/each}
								</ul>
							{:else}
								{field.values[0]}
							{/if}
						</dd>
					{/each}
				</dl>
			{/if}
		</div>
	</div>
</dialog>
