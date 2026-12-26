"""短时分享已校验的安卓内测包。仅依赖 Mac 自带工具和 Command Line Tools。"""
import argparse
import hashlib
import ipaddress
import re
import secrets
import subprocess
import tempfile
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DELIVERY = Path(__file__).resolve().parents[1] / "交付"
APK = DELIVERY / "梅间-1.1.0-beta.1.apk"
NAME = "meijian-1.1.0-beta.1.apk"
TTL = 30 * 60
PRIVATE = tuple(map(ipaddress.ip_network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))


def checked_apk(path):
    checksum = Path(str(path) + ".sha256")
    if not path.is_file() or not checksum.is_file():
        raise ValueError("交付目录中缺少内测 APK 或对应的 .apk.sha256 校验文件。")
    match = re.match(r"([0-9a-fA-F]{64})(?:\s|$)", checksum.read_text("utf-8"))
    # Use the exact bytes that passed digest verification, even if the build is replaced.
    data = path.read_bytes()
    if not data or not match or hashlib.sha256(data).hexdigest() != match[1].lower():
        raise ValueError("内测包 SHA-256 校验失败，已停止分享。")
    return data


def wifi_interface():
    ports = subprocess.check_output(
        ["/usr/sbin/networksetup", "-listallhardwareports"], text=True, timeout=8)
    match = re.search(r"(?m)^Hardware Port: (?:Wi-Fi|AirPort)\s*\nDevice: (en[0-9]+)$", ports)
    if not match:
        raise ValueError("没有找到 Wi-Fi 接口，请用 Mac 连接可信的无线网络。")
    return match[1]


def wifi_address(device):
    status = subprocess.check_output(["/sbin/ifconfig", device], text=True, timeout=4)
    address = re.search(r"\binet ([0-9.]+) netmask (0x[0-9a-fA-F]+)", status)
    if not address or "status: active" not in status:
        raise ValueError("Wi-Fi 未连接，请让 Mac 和手机连接同一可信 Wi-Fi。")
    mask = ipaddress.IPv4Address(int(address[2], 16))
    interface = ipaddress.IPv4Interface(f"{address[1]}/{mask}")
    if (not any(interface.network.subnet_of(lan) for lan in PRIVATE)
            or interface.ip in (interface.network.network_address, interface.network.broadcast_address)):
        raise ValueError("Wi-Fi 没有可用的私网 IPv4 地址，已停止分享。")
    return interface


# The URL travels over stdin to Apple's offline QR generator, never to a website.
QR_SOURCE = r"""
#import <Foundation/Foundation.h>
#import <CoreImage/CoreImage.h>

int main(int argc, char **argv) {
    @autoreleasepool {
        CIFilter *code = [CIFilter filterWithName:@"CIQRCodeGenerator"];
        NSData *bytes = [NSFileHandle.fileHandleWithStandardInput readDataToEndOfFile];
        [code setValue:bytes forKey:@"inputMessage"];
        [code setValue:@"M" forKey:@"inputCorrectionLevel"];
        CIImage *image = code.outputImage;
        CIImage *white = [[CIImage imageWithColor:CIColor.whiteColor]
                          imageByCroppingToRect:CGRectInset(image.extent, -4, -4)];
        CIImage *png = [[image imageByCompositingOverImage:white]
                        imageByApplyingTransform:CGAffineTransformMakeScale(16, 16)];
        CIContext *ctx = [CIContext contextWithOptions:@{kCIContextUseSoftwareRenderer: @YES}];
        CGColorSpaceRef rgb = CGColorSpaceCreateDeviceRGB();
        NSError *error = nil;
        BOOL ok = [ctx writePNGRepresentationOfImage:png toURL:[NSURL fileURLWithPath:@(argv[1])]
                   format:kCIFormatRGBA8 colorSpace:rgb options:@{} error:&error];
        CGColorSpaceRelease(rgb);
        if (!ok) NSLog(@"QR error %@", error);
        return ok ? 0 : 1;
    }
}
"""


