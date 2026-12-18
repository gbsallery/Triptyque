<!-- Title, artist and background text for the artwork a canvas is showing. -->
<script lang="ts">
	import type { NowShowing } from './api';
	import { paragraphs } from './markdown';

	let { nowShowing }: { nowShowing: NowShowing } = $props();

	let expanded = $state(false);

	const artwork = $derived(nowShowing.artwork);
	const text = $derived(paragraphs(artwork?.description));
	/** Roughly four lines of a column; shorter text is never clipped, so needs no toggle. */
	const long = $derived(
		text.flat().reduce((n, segment) => n + segment.text.length, 0) + text.length * 40 > 180
	);
	const details = $derived(
		[artwork?.artist, artwork?.year, artwork?.medium, artwork?.dimensions]
			.filter(Boolean)
			.join(' · ')
	);
</script>

{#if artwork}
	<section class="space-y-1.5 text-sm text-gray-700" aria-label="About this artwork">
		<h3 class="font-serif text-base text-gray-900 italic">{artwork.title ?? 'Untitled'}</h3>
		{#if details}
			<p class="text-gray-600">{details}</p>
		{/if}
		{#if text.length > 0}
			<div class={['space-y-2 leading-relaxed', long && !expanded && 'line-clamp-4']}>
				{#each text as paragraph, i (i)}
					<p>
						{#each paragraph as segment, j (j)}
							{#if segment.href}
								<!-- External link to Meural's site; resolve() is only for routes inside this app. -->
								<!-- eslint-disable svelte/no-navigation-without-resolve -->
								<a
									class="underline decoration-gray-400 hover:decoration-gray-700"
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
			</div>
			<button
				type="button"
				class="text-xs text-gray-500 underline"
				aria-expanded={expanded}
				onclick={() => (expanded = !expanded)}
			>
				{expanded ? 'Less' : 'More'}
			</button>
		{/if}
		{#if artwork.copyright}
			<p class="text-xs text-gray-500">{artwork.copyright}</p>
		{/if}
		{#if nowShowing.source === 'cloud'}
			<p class="text-xs text-amber-700" title="The canvas didn't answer on the local network">
				From Meural's last report; may be out of date.
			</p>
		{/if}
	</section>
{/if}
