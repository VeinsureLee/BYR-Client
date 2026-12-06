"""Loopback BYR protocol fixture for Android instrumentation tests."""

import argparse
import base64
from collections import Counter
import io
import json
import math
import re
import struct
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Lock
from urllib.parse import parse_qs, unquote, urlsplit
import wave
import zlib


ACCOUNTS = ("fixture", "fixture-two")
PASSWORD = "fixture-password"
BOARD = "Test"
OTHER_BOARD = "Other"
TOPIC = "101"
OTHER_TOPIC = "201"
STATUS = {"status": "1"}
FLOOR_IDS_START = 9001
FLOOR_AUTHORS = ("author", "author-two")
AUDIO_NAME = "话音测试.wav"
AUDIO_UPLOAD = "audio-1.wav"
AUDIO_PREFIX = "音频附件测试文本"


def user(name):
    return {"id": name, "user_name": name, "face_url": "/fixture.png"}


def article(aid, board_name=BOARD, **fields):
    return {
        "id": aid, "group_id": aid, "board_name": board_name,
        "board_description": "测试版面" if board_name == BOARD else "其他版面",
        "title": "测试主题", "content": "这是离线验收正文\n[em1]\n[img]/fixture.png[/img]",
        "position": 1, "post_time": "1730000000", "user": user("author"),
        **fields,
    }


def board(name=BOARD, favorite=False):
    return {
        "name": name, "description": "测试版面" if name == BOARD else "其他版面",
        "section": "0",
        "allow_post": True, "allow_attachment": True, "allow_anonymous": True,
        "allow_outgo": True, "is_favorite": favorite, "threads_today_count": 1,
    }


def list_page(key, items, query):
    page = int(query.get("page", "1"))
    count = int(query.get("count", "30"))
    n = len(items)
    return {
        key: items[(page - 1) * count : page * count],
        "pagination": {
            "page_all_count": max(1, (n + count - 1) // count),
            "page_current_count": page, "item_page_count": count, "item_all_count": n,
        },
    }


def png():
    def chunk(name, data):
        return struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))

    header = struct.pack(">IIBBBBB", 48, 48, 8, 2, 0, 0, 0)
    row = b"\x00" + bytes((51, 109, 178)) * 48
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(row * 48)) + chunk(b"IEND", b"")


IMAGE = png()


def wav_audio():
    rate = 8000
    samples = b"".join(
        struct.pack("<h", int(12000 * math.sin(2 * math.pi * 440 * index / rate)))
        for index in range(rate * 8)
    )
    output = io.BytesIO()
    with wave.open(output, "wb") as stream:
        stream.setnchannels(1)
        stream.setsampwidth(2)
        stream.setframerate(rate)
        stream.writeframes(samples)
    return output.getvalue()


def long_mail_content():
    lines = ["这是离线测试信件"]
    lines.extend(f"长私信正文第 {index} 段：离线验收内容" for index in range(1, 61))
    lines.append("长私信结尾")
    return "\n".join(lines)


AUDIO = wav_audio()


