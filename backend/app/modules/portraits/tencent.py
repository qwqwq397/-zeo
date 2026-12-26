"""TokenHub Hy3D 3.6 flash. The worker owns persistence and all retry decisions.

https://cloud.tencent.com/document/product/1823/142355
"""

import base64
import json
import re
import socket
import ssl
from contextlib import closing
from http.client import HTTPException, HTTPResponse, HTTPSConnection
from ipaddress import ip_address
from time import monotonic
from urllib.parse import urlsplit


MODEL = "hy-3d-3.6-flash"
_HOST = "tokenhub.tencentmaas.com"
_TIMEOUT = 15
_JOB_ID = re.compile(r"[a-zA-Z0-9_-]{1,128}")
# COS bucket hostnames and default CDN, never arbitrary URLs from a job response.
_COS = re.compile(
    r"(?:[a-z0-9-]{1,63}\.)?cos\.[a-z0-9-]{1,63}\.myqcloud\.com"
    r"|[a-z0-9-]{1,63}\.cos\.[a-z0-9-]{1,63}\.tencentcos\.cn"
    r"|[a-z0-9-]{1,63}\.file\.myqcloud\.com"
)


class ProviderError(Exception):
    """Only fixed, user-safe messages may cross the provider boundary."""

    def __init__(self, message: str, *, retryable: bool = False, uncertain: bool = False):
        super().__init__(message)
        self.message = message
        self.retryable = retryable
        self.uncertain = uncertain


class QuotaExhausted(ProviderError):
    """Stop accepting new submissions even if another client used the balance."""


def _unconfirmed(submitting: bool) -> ProviderError:
    if submitting:
        return ProviderError("暂时无法确认是否已提交，请勿重复生成", uncertain=True)
    return ProviderError("暂时查不到腾讯云的生成进度", retryable=True)


def _rejected(status: int, code: str, submitting: bool) -> ProviderError:
    if status == 402 or code in {"401007", "401008", "403004", "OperationDenied.InsufficientBalance"}:
        return QuotaExhausted("免费生成额度已不可用，已暂停提交")
    if status in (401, 403) or code.startswith(("401", "403", "AuthFailure")):
        return ProviderError("腾讯云鉴权失败，请检查服务端密钥和模型权限")
    if status == 429 or code.startswith("429"):
        return ProviderError("腾讯云当前请求过多，请稍后查看", retryable=not submitting)
    if status == 451 or code == "451001":
        return ProviderError("这次生成未通过内容审核，请换张照片")
    if code == "FailedOperation.JobNotExist":
        return ProviderError("腾讯云任务不存在或已过期")
    if status == 413 or code == "413001":
        return ProviderError("图片太大，请重新裁剪")
    if 300 <= status < 400 or status >= 500 or status in (408, 499) or code.startswith("5"):
        return _unconfirmed(submitting)
    return ProviderError("腾讯云未能生成模型，请核对服务状态和照片")


def _read(response: HTTPResponse, limit: int, deadline: float) -> bytes:
    size = response.length
    if size is not None and size > limit:
        raise ValueError("response too large")
    data = bytearray()
    while len(data) <= limit:
        if monotonic() >= deadline:
            raise TimeoutError
        chunk = response.read1(min(65536, limit + 1 - len(data)))
        if not chunk:
            if size is not None and size != len(data):
                raise OSError("short response")
            return bytes(data)
        data.extend(chunk)
    raise ValueError("response too large")


def valid_key(api_key: str) -> bool:
    return (isinstance(api_key, str) and 16 <= len(api_key) <= 512
            and re.fullmatch(r"sk-[A-Za-z0-9._~+/-]+=*", api_key) is not None)


def _api(api_key: str, action: str, data: dict) -> dict:
    submitting = action == "submit"
    if not valid_key(api_key):
        raise ProviderError("请在服务端配置腾讯云 API Key")
    headers = {"Authorization": "Bearer " + api_key, "Content-Type": "application/json"}
    body = json.dumps({"model": MODEL, **data}, separators=(",", ":")).encode("ascii")
    # http.client never follows redirects or uses environment proxies. One POST only.
    try:
        deadline = monotonic() + 35
        with closing(HTTPSConnection(_HOST, timeout=_TIMEOUT)) as conn:
            conn.request("POST", "/v1/api/3d/" + action, body, headers)
            with conn.getresponse() as response:
                status = response.status
                try:
                    result = json.loads(_read(response, 256 * 1024, deadline))
                except (ValueError, RecursionError):
                    if not 200 <= status < 300:
                        raise _rejected(status, "", submitting) from None
                    raise
    except (OSError, HTTPException, ValueError, RecursionError):
        raise _unconfirmed(submitting) from None
    if not isinstance(result, dict):
        raise _unconfirmed(submitting)
    error = result.get("error")
    if not 200 <= status < 300 or error or result.get("status") == "failed":
        code = str(error.get("code", "")) if isinstance(error, dict) else ""
        raise _rejected(status, code, submitting)
    return result


