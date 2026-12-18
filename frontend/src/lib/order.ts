import type { Device } from './api';

const POSITIONS: Record<string, number> = {
	left: 0,
	middle: 1,
	centre: 1,
	center: 1,
	right: 2,
	top: 0,
	bottom: 2,
	first: 1,
	second: 2,
	third: 3,
	fourth: 4,
	fifth: 5
};

type Rank = { kind: 'side' | 'ordinal' | 'number'; value: number };

/** The position a canvas's name suggests: "left"/"middle"/"right", "first"/"second", or a number. */
export function nameRank(name: string): Rank | null {
	const words = name.toLowerCase().match(/[a-z]+|\d+/g) ?? [];
	for (const word of words) {
		if (word in POSITIONS) {
			const kind = ['first', 'second', 'third', 'fourth', 'fifth'].includes(word)
				? 'ordinal'
				: 'side';
			return { kind, value: POSITIONS[word] };
		}
	}
	const number = words.find((w) => /^\d+$/.test(w));
	return number ? { kind: 'number', value: Number(number) } : null;
}

/**
 * Puts canvases in the order their names suggest ("1", "2", "3" or "left", "middle", "right"), when every
 * one of them suggests a position of the same kind; otherwise leaves the order as it is.
 */
export function orderByName(devices: Device[]): Device[] {
	const ranks = devices.map((d) => nameRank(d.name));
	const kind = ranks[0]?.kind;
	if (devices.length < 2 || ranks.some((r) => r == null || r.kind !== kind)) return devices;
	return devices
		.map((device, i) => ({ device, rank: ranks[i]!.value, i }))
		.sort((a, b) => a.rank - b.rank || a.i - b.i)
		.map((x) => x.device);
}
