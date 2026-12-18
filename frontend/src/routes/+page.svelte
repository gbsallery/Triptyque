<script lang="ts">
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();
</script>

<main class="mx-auto max-w-2xl p-8">
	<h1 class="text-3xl font-semibold">Triptyque</h1>
	<p class="mt-2 text-gray-600">Coordinated images across Meural displays.</p>

	<p class="mt-6">
		Server:
		{#if data.status}
			<span class="text-green-700">{data.status.status}</span>
		{:else}
			<span class="text-red-700">
				unreachable — start it with <code>./gradlew :server:run</code>
			</span>
		{/if}
	</p>
</main>
