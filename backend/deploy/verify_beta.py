"""Run an opt-in smoke test against the Meijian internal test service with fictional data only."""
import json
import secrets
import ssl
from pathlib import Path
from time import monotonic, sleep
from urllib.error import HTTPError
from urllib.request import ProxyHandler, HTTPSHandler, Request, build_opener

ca = Path(__file__).resolve().parents[2] / "android/app/src/beta/res/raw/beta_ca.pem"
client = build_opener(ProxyHandler({}), HTTPSHandler(context=ssl.create_default_context(cafile=str(ca))))
host = "https://47.110.65.253:18443/api/v1/"


def call(path, body=None, token=None, code=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = Request(host + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    try:
        response = client.open(req, timeout=48)
    except HTTPError as exc:
        response = exc
    with response:
        assert response.status == code, (path, response.status, code)
        assert "no-store" in response.headers["Cache-Control"]
        result = response.read()
        if response.headers.get_content_type() == "application/json":
            return json.loads(result)
        return result


def verify():
    call("auth/me", code=401)
    form = {"username": "内测-" + secrets.token_hex(5), "password": secrets.token_urlsafe(20)}
    login = call("auth/register", form, code=201)["token"]
    demo = None
    try:
        assert call("relationships", token=login)["items"] == []
        rid = call("relationships", {"display_name": "风铃"}, login)["id"]
        mid = call(f"moments/{rid}", {"kind":"daily", "client_id":"smoke", "text":"听见风铃。"}, login)["id"]
        call("auth/logout", {}, login, 204)
        call("auth/me", token=login, code=401)
        login = call("auth/login", form)["token"]
        assert call(f"garden/{rid}", token=login)["moments"][0]["id"] == mid
        call(f"moments/{mid}/delete", {}, login)
        assert call("chat", {"text":"你好"}, login)["source"] in ("规则陪伴", "服务器 Qwen")
        call("chat/clear", {}, login)
        print("fresh account, relationship, note, logout, login, chat + cleanup OK", flush=True)
        demo = call("demo", {})["token"]
        other = call("relationships", token=demo)["items"][0]["id"]
        call(f"garden/{other}",token=login,code=404)
        assert call(f"profile-extras/{other}", token=demo)["tags"]
        photo = next(m for m in call(f"garden/{other}", token=demo)["moments"] if m["media_type"] == "image")
        path = f"relationships/{other}/portraits"
        body = dict(client_id=secrets.token_hex(16), moment_id=photo["id"], media_id=photo["media_id"],
                    captured_on="2026", frame={"rotation":90, "left":.25})
        job = call(path, body, demo, 202)
        detail = path + "/" + job["id"]
        until = monotonic() + 20
        while job["state"] in ("queued", "processing") and monotonic() < until:
            sleep(.4)
            job = call(detail, token=demo)
        assert job["state"] == "preview", job["state"]
        assert call(detail + "/save", {}, demo)["state"] == "saved"
        model = call(detail + "/model", token=demo)
        assert model.startswith(b"glTF")
        call(detail + "/model", token=login, code=404)
        call(detail + "/delete", {}, demo)
        print("fictional garden, profile, GLB, cross-account isolation, removal OK",len(model))
    finally:
        if demo:
            call("auth/logout", {}, demo, 204)
        call("auth/logout", {}, login, 204)


if __name__ == "__main__":
    verify()
