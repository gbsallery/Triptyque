<script lang="ts">
	import type { Device } from './api';
	import DirectionPad from './DirectionPad.svelte';
	import MeuralFrame from './MeuralFrame.svelte';

	let {
		device,
		controls = false,
		onswiped
	}: {
		device: Device;
		/** Show a direction pad for swiping the canvas. */
		controls?: boolean;
		onswiped?: () => void;
	} = $props();

	const online = $derived(device.status === 'online');
	const portrait = $derived(device.orientation === 'vertical');
</script>

<div class="flex flex-col gap-3">
	<figure class="flex flex-col gap-3">
		<MeuralFrame
			orientation={device.orientation}
			wood={device.frameColor}
			image={device.currentImage}
			fillMode={device.fillMode}
			alt={`Currently showing on ${device.name}`}
		/>
		<!-- Match the caption to the frame's width (a portrait frame is 63.425% of the column). -->
		<figcaption
			class={[
				'flex items-center justify-between self-center text-sm',
				portrait ? 'w-[63.425%]' : 'w-full'
			]}
		>
			<span class="font-medium">{device.name}</span>
			<span class={online ? 'text-green-700' : 'text-gray-500'}>{device.status ?? 'unknown'}</span>
		</figcaption>
	</figure>
	{#if controls}
		<DirectionPad deviceId={device.id} name={device.name} {onswiped} />
	{/if}
</div>
