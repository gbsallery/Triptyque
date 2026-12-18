/** Meural's background colour names, matched to how they look on the panel. */
const BACKGROUNDS: Record<string, string> = {
	black: '#0b0b0b',
	grey: '#6b6b6b',
	gray: '#6b6b6b',
	white: '#f4f4f2'
};

/** The CSS colour for a canvas's letterbox; black (Meural's default) when unset or unrecognised. */
export function screenColour(name: string | null | undefined): string {
	return BACKGROUNDS[(name ?? '').trim().toLowerCase()] ?? BACKGROUNDS.black;
}