class Fixture:
    def __init__(self):
        self.reset()

    def reset(self):
        self.requests = Counter()
        self.failures = Counter()
        self.unauthorized = Counter()
        self.posts = {
            TOPIC: article(TOPIC),
            OTHER_TOPIC: article(OTHER_TOPIC, board_name=OTHER_BOARD,
                                 title="测试主题 Other", content="其他版面正文"),
        }
        self.uploads = {}
        self.last_search = {}
        self.users = {
            account: {
                "favorite": False, "collection": set(), "blacklist": set(), "reactions": {},
                "votes": {}, "bets": {}, "read": set(),
                "mail": {
                    "inbox": {
                        "1": {"index": "1", "box_name": "inbox", "title": "测试站内信",
                              "content": "这是离线测试信件", "user": user("author"), "post_time": "1730000000"},
                    },
                    "outbox": {},
                },
            }
            for account in ACCOUNTS
        }
        self.next_id = 102

    def new_id(self):
        self.next_id += 1
        return str(self.next_id - 1)

    @staticmethod
    def failure_key(path, query):
        board_name = query.get("board", "")
        return f"{path}|{board_name}" if board_name else path

    def dispatch(self, method, path, query, form, raw):
        if path in ("/health", "/__fixture/health") and method == "GET":
            return 200, {"status": "ready"}
        if path == "/__fixture/state" and method == "GET":
            return 200, {"requests": dict(self.requests), "article_ids": list(self.posts),
                         "last_search": self.last_search}
        if path == "/__fixture/reset" and method == "POST":
            self.reset()
            return 200, STATUS
        if path == "/__fixture/extra" and method == "POST":
            count = max(1, min(int(query.get("count", "1")), 40))
            for index in range(count):
                aid = str(102 + index)
                self.posts.setdefault(
                    aid,
                    article(aid, group_id=aid, title=f"主题 {aid}", content=f"主题 {aid} 正文"),
                )
            return 200, {"status": "1", "article_ids": list(self.posts)}
        if path == "/__fixture/floors" and method == "POST":
            count = max(1, min(int(query.get("count", "32")), 40))
            for index in range(count):
                aid = str(FLOOR_IDS_START + index)
                author = FLOOR_AUTHORS[(index + 1) % 2]
                self.posts[aid] = article(
                    aid, group_id=TOPIC, position=index + 2,
                    title=f"分页测试回帖 {index + 1}",
                    content=f"分页测试回帖 {index + 1}",
                    user=user(author), post_time=f"{1730000000 + index + 1}",
                )
            return 200, {"status": "1",
                         "floor_ids": [str(FLOOR_IDS_START + index) for index in range(count)]}
        if path == "/__fixture/audio" and method == "POST":
            self.uploads[AUDIO_UPLOAD] = (AUDIO_NAME, AUDIO)
            article_101 = self.posts[TOPIC]
            if AUDIO_PREFIX not in article_101["content"]:
                article_101["content"] = article_101["content"] + "\n" + AUDIO_PREFIX
            article_101["attachment"] = [{'file': [{'name': AUDIO_NAME, 'url': '/uploads/' + AUDIO_UPLOAD, 'size': str(len(AUDIO))}]}]
            article_101["has_attachment"] = True
            return 200, {"status": "1", "url": "/uploads/" + AUDIO_UPLOAD}
        if path == "/__fixture/long-mail" and method == "POST":
            for account in ACCOUNTS:
                mail = self.users[account]["mail"]["inbox"]["1"]
                mail["content"] = long_mail_content()
            return 200, {"status": "1"}
        if path == "/__fixture/short-mail-media" and method == "POST":
            # A one-line body whose only bulk is an image URL. The media marker
            # alone must not count as "long": the mail is short and stays
            # expanded, so no preview toggle should appear.
            content = "短私信正文\n[img]/fixture.png?padding=" + "x" * 200 + "[/img]"
            for account in ACCOUNTS:
                mail = self.users[account]["mail"]["inbox"]["1"]
                mail["content"] = content
                mail["attachment"] = [{"file": [{"name": "短信附件.txt", "url": "/fixture.png"}]}]
            return 200, {"status": "1"}
        if path == "/__fixture/fail" and method == "POST" and query.get("path", "").startswith("/open/"):
            self.failures[self.failure_key(query["path"], query)] += 1
            return 200, STATUS
        if path == "/__fixture/unauthorized" and method == "POST" and query.get("path", "").startswith("/open/"):
            self.unauthorized[self.failure_key(query["path"], query)] += 1
            return 200, STATUS
        self.requests[f"{method} {path}"] += 1
        board_name = query.get("board", "")
        for counter, status, body in (
            (self.unauthorized, 401, {"code": "1003", "msg": "请重新登录"}),
            (self.failures, 503, {"message": "fixture temporary failure"}),
        ):
            key = f"{path}|{board_name}" if board_name else path
            if counter[key]:
                counter[key] -= 1
                return status, body
            if board_name and counter[path]:
                counter[path] -= 1
                return status, body

        if path == "/oauth2/official" and method == "POST":
            if not all(form.get(key) for key in ("source", "appkey", "username", "password")):
                return 400, {"code": "1001", "msg": "登录表单不完整"}
            try:
                name = base64.b64decode(form["username"], validate=True).decode("ascii")
                password = base64.b64decode(form["password"], validate=True).decode("ascii")
            except ValueError:
                return 400, {"code": "1001", "msg": "登录格式无效"}
            if name in ACCOUNTS and password == PASSWORD:
                return 200, {"access_token": "token-" + name, "expires_in": 3600}
            return 403, {"code": "1002", "msg": "账号或密码错误"}
        if path == "/user/ajax_login.json" and method == "POST":
            ok = form.get("id") in ACCOUNTS and form.get("passwd") == PASSWORD
            return 200, {"ajax_st": "1" if ok else "0", "ajax_msg": "成功" if ok else "账号或密码错误"}
        if path in ("/open/app/release/version.json", "/open/app/beta/version.json") and method == "GET":
            return 200, {"versions": []}

        token = query.get("oauth_token", "")
        account = token.removeprefix("token-")
        if not token.startswith("token-") or account not in self.users:
            return 401, {"code": "1003", "msg": "请登录"}
        if path == "/fixture.png" and method == "GET":
            return 200, IMAGE
        state = self.users[account]
        if path.startswith("/uploads/") and method == "GET":
            payload = self.uploads.get(path.split("/")[-1])
            if payload:
                return 200, payload[1]
        if not path.startswith("/open/") or not path.endswith(".json"):
            return 404, {"code": "0404", "msg": "未知路径"}
        parts = path.removeprefix("/open/").removesuffix(".json").split("/")
        result = self.read(parts, query, account, state) if method == "GET" else self.write(parts, form, raw, account, state)
        if result is None:
            return 404, {"code": "0404", "msg": "未定义的测试路径"}
        return 200, result

    def read(self, parts, q, account, state):
        favorite = state["favorite"]
        posts = list(self.posts.values())
        current_board = board(BOARD, favorite)
        if parts == ["section"]:
            return {"section_count": 1, "section": [{"name": "0", "description": "测试分区", "is_root": True}]}
        if parts == ["section", "0"]:
            return {"name": "0", "description": "测试分区", "board": [current_board, board(OTHER_BOARD)]}
        if len(parts) == 2 and parts[0] == "board":
            return {**board(parts[1], favorite if parts[1] == BOARD else False),
                    **list_page("article", [p for p in posts
                                            if p["id"] == p["group_id"] and p["board_name"] == parts[1]], q)}
        if parts == ["search", "board"]:
            return {"board": [current_board, board(OTHER_BOARD)]}
        if parts == ["search", "article"] and q.get("board"):
            self.last_search = dict(q)
            filtered = [
                p for p in posts
                if p["board_name"] == q.get("board")
                and q.get("title1", "") in p["title"] and q.get("author", "") in p["user"]["id"]
            ]
            return list_page("article", filtered, q)
        if parts == ["favorpost"]:
            return list_page("article", posts, q)
        if parts in (["widget", "topten"], ["widget", "recommend"]):
            return {"article": posts, "title": "论坛话题"}
        if parts[0] == "favorite" and len(parts) == 2:
            return {"board": [current_board] if favorite else []}
        if parts == ["collection"]:
            rows = [
                {"gid": p["id"], "bname": BOARD, "title": p["title"], "user": p["user"]}
                for p in posts if p["id"] in state["collection"]
            ]
            return list_page("article", rows, q)
        if len(parts) == 3 and parts[0] == "threads" and parts[1] in (BOARD, OTHER_BOARD) and parts[2] in self.posts:
            group = parts[2]
            floors = [self.decorate(p, state) for p in posts if p["group_id"] == group]
            return {**self.decorate(self.posts[group], state), **list_page("article", floors, q),
                    "collect": group in state["collection"]}
        if len(parts) == 3 and parts[0] == "article" and parts[1] in (BOARD, OTHER_BOARD) and parts[2] in self.posts:
            return self.decorate(self.posts[parts[2]], state)
        if len(parts) == 4 and parts[0] == "article" and parts[1] in (BOARD, OTHER_BOARD) and parts[2] in ("like", "votedown") and parts[3] in self.posts:
            state["reactions"][parts[3]] = parts[2]
            return self.decorate(self.posts[parts[3]], state)
        if parts == ["user", "getinfo"]:
            return user(account)
        if parts[:2] == ["user", "query"] and len(parts) == 3:
            return user(parts[2])
        if parts == ["blacklist", "list"]:
            return list_page("user", [user(n) for n in sorted(state["blacklist"])], q)
        if parts[0] == "mail" and len(parts) >= 2 and parts[1] in state["mail"]:
            box = state["mail"][parts[1]]
            if len(parts) == 2:
                return list_page("mail", list(box.values()), q)
            return box.get(parts[-1])
        if parts[0] == "refer" and len(parts) == 2:
            refer = {"index": "1", "id": TOPIC, "group_id": TOPIC, "board_name": BOARD,
                     "user": user("author"), "title": "测试提醒", "is_read": parts[1] in state["read"]}
            return list_page("article", [refer], q)
        if parts[0] in ("vote", "bet") and len(parts) == 2:
            return self.ballot(parts[0], parts[1], state)
        if parts[:2] == ["attachment", BOARD] and len(parts) == 3:
            return self.attachment()
        return None

    def write(self, parts, form, raw, account, state):
        if parts == ["article", BOARD, "post"] and form.get("title") and form.get("content"):
            aid = self.new_id()
            reply = form.get("reid", "")
            parent = self.posts.get(reply)
            group = parent["group_id"] if parent else aid
            self.posts[aid] = article(aid, group_id=group, reply_id=reply, title=form["title"],
                                      content=form["content"], user=user(account), position=len(self.posts) + 1)
            return self.posts[aid]
        if len(parts) == 4 and parts[:2] == ["article", BOARD] and parts[3] in self.posts:
            aid = parts[3]
            if parts[2] == "delete" and aid != TOPIC:
                return self.posts.pop(aid)
            if parts[2] == "update" and form.get("title") and form.get("content"):
                self.posts[aid].update(title=form["title"], content=form["content"])
                return self.posts[aid]
        if parts[0] == "favorite" and len(parts) == 3 and form.get("name") == BOARD:
            state["favorite"] = parts[1] == "add"
            return {"board": [board(BOARD, True)] if state["favorite"] else []}
        if parts[0] == "collection" and len(parts) == 2 and form.get("id") in self.posts:
            aid = form["id"]
            if parts[1] == "add":
                state["collection"].add(aid)
            elif parts[1] == "delete":
                state["collection"].discard(aid)
            else:
                return None
            return self.posts[aid]
        if parts[0] == "blacklist" and len(parts) == 2 and form.get("id"):
            if parts[1] == "add":
                state["blacklist"].add(form["id"])
            elif parts[1] == "delete":
                state["blacklist"].discard(form["id"])
            else:
                return None
            return STATUS
        if parts == ["mail", "send"] or (len(parts) == 4 and parts[0] == "mail" and parts[2] in ("reply", "forward")):
            aid = self.new_id()
            mail = {"index": aid, "box_name": "outbox", "title": form.get("title", "转发测试邮件"),
                    "content": form.get("content", "转发内容"), "user": user(form.get("id") or form.get("target") or "author"),
                    "is_read": True, "post_time": "1730000001"}
            state["mail"]["outbox"][aid] = mail
            return STATUS if parts == ["mail", "send"] else mail
        if len(parts) == 4 and parts[0] == "mail" and parts[2] == "delete" and parts[1] in state["mail"]:
            return state["mail"][parts[1]].pop(parts[3], None)
        if len(parts) in (3, 4) and parts[0] == "refer" and parts[2] == "setRead":
            state["read"].add(parts[1])
            return STATUS if len(parts) == 3 else self.read(parts[:2], {}, account, state)
        if len(parts) == 2 and parts[0] == "vote" and form.get("vote"):
            state["votes"][parts[1]] = form["vote"]
            return self.ballot("vote", parts[1], state)
        if len(parts) == 2 and parts[0] == "bet" and form.get("biid") and form.get("score"):
            state["bets"][parts[1]] = {"biid": form["biid"], "score": int(form["score"])}
            return self.ballot("bet", parts[1], state)
        if len(parts) == 4 and parts[:3] == ["attachment", BOARD, "add"]:
            header, sep, data = raw.partition(b"\r\n\r\n")
            name = re.search(rb'filename="([^"]+)"', header)
            if not sep or not name or b'name="file"' not in header:
                return None
            boundary = header.split(b"\r\n", 1)[0]
            payload = data.split(b"\r\n" + boundary, 1)[0]
            self.uploads[self.new_id()] = (name[1].decode("utf-8", errors="replace"), payload)
            return self.attachment()
        if len(parts) == 4 and parts[:3] == ["attachment", BOARD, "delete"]:
            self.uploads.pop(parts[3], None)
            return self.attachment()
        return None

    def decorate(self, post, state):
        flags = state["reactions"].get(post["id"])
        return {**post, "is_liked": flags == "like", "is_votedown": flags == "votedown",
                "like_sum": int(flags == "like"), "votedown_sum": int(flags == "votedown")}

    def ballot(self, kind, aid, state):
        if kind == "vote":
            choice = state["votes"].get(aid)
            return {"vid": aid, "aid": aid, "title": "测试投票", "type": 0, "limit": 1,
                    "is_result_voted": choice is not None,
                    "options": [{"viid": "1", "label": "选项一", "num": int(choice == "1")}]}
        return {"bid": aid, "aid": aid, "title": "测试竞猜", "desc": "离线竞猜", "limit": 100,
                "bitems": [{"biid": "1", "label": "选项一", "num": 1}], "mybet": state["bets"].get(aid)}

    def attachment(self):
        return {"file": [
            {"name": name, "url": "/uploads/" + aid, "size": str(len(data))}
            for aid, (name, data) in self.uploads.items()
        ], "remain_count": 8 - len(self.uploads)}


