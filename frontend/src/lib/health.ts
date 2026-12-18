/** "just now", "5 min ago", "3 h ago", "2 days ago" for an epoch-seconds time. */
export function ago(epochSeconds: number | null, now: number = Date.now() / 1000): string {
	if (epochSeconds == null) return 'never';
	const s = Math.max(0, now - epochSeconds);
	if (s < 60) return 'just now';
	if (s < 3600) return `${Math.floor(s / 60)} min ago`;
	if (s < 2 * 86400) return `${Math.floor(s / 3600)} h ago`;
	return `${Math.floor(s / 86400)} days ago`;
}

/** Share of successes as a whole percentage, or null with nothing to go on. */
export function percent(successes: number, probes: number): number | null {
	return probes === 0 ? null : Math.round((100 * successes) / probes);
}

const FAILURES: Record<string, string> = {
	NO_ROUTE: 'nothing answered at the address',
	CONNECT_TIMEOUT: "didn't accept a connection in time",
	REFUSED: 'connection refused',
	READ_TIMEOUT: "didn't reply in time",
	DROPPED: 'connection dropped',
	BAD_RESPONSE: 'unexpected reply',
	NO_ADDRESS: 'no local address known'
};

export function describeFailure(code: string | null): string {
	return code ? (FAILURES[code] ?? code.toLowerCase().replaceAll('_', ' ')) : 'failed';
}
