export type Status = { name: string; status: string };

export type Account = { connected: boolean; username?: string | null };

export type Device = {
	id: number;
	name: string;
	status: string | null;
	orientation: string | null;
	localIp: string | null;
	/** Thumbnail of what the canvas is currently showing. */
	currentImage: string | null;
	/** Wood of the physical frame, e.g. "walnut" or "birch". */
	frameColor?: string | null;
	/** How the canvas fits images: "contain" letterboxes; crop modes fill the screen. */
	fillMode?: string | null;
	/** Letterbox colour as Meural names it, e.g. "black" or "grey". */
	backgroundColor?: string | null;
};

/** An artwork in the Meural library, with its background text. */
export type Artwork = {
	id: number;
	title: string | null;
	artist: string | null;
	year: string | null;
	medium: string | null;
	dimensions: string | null;
	copyright: string | null;
	/** Background text, in Markdown. */
	description: string | null;
	/** "image" or "video"; a video's image is an animated GIF. */
	type: string | null;
	image: string | null;
};

/** What a canvas is showing; `source` says whether the canvas itself answered or Meural's last report was used. */
export type NowShowing = {
	source: 'frame' | 'cloud';
	galleryName: string | null;
	artwork: Artwork | null;
};

/** One piece of media the canvases could display. */
export type LibraryItem = {
	id: number;
	title: string | null;
	artist: string | null;
	year: string | null;
	type: string | null;
	orientation: string | null;
	/** Names of the collections it appears in. */
	collections: string[];
};

export type LibraryView = {
	status: 'ready' | 'refreshing' | 'failed';
	/** Epoch seconds of the last complete refresh. */
	updatedAt: number | null;
	progress: { phase: string; fetched: number; expected: number } | null;
	error: string | null;
	items: LibraryItem[];
};

export type Probe = { at: number; ok: boolean; latencyMs: number | null; failure: string | null };
export type ProbeStats = {
	probes: number;
	successes: number;
	medianMs: number | null;
	p95Ms: number | null;
};

export type CanvasHealth = {
	id: number;
	name: string;
	localIp: string | null;
	firmware: string | null;
	/** Most recent first, the last hour. */
	recent: Probe[];
	lastHour: ProbeStats;
	lastDay: ProbeStats;
	lastSuccessAt: number | null;
	wifi: {
		network: string | null;
		signalDbm: number | null;
		quality: string | null;
		band: string | null;
		linkRateMbps: number | null;
		reportedAt: number;
	} | null;
	cloudLastSeenAt: number | null;
	verdict: { cause: 'ok' | 'wifi' | 'device' | 'network' | 'cloud' | 'unknown'; summary: string };
};

export type Diagnostics = {
	monitoringSince: number;
	intervalSeconds: number;
	canvases: CanvasHealth[];
};

/** One piece of metadata, e.g. "Category names": ["Landscape", "Baroque and Rococo"]. */
export type MetadataField = { key: string; label: string; values: string[] };

export type LibraryItemDetail = { item: LibraryItem; metadata: MetadataField[] };

export type FieldCoverage = {
	key: string;
	label: string;
	/** How many items have this field. */
	items: number;
	distinct: number;
	/** Commonest values, with counts, e.g. "Painting (120)". */
	common: string[];
};

export type MetadataOverview = { items: number; fields: FieldCoverage[] };

/** A Wi-Fi network a canvas remembers (`saved`) or can see. */
export type CanvasNetwork = {
	name: string;
	saved: boolean;
	connected: boolean;
	/** The canvas's own 0–100 reading. */
	signalPercent: number | null;
	/** Saved and not in use: forgetting it can't take the canvas offline. */
	canForget: boolean;
};

export type SdVideo = { key: number; title: string };
export type CanvasSdCard = {
	deviceId: number;
	deviceName: string;
	videos: SdVideo[];
	playing: boolean;
};
export type SdCards = { cards: CanvasSdCard[]; unreachable: Record<string, string> };

export type PhotoprismStatus = { connected: boolean; url: string | null };

export type PhotoprismAlbum = {
	uid: string;
	type: string;
	title: string;
	description: string | null;
	/** Null for moments, places, months and folders: Photoprism works their contents out when opened. */
	photoCount: number | null;
	thumb: string | null;
};

export type PhotoprismCollectionType = { type: string; label: string; albums: PhotoprismAlbum[] };
export type PhotoprismCollections = { types: PhotoprismCollectionType[] };

export type PhotoprismPhoto = {
	uid: string;
	type: string;
	title: string | null;
	takenAt: string | null;
	hash: string | null;
	width: number;
	height: number;
};

export type PhotoprismAlbumPage = {
	album: PhotoprismAlbum;
	photos: PhotoprismPhoto[];
	nextOffset: number | null;
};

export type SourceKind =
	| 'library-collection'
	| 'meural-playlist'
	| 'meural-item'
	| 'photoprism-album'
	| 'sd-card'
	| 'sd-video';

/** Where a Triptyque Collection's items come from. */
export type CurationSource = { kind: SourceKind; ref: string; title: string };

