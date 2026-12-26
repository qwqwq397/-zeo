"""Optional media worker. Importing this package never starts inference or loads native codecs."""

# Shared by the API and the isolated media interpreter. Old clients sometimes omit
# duration_ms, which must keep the original value for idempotent retries.
DEFAULT_CLIP_MS = 10_000
MAX_CLIP_MS = 30_000
MAX_IMAGE_BYTES = 48 * 1024**2
MAX_VIDEO_BYTES = 128 * 1024**2
MAX_EXPORT_BYTES = 48 * 1024**2