def parse_pairs(raw):
    return {key: values[0] for key, values in parse_qs(raw, keep_blank_values=True).items()}


class Handler(BaseHTTPRequestHandler):
    fixture = Fixture()
    lock = Lock()

    def do_GET(self):
        self.handle_request("GET")

    def do_POST(self):
        self.handle_request("POST")

    def handle_request(self, method):
        parsed = urlsplit(self.path)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 <= size <= 34 * (1 << 20):
                raise ValueError("bad content length")
            body = self.rfile.read(size)
            form = {}
            if self.headers.get_content_type() == "application/x-www-form-urlencoded":
                form = parse_pairs(body.decode("utf-8"))
            with self.lock:
                status, result = self.fixture.dispatch(method, unquote(parsed.path), parse_pairs(parsed.query), form, body)
                if isinstance(result, bytes):
                    data = result
                    if parsed.path == "/fixture.png":
                        media = "image/png"
                    elif parsed.path.lower().endswith(".wav"):
                        media = "audio/wav"
                    else:
                        media = "application/octet-stream"
                else:
                    data = json.dumps(result, ensure_ascii=False).encode("utf-8")
                    media = "application/json; charset=utf-8"
        except ValueError:
            status, data, media = 400, b'{"code":"0400","msg":"invalid fixture request"}', "application/json"
        self.send_response(status)
        self.send_header("Content-Type", media)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, _format, *_args):
        # Do not include OAuth tokens or form data in fixture output.
        return


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=17462)
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Handler) as server:
        print(f"Forum fixture ready at http://127.0.0.1:{server.server_port}", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
