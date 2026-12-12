interface MediaCreateRequest {
    mediaType: MediaType;
    mediaAccessibility: MediaAccessibility;
    groupId: string;
    moderation: boolean;
}
declare enum MediaType {
    LIVE = 0,
    STATIC = 1
}
declare enum MediaAccessibility {
    PROTECTED = 0
}
declare enum MediaStatus {
    CREATED = 0,
    PROCESSING = 1,
    READY = 2,
    LIVE = 3,
    ENDED = 4,
    FAILED = 5,
    BLOCKED = 6
}
interface Media {
    id: string;
    active: boolean;
    mediaType: MediaType;
    userId: string;
    createdAt: Date;
    updatedAt: Date;
    accessibility: MediaAccessibility;
    status: MediaStatus;
    pushKey: string;
    captionsUrl?: string;
    captionsSrtUrl?: string;
    captionsLanguage?: string;
}
interface PageResponse<T> {
    data: T[];
    total: number;
    hasNext: boolean;
    hasPrevious: boolean;
    page: number;
}
interface FileMetaData {
    fileName: string;
    fileType: string;
    fileSize: number;
    fileUrl: string;
    uploadStatus: string;
    errorMessage: string;
    mediaId: string;
}
interface FileUploadStartResponse {
    key: string;
    uploadId: string;
    assetId?: string;
    pushKey?: string;
}
interface MediaAccessTokens {
    access_token: string;
    refresh_token: string;
}
type PlaybackTelemetryEventType = "START" | "PROGRESS" | "PAUSE" | "END";
type PlaybackDeviceClass = "mobile" | "desktop" | "tv" | "tablet" | "other";
/** A player observation sent with the delivery token. Tenant and media IDs are resolved server-side. */
interface PlaybackTelemetryEvent {
    eventId: string;
    sessionId: string;
    sequence: number;
    eventType: PlaybackTelemetryEventType;
    occurredAt: string;
    positionSeconds: number;
    playing: boolean;
    deviceClass?: PlaybackDeviceClass;
    rendition?: string;
    throughputBps?: number | null;
}
interface PlaybackTelemetryResponse {
    status: "queued";
}

declare class StreamOpsClient {
    private httpClient;
    private playbackTelemetryClient;
    constructor(access_key: string, access_secret: string, clientConfig?: {
        baseUrl?: string;
        playbackTelemetryEndpoint?: string;
        timeout?: number;
    });
    createMedia(request: MediaCreateRequest): Promise<Media>;
    deleteMedia(request: string): Promise<void>;
    getAll(page?: number, limit?: number, params?: Map<String, String>): Promise<PageResponse<Media>>;
    updateThumbnail(mediaId: string, fileMetadata: FileMetaData): Promise<string>;
    startVideoUpload(mediaId: string, fileMetadata: FileMetaData): Promise<FileUploadStartResponse>;
    generateTokens(mediaId: string, userId: string): Promise<MediaAccessTokens>;
    /** Submit one player observation. The delivery token is sent only in X-ACCESS-TOKEN. */
    recordPlaybackTelemetry(deliveryToken: string, event: PlaybackTelemetryEvent): Promise<PlaybackTelemetryResponse>;
}

declare class SdkError extends Error {
    statusCode: number;
    body: unknown;
    constructor(message: string, statusCode: number, body: unknown);
}

export { type FileMetaData, type FileUploadStartResponse, type Media, type MediaAccessTokens, MediaAccessibility, type MediaCreateRequest, MediaStatus, MediaType, type PageResponse, type PlaybackDeviceClass, type PlaybackTelemetryEvent, type PlaybackTelemetryEventType, type PlaybackTelemetryResponse, SdkError, StreamOpsClient };