def submit(api_key: str, jpeg: bytes) -> str:
    if not jpeg or len(jpeg) > 6_000_000:
        raise ProviderError("请重新选择或裁剪照片")
    result = _api(api_key, "submit", {
        "image_base64": base64.b64encode(jpeg).decode("ascii"),
        "generate_type": "Normal",
        "face_count": 80_000,
        "face_strict_mode": True,
        "tex_res": "2k",
        "tex_fmt": "jpeg",
        "enable_pbr": False,
        "result_format": "GLB",
    })
    job_id = result.get("id")
    if not isinstance(job_id, str) or not _JOB_ID.fullmatch(job_id):
        raise _unconfirmed(True)
    return job_id


def query(api_key: str, job_id: str) -> str | None:
    if not isinstance(job_id, str) or not _JOB_ID.fullmatch(job_id):
        raise ProviderError("腾讯云任务编号无效")
    result = _api(api_key, "query", {"id": job_id})
    if result.get("status") in ("queued", "in_progress"):
        return None
    if result.get("status") != "completed":
        raise _unconfirmed(False)
    files = result.get("data")
    if isinstance(files, list):
        for item in files:
            if isinstance(item, dict) and item.get("type") in ("glb", "GLB"):
                url = item.get("url")
                if isinstance(url, str) and url:
                    return url
    raise ProviderError("腾讯云未返回可显示的 GLB 模型")


def _cos_connection(host: str) -> HTTPSConnection:
    # Pin the verified public address while keeping the original hostname for TLS and SNI.
    deadline = monotonic() + _TIMEOUT
    context = ssl.create_default_context()
    for family, kind, proto, _, addr in socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM):
        ip = ip_address(addr[0])
        if not ip.is_global or ip.is_multicast or ip.is_reserved:
            continue
        remaining = deadline - monotonic()
        if remaining <= 0:
            break
        with socket.socket(family, kind, proto) as plain:
            plain.settimeout(remaining)
            try:
                plain.connect(addr)
            except OSError:
                continue
            plain.settimeout(_TIMEOUT)
            conn = HTTPSConnection(host, timeout=_TIMEOUT, context=context)
            conn.auto_open = False
            conn.sock = context.wrap_socket(plain, server_hostname=host)
            return conn
    raise ProviderError("无法连接腾讯云模型存储", retryable=True)


def download(url: str, limit: int) -> bytes:
    """Fetch a signed URL without credentials, redirects or a second DNS lookup."""
    try:
        if (not isinstance(url, str) or len(url) > 16384 or not url.isascii()
                or not url.isprintable() or " " in url or "\\" in url):
            raise ValueError
        parts = urlsplit(url)
        host = parts.hostname or ""
        if (parts.scheme != "https" or not _COS.fullmatch(host)
                or parts.netloc.lower() not in (host, host + ":443")
                or not parts.path.startswith("/") or parts.path.startswith("//") or parts.fragment):
            raise ValueError
        target = parts.path + ("?" + parts.query if parts.query else "")
    except ValueError:
        raise ProviderError("腾讯云模型下载地址不受信任，已停止下载") from None
    try:
        deadline = monotonic() + 60
        with closing(_cos_connection(host)) as conn:
            conn.request("GET", target)
            with conn.getresponse() as response:
                if response.status != 200:
                    transient = response.status in (408, 429) or response.status >= 500
                    raise ProviderError("腾讯云模型下载失败或已过期", retryable=transient)
                return _read(response, limit, deadline)
    except ValueError:
        raise ProviderError("腾讯云返回的模型超过大小限制") from None
    except (OSError, HTTPException):
        raise ProviderError("下载模型时连接中断", retryable=True) from None
