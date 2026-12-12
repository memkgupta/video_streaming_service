export interface MediaCreateRequest {
  mediaType: MediaType
  mediaAccessibility: MediaAccessibility
  groupId: string
  moderation: boolean
}
export enum MediaType{
    LIVE,
    STATIC
}
export enum MediaAccessibility{
    PROTECTED
}
export enum MediaStatus{
        CREATED ,
    PROCESSING,
    READY,
    LIVE,
    ENDED,
    FAILED,
    BLOCKED
}
export interface Media{
      id: string
  active: boolean
  mediaType: MediaType
  userId: string
  createdAt: Date
  updatedAt: Date
  accessibility: MediaAccessibility
 
  status: MediaStatus
  pushKey: string
  captionsUrl?: string
  captionsSrtUrl?: string
  captionsLanguage?: string
}
export interface PageResponse<T> {
  data: T[]
  total: number
  hasNext: boolean
  hasPrevious: boolean
  page: number
}
export interface FileMetaData {
  fileName: string
  fileType: string
  fileSize: number
  fileUrl: string
  uploadStatus: string
  errorMessage: string
  mediaId: string
}
export interface FileUploadStartResponse {
  key: string
  uploadId: string
  assetId?: string
  pushKey?: string
}
export interface MediaAccessTokens{
    access_token:string,
    refresh_token:string
}

export type PlaybackTelemetryEventType = "START" | "PROGRESS" | "PAUSE" | "END"

export type PlaybackDeviceClass = "mobile" | "desktop" | "tv" | "tablet" | "other"

/** A player observation sent with the delivery token. Tenant and media IDs are resolved server-side. */
export interface PlaybackTelemetryEvent {
  eventId: string
  sessionId: string
  sequence: number
  eventType: PlaybackTelemetryEventType
  occurredAt: string
  positionSeconds: number
  playing: boolean
  deviceClass?: PlaybackDeviceClass
  rendition?: string
  throughputBps?: number | null
}

export interface PlaybackTelemetryResponse {
  status: "queued"
}
