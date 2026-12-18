<!--
	A drawing of a Meural Canvas: wooden frame, white mount, and a 16:9 screen showing `image`.
	The frame's long side always equals the width of the space it is given, so every frame in a row of
	equal columns is the same size whichever way round it hangs.
-->
<script lang="ts">
	import { screenColour } from './frame';

	let {
		orientation,
		wood = 'walnut',
		image = null,
		fillMode = 'contain',
		background = 'black',
		alt = ''
	}: {
		orientation: string | null;
		wood?: string | null;
		image?: string | null;
		/** Meural's fill mode: "contain" letterboxes the image; anything with "crop" fills the screen. */
		fillMode?: string | null;
		/** The canvas's letterbox colour as Meural names it: "black", "grey" or "white". */
		background?: string | null;
		alt?: string;
	} = $props();

	/** Light and dark tones for each finish Meural sells; anything unknown is drawn as walnut. */
	const WOODS: Record<string, [string, string]> = {
		walnut: ['#6e462b', '#43291a'],
		birch: ['#e4cfa8', '#c3a479'],
		oak: ['#b8895a', '#8a6038'],
		black: ['#2b2b2b', '#121212'],
		white: ['#f3f3f1', '#d6d6d2']
	};

	const tones = $derived(WOODS[wood ?? 'walnut'] ?? WOODS.walnut);
	const portrait = $derived(orientation === 'vertical' || orientation === 'portrait');
	const crop = $derived(fillMode?.includes('crop') ?? false);
	const screen = $derived(screenColour(background));
</script>

<div class="slot">
	<div
		class="frame"
		class:portrait
		style:--wood-light={tones[0]}
		style:--wood-dark={tones[1]}
		data-wood={wood ?? 'walnut'}
		data-orientation={portrait ? 'portrait' : 'landscape'}
	>
		<div class="mount">
			<div class="screen" style:--screen={screen} data-background={background ?? 'black'}>
				{#if image}
					<img src={image} {alt} class:crop loading="lazy" />
				{/if}
			</div>
		</div>
	</div>
</div>

<style>
	/*
	 * Proportions, as fractions of the frame's long side (100cqw):
	 *   wood 3.2, mount 5.0, so the screen's long side is 100 - 2 * 8.2 = 83.6
	 *   and its short side 83.6 * 9 / 16 = 47.025, making the frame's short side 47.025 + 16.4 = 63.425.
	 */
	.slot {
		container-type: inline-size;
		display: flex;
		justify-content: center;
	}

	.frame {
		box-sizing: border-box;
		width: 100cqw;
		height: 63.425cqw;
		padding: 3.2cqw;
		border-radius: 0.5cqw;
		background:
			repeating-linear-gradient(
				var(--grain, 0deg),
				rgb(255 255 255 / 0.05) 0 0.35cqw,
				rgb(0 0 0 / 0.07) 0.35cqw 0.9cqw,
				transparent 0.9cqw 1.6cqw
			),
			linear-gradient(135deg, var(--wood-light), var(--wood-dark));
		box-shadow:
			0 1.2cqw 2.4cqw rgb(0 0 0 / 0.25),
			inset 0 0 0 0.15cqw rgb(0 0 0 / 0.25);
	}

	.frame.portrait {
		--grain: 90deg;
		width: 63.425cqw;
		height: 100cqw;
	}

	.mount {
		box-sizing: border-box;
		height: 100%;
		padding: 5cqw;
		background: #fbfaf6;
		box-shadow: inset 0 0 0.9cqw rgb(0 0 0 / 0.35);
	}

	.screen {
		height: 100%;
		overflow: hidden;
		background: var(--screen, #0b0b0b);
		box-shadow: 0 0 0 0.12cqw rgb(0 0 0 / 0.5);
	}

	img {
		display: block;
		width: 100%;
		height: 100%;
		object-fit: contain;
	}

	img.crop {
		object-fit: cover;
	}
</style>
