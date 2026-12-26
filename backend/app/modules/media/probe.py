"""Short-lived decoder process. Only inspect a staged local file, never a URL."""
import sys
from pathlib import Path


def check_size(width: int, height: int, photo: bool) -> None:
    pixels = 24_000_000 if photo else 4096 * 2304
    if min(width, height) < 1 or max(width, height) > 8192 or width * height > pixels:
        raise ValueError("dimensions")


def inspect(path: Path, mime: str) -> None:
    still_formats = {"image/jpeg": "JPEG", "image/png": "PNG", "image/webp": "WEBP"}
    if mime in still_formats:
        from PIL import Image

        formats = (still_formats[mime],)
        try:
            with Image.open(path, formats=formats) as photo:
                check_size(*photo.size, True)
                if getattr(photo, "is_animated", False):
                    raise ValueError("animated image")
                photo.verify()
            with Image.open(path, formats=formats) as photo:
                photo.load()
        except Image.DecompressionBombError:
            raise ValueError("dimensions") from None
        return

    import av

    photo = mime.startswith("image/")
    fmt = "matroska" if mime == "video/webm" else "mov"
    with path.open("rb") as file:
        header = file.read(128)
        brand = header[8:12]
        if fmt == "matroska":
            if b"webm" not in header:
                raise ValueError("not webm")
        else:
            heif = brand in (b"heic", b"heix", b"hevc", b"hevx", b"mif1", b"msf1")
            if photo != heif:
                raise ValueError("wrong family")
            if not photo:
                family = ("video/quicktime" if brand == b"qt  " else
                          "video/3gpp" if brand.startswith(b"3g") else "video/mp4")
                if mime != family:
                    raise ValueError("wrong container")
        file.seek(0)
        # Explicit demuxers, a local file object and no external data references.
        opts = {"protocol_whitelist": "pipe", "enable_drefs": "0"}
        with av.open(file, format=fmt, options=opts) as container:
            stream = container.streams.video[0]
            if stream.disposition & av.stream.Disposition.attached_pic:
                raise ValueError("attached cover")
            check_size(stream.width, stream.height, photo)
            if not photo and (stream.duration or container.duration or 0) <= 0:
                raise ValueError("missing duration")
            stream.codec_context.thread_count = 1
            stream.codec_context.options = {"max_pixels": str(24_000_000 if photo else 4096 * 2304)}
            frame = next(container.decode(stream))
            check_size(frame.width, frame.height, photo)
            if not photo and frame.pts is None:
                raise ValueError("missing timestamps")


if __name__ == "__main__":
    if sys.platform == "linux":
        import resource

        resource.setrlimit(resource.RLIMIT_AS, (768 * 1024**2,) * 2)
    try:
        inspect(Path(sys.argv[1]), sys.argv[2])
    except (ValueError, OSError, IndexError, StopIteration, RuntimeError, SyntaxError):
        sys.exit(2)
