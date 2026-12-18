<script lang="ts">
	import type { Device } from './api';

	let { device }: { device: Device } = $props();

	const online = $derived(device.status === 'online');
</script>

<figure class="overflow-hidden rounded-lg border border-gray-200 bg-white shadow-sm">
	<div
		class={[
			'flex items-center justify-center bg-gray-900',
			device.orientation === 'horizontal' ? 'aspect-[4/3]' : 'aspect-[3/4]'
		]}
	>
		{#if device.currentImage}
			<img
				src={device.currentImage}
				alt={`Currently showing on ${device.name}`}
				class="h-full w-full object-contain"
				loading="lazy"
			/>
		{:else}
			<span class="text-sm text-gray-400">No current image</span>
		{/if}
	</div>
	<figcaption class="flex items-center justify-between px-3 py-2 text-sm">
		<span class="font-medium">{device.name}</span>
		<span class={online ? 'text-green-700' : 'text-gray-500'}>{device.status ?? 'unknown'}</span>
	</figcaption>
</figure>