export type TriptyqueCollection = {
	id: string;
	name: string;
	sources: CurationSource[];
	/** Keys of items left out. */
	excluded: string[];
	/** Sets of up to three item keys shown together, one per canvas, in the order the canvases hang. */
	triptychs?: string[][];
};

export type CuratedItem = {
	key: string;
	title: string | null;
	artist: string | null;
	type: string | null;
	orientation: string | null;
	/** Path of its thumbnail under /api. */
	thumb: string | null;
	/** Set when it's on Meural. */
	meuralId: number | null;
	source: string;
	/** Set for a Photoprism photo, which is uploaded to Meural when it's first shown. */
	photoHash?: string | null;
	width?: number | null;
	height?: number | null;
	/** Set for a video on a canvas's SD card: that canvas, which alone can play it. */
	sdCanvas?: number | null;
	sdKey?: number | null;
};

export type CurationSummary = {
	collection: TriptyqueCollection;
	itemCount: number;
	playableCount: number;
	problems: string[];
};

/** The Meural account's upload storage, in megabytes. */
export type MeuralStorage = { usedMb: number; totalMb: number };

export type CollectionItems = { collection: TriptyqueCollection; items: CuratedItem[] };

export type PickOrder = 'in-order' | 'random' | 'triptychs';
export type RefreshMode = 'all' | 'one-at-random' | 'oldest';

/** What a room's canvases show: its collections, played one after another. */
export type Schedule = {
	roomId: string;
	collections: string[];
	order: PickOrder;
	mode: RefreshMode;
	intervalMinutes: number;
	enabled: boolean;
	/** How each collection (by id) is played, where it differs from `order` and `mode`. */
	plays?: Record<string, CollectionPlay>;
};

/** How a schedule plays one of its collections. */
export type CollectionPlay = { order: PickOrder; mode: RefreshMode };

export type ScheduleUpdate = Omit<Schedule, 'roomId'>;

export type DisplayStatus = {
	deviceId: number;
	itemId: number;
	title: string | null;
	artist: string | null;
	since: number;
	/** The canvas's orientation as the schedule knows it, current after the canvas is turned. */
	orientation?: string | null;
};

export type ScheduleView = {
	schedule: Schedule;
	collection: string | null;
	shown: number;
	collectionSize: number;
	nextChangeAt: number | null;
	displays: DisplayStatus[];
	error: string | null;
};

/** How often an item has been on a canvas for at least half a minute. */
export type PlayCount = { itemId: number; count: number; lastShownAt: number };

/** A Meural playlist in the membership catalogue. */
export type Playlist = {
	id: number;
	name: string;
	description: string | null;
	itemCount: number | null;
	orientation: string | null;
	categories: string[];
	premium: boolean;
};

export type DiscoverCategory = { id: number; name: string; playlistIds: number[] };
export type DiscoverGroup = { id: number; name: string; categories: DiscoverCategory[] };
export type DiscoverChannel = {
	id: number;
	name: string;
	description: string | null;
	playlistIds: number[];
};

export type Catalogue = {
	updatedAt: number;
	featured: number[];
	groups: DiscoverGroup[];
	channels: DiscoverChannel[];
	playlists: Playlist[];
};

export type DiscoverView = {
	status: 'ready' | 'refreshing' | 'failed';
	progress: { phase: string; fetched: number; expected: number } | null;
	error: string | null;
	catalogue: Catalogue | null;
};

export type PlaylistItem = {
	id: number;
	title: string | null;
	artist: string | null;
	year: string | null;
	medium: string | null;
	type: string | null;
	premium: boolean;
	orientation?: string | null;
};

export type PlaylistDetail = { playlist: Playlist; items: PlaylistItem[] };

/** Result of a sign-in step: connected, or NETGEAR wants a verification code. */
export type ConnectResult =
	| { status: 'connected'; devices: Device[] }
	| { status: 'challenge'; challengeId: string; prompt: string };

/** An error response from the Kotlin server, carrying its HTTP status and message. */
export class ApiError extends Error {
	constructor(
		readonly status: number,
		message: string
	) {
		super(message);
	}
}

/**
 * Calls the Kotlin server. Paths are relative to /api, which Vite proxies in development.
 * Throws an ApiError for any non-2xx response.
 */
export async function api<T>(
	path: string,
	options: { method?: string; body?: unknown; fetcher?: typeof fetch } = {}
): Promise<T> {
	const { method = 'GET', body, fetcher = fetch } = options;
	const response = await fetcher(`/api/${path.replace(/^\//, '')}`, {
		method,
		headers: body === undefined ? undefined : { 'content-type': 'application/json' },
		body: body === undefined ? undefined : JSON.stringify(body)
	});
	if (!response.ok) {
		throw new ApiError(response.status, await errorMessage(response, path));
	}
	return (response.status === 204 ? undefined : await response.json()) as T;
}

async function errorMessage(response: Response, path: string): Promise<string> {
	try {
		const body = (await response.json()) as { error?: string };
		if (body.error) return body.error;
	} catch {
		// Not JSON: fall through to a generic message.
	}
	return `API ${path} failed: ${response.status}`;
}
