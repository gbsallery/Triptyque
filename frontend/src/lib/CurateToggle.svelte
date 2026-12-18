<script lang="ts">
	import type { CurationSource } from './api';
	import { curated } from './curated.svelte';

	/** A Curate checkbox: ticked, [source] is a Triptyque Collection of its own (on the Curation and Schedule pages). */
	let { source }: { source: CurationSource } = $props();

	let busy = $state(false);
	let error = $state<string | null>(null);
	const on = $derived(curated.of(source) !== undefined);

	$effect(() => {
		void curated.load();
	});

	async function toggle(e: Event & { currentTarget: HTMLInputElement }) {
		const box = e.currentTarget; // currentTarget is gone once the event has been handled
		const want = box.checked;
		busy = true;
		error = null;
		try {
			await curated.set(source, want);
		} catch (err) {
			error = err instanceof Error ? err.message : String(err);
			box.checked = !want;
		} finally {
			busy = false;
		}
	}
</script>

<label class="mt-1 flex items-center gap-1.5 text-xs text-gray-700">
	<input
		type="checkbox"
		checked={on}
		disabled={busy || curated.collections === null}
		onchange={toggle}
	/>
	Curate
</label>
{#if error}<p class="text-xs text-red-700" role="alert">{error}</p>{/if}
