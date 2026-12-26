"""Local smoke tests. Never share the actual package or bind the physical Wi-Fi."""
import contextlib
import hashlib
import http.client
import io
import ipaddress
import subprocess
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch

import 扫码安装 as share


class ShareTest(unittest.TestCase):
    def test_qr(self):
        with tempfile.TemporaryDirectory() as directory:
            image = Path(directory) / "二维码.png"
            url = "http://127.0.0.1:13876/2s5b9wYeywqtUamtNrl3soRDPdkQ5YLy/" + share.NAME
            share.make_qr(url, image)
            self.assertTrue(image.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"))
            decode = b"""
#import <Foundation/Foundation.h>
#import <CoreImage/CoreImage.h>
int main(int argc, char **argv) {
    @autoreleasepool {
        CIImage *img = [CIImage imageWithContentsOfURL:[NSURL fileURLWithPath:@(argv[1])]];
        CIDetector *detector = [CIDetector detectorOfType:CIDetectorTypeQRCode context:nil options:nil];
        CIQRCodeFeature *qr = (CIQRCodeFeature *)[detector featuresInImage:img].firstObject;
        if (!qr.messageString) return 1;
        printf("%s", qr.messageString.UTF8String);
        return 0;
    }
}
"""
            tool = str(Path(directory) / "decode")
            subprocess.run(["/usr/bin/clang", "-fobjc-arc", "-x", "objective-c", "-",
                            "-framework", "CoreImage", "-framework", "Foundation", "-o", tool],
                           input=decode, check=True, timeout=25)
            self.assertEqual(subprocess.check_output([tool, str(image)], timeout=10).decode(), url)

    def test_no_open_stop(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            base = Path(tmpdir)
            apk = base / "dummy.apk"
            apk.write_bytes(b"temporary test app")
            Path(str(apk) + ".sha256").write_text(hashlib.sha256(apk.read_bytes()).hexdigest())
            wifi = ipaddress.IPv4Interface("127.0.0.1/32")
            output = io.StringIO()
            with patch.multiple(share, APK=apk, DELIVERY=base, TTL=.1,
                                wifi_interface=lambda: "test", wifi_address=lambda _: wifi,
                                make_qr=lambda url, png: png.write_bytes(b"test")), \
                    patch("subprocess.run") as commands, contextlib.redirect_stdout(output):
                share.run(no_open=True)
                commands.assert_not_called()
            self.assertIn("http://127.0.0.1:", output.getvalue())
            self.assertIn("梅间安装.png", output.getvalue())
            self.assertFalse(list(base.glob("扫码-*")))

    def test_wifi(self):
        with patch("subprocess.check_output", return_value="Hardware Port: Wi-Fi\nDevice: en5\n"):
            self.assertEqual(share.wifi_interface(), "en5")
        for ip, mask, active, expected in [
            ("10.60.1.7", "0xfffffe00", "active", "10.60.0.0/23"),
            ("192.168.44.81", "0xffffff00", "active", "192.168.44.0/24"),
            ("172.18.8.12", "0xffff0000", "active", "172.18.0.0/16"),
            ("192.168.44.81", "0xffffff00", "inactive", None),
            ("203.0.113.7", "0xffffff00", "active", None),
            ("127.0.0.1", "0xff000000", "active", None),
            ("10.20.30.1", "0x00000000", "active", None),
        ]:
            status = f"inet {ip} netmask {mask}\nstatus: {active}\n"
            with patch("subprocess.check_output", return_value=status):
                if expected:
                    self.assertEqual(str(share.wifi_address("en5").network), expected)
                else:
                    with self.assertRaises(ValueError):
                        share.wifi_address("en5")

    def test_hash(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "demo.apk"
            apk.write_bytes(b"dummy")
            with self.assertRaises(ValueError):
                share.checked_apk(apk)
            checksum = Path(str(apk) + ".sha256")
            checksum.write_text(hashlib.sha256(b"dummy").hexdigest().upper() + "  demo.apk\n")
            self.assertEqual(share.checked_apk(apk), b"dummy")
            apk.write_bytes(b"changed")
            with self.assertRaises(ValueError):
                share.checked_apk(apk)

    def test_download(self):
        iface = ipaddress.IPv4Interface("127.0.0.1/32")
        errors = io.StringIO()
        with share.Share(iface, b"test-only") as srv, contextlib.redirect_stderr(errors):
            srv.start_timer()
            self.assertFalse(srv.verify_request(None, ("192.168.8.8", 22)))
            worker = threading.Thread(target=srv.serve_forever, daemon=True)
            worker.start()
            try:
                for method, path, status in [
                    ("GET", "/", 404), ("GET", "/a.apk", 404), ("POST", srv.path, 501),
                    ("HEAD", srv.path, 200), ("GET", srv.path, 200),
                ]:
                    conn = http.client.HTTPConnection("127.0.0.1", srv.server_port, timeout=3)
                    conn.request(method, path)
                    res = conn.getresponse()
                    self.assertEqual(res.status, status)
                    if status == 200:
                        self.assertIn(share.NAME, res.getheader("Content-Disposition"))
                        self.assertEqual(res.read(), b"" if method == "HEAD" else b"test-only")
                    conn.close()
                srv.wall_end = 0
                self.assertFalse(srv.verify_request(None, ("127.0.0.1", 80)))
            finally:
                srv.shutdown()
                worker.join()
        self.assertFalse(errors.getvalue())


if __name__ == "__main__":
    unittest.main()
