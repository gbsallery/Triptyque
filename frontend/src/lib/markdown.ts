/**
 * Just enough Markdown for Meural's artwork descriptions: paragraphs and [links](https://…).
 * Produces plain data for templates to render, so no HTML from Meural is ever injected into the page.
 */
export type Segment = { text: string; href?: string };

const LINK = /\[([^\]]+)\]\(([^)\s]+)\)/g;

export function paragraphs(markdown: string | null | undefined): Segment[][] {
	if (!markdown) return [];
	return markdown
		.split(/\n\s*\n/)
		.map((block) => block.replace(/\s*\n\s*/g, ' ').trim())
		.filter((block) => block.length > 0)
		.map(segments);
}

function segments(block: string): Segment[] {
	const out: Segment[] = [];
	let last = 0;
	for (const match of block.matchAll(LINK)) {
		const [whole, text, href] = match;
		if (match.index > last) out.push({ text: plain(block.slice(last, match.index)) });
		out.push(safeHref(href) ? { text: plain(text), href } : { text: plain(text) });
		last = match.index + whole.length;
	}
	if (last < block.length) out.push({ text: plain(block.slice(last)) });
	return out;
}

/** Drops emphasis markers (`**bold**`, `_italic_`) rather than rendering them. */
function plain(text: string): string {
	return text
		.replace(/(\*\*|__)(.+?)\1/g, '$2')
		.replace(/(^|\W)[*_](\S.*?\S|\S)[*_](?=\W|$)/g, '$1$2');
}

function safeHref(href: string): boolean {
	return /^https?:\/\//i.test(href);
}
