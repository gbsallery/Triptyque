<script lang="ts">
	import { resolve } from '$app/paths';

	let { current }: { current: 'meural' | 'photoprism' } = $props();

	const tabs = [
		{ id: 'meural', label: 'Meural', href: resolve('/discover') },
		{ id: 'photoprism', label: 'Photoprism', href: resolve('/discover/photoprism') }
	] as const;
</script>

<nav class="mb-6 flex gap-1 border-b border-gray-200" aria-label="Sources">
	{#each tabs as tab (tab.id)}
		<a
			href={tab.href}
			aria-current={tab.id === current ? 'page' : undefined}
			class={tab.id === current
				? '-mb-px border-b-2 border-gray-900 px-3 py-2 text-sm font-medium'
				: 'px-3 py-2 text-sm text-gray-500 hover:text-gray-900'}
		>
			{tab.label}
		</a>
	{/each}
</nav>
