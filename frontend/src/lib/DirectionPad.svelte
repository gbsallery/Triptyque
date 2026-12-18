<!-- A small four-way pad that sends swipes to a canvas over the local network. -->
<script lang="ts">
	import { api } from './api';

	type Direction = 'up' | 'down' | 'left' | 'right';

	let {
		deviceId,
		name,
		onswiped
	}: {
		deviceId: number;
		name: string;
		/** Called after the canvas accepted a swipe. */
		onswiped?: (direction: Direction) => void;
	} = $props();

	let sending = $state<Direction | null>(null);
	let error = $state<string | null>(null);

	async function swipe(direction: Direction) {
		sending = direction;
		error = null;
		try {
			await api(`devices/${deviceId}/swipe/${direction}`, { method: 'POST' });
			onswiped?.(direction);
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			sending = null;
		}
	}

	const buttons: { direction: Direction; area: string; path: string }[] = [
		{ direction: 'up', area: 'col-start-2 row-start-1', path: 'M6 15l6-6 6 6' },
		{ direction: 'left', area: 'col-start-1 row-start-2', path: 'M15 6l-6 6 6 6' },
		{ direction: 'right', area: 'col-start-3 row-start-2', path: 'M9 6l6 6-6 6' },
		{ direction: 'down', area: 'col-start-2 row-start-3', path: 'M6 9l6 6 6-6' }
	];
</script>

<div class="flex flex-col items-center gap-1">
	<div class="grid grid-cols-3 grid-rows-3 gap-0.5" role="group" aria-label={`Control ${name}`}>
		{#each buttons as button (button.direction)}
			<button
				type="button"
				class={[
					button.area,
					'flex h-7 w-7 items-center justify-center rounded-md border border-gray-300 bg-white text-gray-700',
					'hover:bg-gray-100 active:bg-gray-200 disabled:opacity-40',
					sending === button.direction && 'animate-pulse'
				]}
				aria-label={`Swipe ${button.direction} on ${name}`}
				title={`Swipe ${button.direction}`}
				disabled={sending !== null}
				onclick={() => swipe(button.direction)}
			>
				<svg
					viewBox="0 0 24 24"
					class="h-4 w-4"
					fill="none"
					stroke="currentColor"
					stroke-width="2.5"
				>
					<path d={button.path} stroke-linecap="round" stroke-linejoin="round" />
				</svg>
			</button>
		{/each}
	</div>
	{#if error}
		<p class="max-w-full text-center text-xs text-red-700" role="alert">{error}</p>
	{/if}
</div>
