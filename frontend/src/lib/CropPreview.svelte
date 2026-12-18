<!--
	An image shown whole, with what a Meural canvas would cut off greyed out (see cropBox). Fills its parent,
	which sets the tile's shape. The greying appears once the image has loaded and its shape is known.
-->
<script lang="ts">
	import { cropBox } from './crop';

	let {
		src,
		alt = '',
		class: extra = ''
	}: { src: string; alt?: string; class?: string } = $props();

	let size = $state<{ width: number; height: number } | null>(null);
	let failed = $state(false);
	const box = $derived(size ? cropBox(size.width, size.height) : null);
	const wide = $derived(size ? size.width >= size.height : true);

	function loaded(event: Event) {
		const img = event.currentTarget as HTMLImageElement;
		size = { width: img.naturalWidth, height: img.naturalHeight };
	}
</script>

<div class={`flex h-full w-full items-center justify-center ${extra}`}>
	{#if !failed}
		<div
			class="relative max-h-full max-w-full overflow-hidden"
			style:aspect-ratio={size ? `${size.width} / ${size.height}` : undefined}
			style:width={size && wide ? '100%' : undefined}
			style:height={size && !wide ? '100%' : undefined}
		>
			<img
				{src}
				{alt}
				loading="lazy"
				class="block h-full w-full object-contain"
				onload={loaded}
				onerror={() => (failed = true)}
			/>
			{#if box && (box.width < 99.5 || box.height < 99.5)}
				<div
					class="crop pointer-events-none absolute"
					style:left={`${box.left}%`}
					style:top={`${box.top}%`}
					style:width={`${box.width}%`}
					style:height={`${box.height}%`}
					title="What a canvas shows"
				></div>
			{/if}
		</div>
	{/if}
</div>

<style>
	/* Grey out everything outside the canvas's window, and mark its edge. */
	.crop {
		box-shadow: 0 0 0 100vmax rgb(107 114 128 / 0.65);
		outline: 1px solid rgb(255 255 255 / 0.8);
	}
</style>
