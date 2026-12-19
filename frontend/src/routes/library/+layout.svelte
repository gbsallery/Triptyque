<script lang="ts">
	import { LibraryTabs } from '#lib';
	import type { LayoutProps } from './$types';

	let { children }: LayoutProps = $props();
</script>

<LibraryTabs />
{@render children()}
