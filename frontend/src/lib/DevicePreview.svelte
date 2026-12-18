<script lang="ts">
	import type { Device, NowShowing } from './api';
	import ArtworkInfo from './ArtworkInfo.svelte';
	import DirectionPad from './DirectionPad.svelte';
	import MeuralFrame from './MeuralFrame.svelte';

	let {
		device,
		controls = false,
		nowShowing,
		onswiped
	}: {
		device: Device;
		/** Show a direction pad for swiping the canvas. */
		controls?: boolean;
		/** What the canvas is showing; shows its background text, and its image once known. */
		nowShowing?: Promise<NowShowing | null>;
		onswiped?: () => void;
	} = $props();

	let showing = $state<NowShowing | null>(null);

	$effect(() => {
		let current = true;
		void nowShowing?.then((value) => {
			if (current) showing = value;
		});
		return () => {
			current = false;
		};
	});

	const online = $derived(device.status === 'online');
	const portrait = $derived(device.orientation === 'vertical');
	/** The artwork's own image is fresher than Meural's device thumbnail, which lags behind the canvas. */
	const image = $derived(showing?.artwork?.image ?? device.currentImage);
	const width = $derived(portrait ? 'w-[63.425%]' : 'w-full');
</script>

<div class="flex flex-col gap-3">
	<figure class="flex flex-col gap-3">
		<MeuralFrame
			orientation={device.orientation}
			wood={device.frameColor}
			{image}
			fillMode={device.fillMode}
			background={device.backgroundColor}
			alt={showing?.artwork?.title ?? `Currently showing on ${device.name}`}
		/>
		<!-- Match the caption to the frame's width (a portrait frame is 63.425% of the column). -->
		<figcaption class={['flex items-center justify-between self-center text-sm', width]}>
			<span class="font-medium">{device.name}</span>
			<span class={online ? 'text-green-700' : 'text-gray-500'}>{device.status ?? 'unknown'}</span>
		</figcaption>
	</figure>
	{#if controls}
		<DirectionPad deviceId={device.id} name={device.name} {onswiped} />
	{/if}
	{#if showing}
		<div class={['self-center', width]}>
			<ArtworkInfo nowShowing={showing} />
		</div>
	{/if}
</div>