def make_qr(url, png):
    with tempfile.TemporaryDirectory(prefix="meijian-qr-") as temp:
        prog = str(Path(temp) / "qr")
        subprocess.run(["/usr/bin/clang", "-fobjc-arc", "-x", "objective-c", "-",
                        "-framework", "CoreImage", "-framework", "CoreGraphics",
                        "-framework", "Foundation", "-o", prog],
                       input=QR_SOURCE.encode(), check=True, timeout=30)
        subprocess.run([prog, str(png)], input=url.encode("ascii"), check=True, timeout=15)
    if not png.is_file() or png.stat().st_size < 100:
        raise ValueError("二维码生成失败，请检查 Mac 的命令行工具。")


class Download(BaseHTTPRequestHandler):
    timeout = 12

    def log_message(self, *args):
        pass

    def do_HEAD(self):
        self.download(False)

    def do_GET(self):
        self.download(True)

    def download(self, body):
        server = self.server
        if self.path != server.path or not server.active():
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.android.package-archive")
        self.send_header("Content-Disposition", f'attachment; filename="{NAME}"')
        self.send_header("Content-Length", str(len(server.apk)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        if body:
            # Apply the socket timeout to stalled chunks, not to the entire APK.
            view = memoryview(server.apk)
            size = 256 * 1024
            for start in range(0, len(view), size):
                if not server.active():
                    break
                self.wfile.write(view[start:start + size])


class Share(ThreadingHTTPServer):
    allow_reuse_address = False
    daemon_threads = True
    timeout = .5

    def __init__(self, wifi, apk):
        self.network = wifi.network
        self.apk = apk
        self.path = f"/{secrets.token_urlsafe(24)}/{NAME}"
        self.end = self.wall_end = 0
        super().__init__((str(wifi.ip), 0), Download)
        self.url = f"http://{wifi.ip}:{self.server_port}{self.path}"

    def start_timer(self):
        self.end = time.monotonic() + TTL
        self.wall_end = time.time() + TTL

    def active(self):
        # Wall time covers system sleep. Monotonic time covers clock rollbacks.
        return time.monotonic() < self.end and time.time() < self.wall_end

    def verify_request(self, request, client_address):
        return ipaddress.ip_address(client_address[0]) in self.network and self.active()

    def handle_error(self, request, client_address):
        # Browser disconnects should leave no request, client address or traceback in the terminal.
        pass


def run(no_open):
    apk = checked_apk(APK)
    device = wifi_interface()
    wifi = wifi_address(device)
    with Share(wifi, apk) as server, tempfile.TemporaryDirectory(prefix="扫码-", dir=DELIVERY) as temp:
        png = Path(temp) / "梅间安装.png"
        print("内测包校验通过，正在本机生成二维码…", flush=True)
        make_qr(server.url, png)
        server.start_timer()
        print(f"下载链接  {server.url}\n二维码  {png}", flush=True)
        print("让安卓手机与 Mac 连接同一可信 Wi-Fi，用相机扫码，在浏览器中下载 APK。")
        print("链接仅在该局域网内有效，使用 HTTP。请勿转发二维码。")
        print("请保持 Mac 唤醒，30 分钟后停止分享。按 Ctrl+C 可提前结束。", flush=True)
        if not no_open:
            subprocess.run(["/usr/bin/open", str(png)], check=False)
        next_check = 0
        while server.active():
            if time.monotonic() >= next_check:
                if wifi_address(device) != wifi:
                    raise ValueError("Wi-Fi 地址已变更，请重新启动扫码安装。")
                next_check = time.monotonic() + 5
            server.handle_request()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--no-open", action="store_true", help="只打印下载链接和二维码文件位置")
    try:
        run(parser.parse_args().no_open)
    except KeyboardInterrupt:
        print()
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        raise SystemExit(f"无法继续分享。{error}") from None
    print("已停止分享，临时链接失效。")
