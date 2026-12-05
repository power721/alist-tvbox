# coding=utf-8
import base64
import builtins
import hashlib
import html
import http.client
import inspect
import json
import os
import re
import sys
import threading
import time
import types
from abc import ABCMeta, abstractmethod
from importlib.machinery import SourceFileLoader
from pathlib import Path
from urllib.parse import unquote, urljoin, urlencode, urlsplit
from xml.etree import ElementTree

import requests
from Crypto.Cipher import AES
from Crypto.Hash import SHA256
from Crypto.Protocol.KDF import HKDF
from Crypto.PublicKey import ECC
from lxml import etree

# 进程级共享状态的 sys.modules 条目名。新版宿主每个站点各执行一份 Atvp 模块副本,
# 模块级全局互不相通;sys 全解释器唯一,跨副本去重的状态挂在它的 modules 表里。
# 用途:插件密文预热 daemon 的进程级去重(多站点 init 只起一个下载线程)。
_PROCESS_SCOPE = "_atvp_process_scope"

# getCache/setCache/delCache 的持久化存储(进程级单例):
# 服务端 T4 运行时由 Java 侧注入 ATVP_CACHE_FILE(按站点隔离的 JSON 文件),
# 未设置(本地裸跑/无文件系统约定的环境)退化为进程内存,不落盘。
_kv_store_lock = threading.Lock()
_kv_store = None
_KV_MISSING = object()


def _load_kv_store():
    global _kv_store
    if _kv_store is not None:
        return _kv_store
    path = os.environ.get("ATVP_CACHE_FILE", "")
    _kv_store = {"path": path.strip(), "data": {}}
    if _kv_store["path"]:
        try:
            with open(_kv_store["path"], "r", encoding="utf-8") as handle:
                loaded = json.load(handle)
            if isinstance(loaded, dict):
                _kv_store["data"] = {str(key): str(value) for key, value in loaded.items()}
        except FileNotFoundError:
            pass
        except (OSError, ValueError):
            # 首次启动无文件是常态(FileNotFoundError),坏文件/读失败才提示
            print("[ATVP] cache file unavailable, starting empty: %s" % _kv_store["path"], file=sys.stderr)
    return _kv_store


def _save_kv_store(store):
    # 原子写:先写 .tmp 再 os.replace,读端(重启后的新 worker)不会看到半截 JSON
    if not store.get("path"):
        return
    tmp = store["path"] + ".tmp"
    try:
        os.makedirs(os.path.dirname(store["path"]) or ".", exist_ok=True)
        with open(tmp, "w", encoding="utf-8") as handle:
            json.dump(store["data"], handle, ensure_ascii=False)
        os.replace(tmp, store["path"])
    except OSError:
        print("[ATVP] cache file write failed: %s" % store["path"], file=sys.stderr)


class _FallbackSpider(metaclass=ABCMeta):
    _instance = None

    def __init__(self):
        self.extend = ''

    def __new__(cls, *args, **kwargs):
        if cls._instance:
            return cls._instance
        else:
            cls._instance = super().__new__(cls)
            return cls._instance

    @abstractmethod
    def init(self, extend=""):
        pass

    def homeContent(self, filter):
        pass

    def homeVideoContent(self):
        pass

    def categoryContent(self, tid, pg, filter, extend):
        pass

    def detailContent(self, ids):
        pass

    def searchContent(self, key, quick, pg="1"):
        pass

    def playerContent(self, flag, id, vipFlags):
        pass

    def liveContent(self, url):
        pass

    def localProxy(self, param):
        pass

    def isVideoFormat(self, url):
        pass

    def manualVideoCheck(self):
        pass

    def action(self, action):
        pass

    def destroy(self):
        pass

    def getName(self):
        pass

    def getDependence(self):
        return []

    def loadSpider(self, name):
        return self.loadModule(name).Spider()

    def loadModule(self, name):
        path = os.path.join(os.getcwd(), f"{name}.py")
        return SourceFileLoader(name, path).load_module()

    def regStr(self, reg, src, group=1):
        m = re.search(reg, src)
        src = ''
        if m:
            src = m.group(group)
        return src

    def removeHtmlTags(self, src):
        clean = re.compile('<.*?>')
        return re.sub(clean, '', src)

    def cleanText(self, src):
        clean = re.sub('[\U0001F600-\U0001F64F\U0001F300-\U0001F5FF\U0001F680-\U0001F6FF\U0001F1E0-\U0001F1FF]', '',
                       src)
        return clean

    def fetch(self, url, params=None, cookies=None, headers=None, timeout=5, verify=True, stream=False,
              allow_redirects=True):
        rsp = requests.get(url, params=params, cookies=cookies, headers=headers, timeout=timeout, verify=verify,
                           stream=stream, allow_redirects=allow_redirects)
        rsp.encoding = 'utf-8'
        return rsp

    def post(self, url, params=None, data=None, json=None, cookies=None, headers=None, timeout=5, verify=True,
             stream=False, allow_redirects=True):
        rsp = requests.post(url, params=params, data=data, json=json, cookies=cookies, headers=headers, timeout=timeout,
                            verify=verify, stream=stream, allow_redirects=allow_redirects)
        rsp.encoding = 'utf-8'
        return rsp

    def html(self, content):
        return etree.HTML(content)

    def str2json(str):
        return json.loads(str)

    def json2str(str):
        return json.dumps(str, ensure_ascii=False)

    def getProxyUrl(self, local=True):
        raise NotImplementedError("Proxy runtime is not available in local tests")

    def log(self, msg):
        if isinstance(msg, (dict, list)):
            print(json.dumps(msg, ensure_ascii=False))
        else:
            print(f"{msg}")

    def getCache(self, key):
        # 服务端 T4 运行时的持久化实现:inner 插件继承本类,经 ATVP_CACHE_FILE 落盘
        with _kv_store_lock:
            store = _load_kv_store()
            return store["data"].get(str(key))

    def setCache(self, key, value):
        with _kv_store_lock:
            store = _load_kv_store()
            store["data"][str(key)] = str(value)
            _save_kv_store(store)

    def delCache(self, key):
        with _kv_store_lock:
            store = _load_kv_store()
            if store["data"].pop(str(key), _KV_MISSING) is not _KV_MISSING:
                _save_kv_store(store)


# ---- 新版宿主兼容层 ---------------------------------------------------------
# 新版 FongMi(2026-10 运行时重构起)重写了内置 base/spider.py:fetch/post/html/regStr/
# 缓存等旧 API 全部移除,网络改走宿主注入的 self.net(结果放 dict,不再抛连接异常),
# 本地存储改走 self.local,本地代理入口 localProxy 改名 proxy。
# 旧版宿主(OK影视/老 FongMi)与无宿主环境(_FallbackSpider)的基类这些 API 一应俱全,
# 不做任何改动;这里按「宿主基类缺什么补什么」生成兼容基类,让同一份 Atvp.py 与
# 内部爬虫在两类宿主上行为一致。
_HOST_COMPAT_METHODS = (
    "fetch", "post", "html",
    "regStr", "removeHtmlTags", "cleanText",
    "getCache", "setCache", "delCache",
    "getProxyUrl",
)
_REDIRECT_STATUSES = (301, 302, 303, 307, 308)
_MAX_REDIRECTS = 30


class _CompatHeaders:
    """大小写不敏感的响应头(requests.Response.headers 语义)。

    宿主对重名响应头给列表,requests 侧是后者覆盖前者,取值同样取最后一个;
    raw() 保留原始值,供 Set-Cookie 这类不可合并的头取全部。"""

    def __init__(self, values):
        self._raw = {str(key).lower(): value for key, value in (values or {}).items()}
        self._store = {}
        for key, value in (values or {}).items():
            if isinstance(value, (list, tuple)):
                value = value[-1] if value else ""
            self._store[str(key).lower()] = (str(key), value)

    def raw(self, key):
        return self._raw.get(str(key).lower())

    def __getitem__(self, key):
        return self._store[str(key).lower()][1]

    def __contains__(self, key):
        return str(key).lower() in self._store

    def __iter__(self):
        return iter(item[0] for item in self._store.values())

    def __len__(self):
        return len(self._store)

    def __bool__(self):
        return bool(self._store)

    def get(self, key, default=None):
        item = self._store.get(str(key).lower())
        return default if item is None else item[1]

    def keys(self):
        return [item[0] for item in self._store.values()]

    def values(self):
        return [item[1] for item in self._store.values()]

    def items(self):
        return list(self._store.values())


class _CompatCookies(dict):
    """按名取值的简化 cookie 容器(requests.Response.cookies 的常用子集)。"""

    @staticmethod
    def parse(values):
        cookies = _CompatCookies()
        if isinstance(values, str):
            values = [values]
        for header in values or []:
            # 只取首个 name=value 对,属性(Path/Domain/Expires...)忽略:
            # 旧宿主每次请求都是独立会话,cookie 本就不跨请求持久
            name, separator, value = str(header).split(";", 1)[0].strip().partition("=")
            if not separator or not name.strip():
                continue
            value = value.strip()
            if len(value) > 1 and value[0] == '"' and value[-1] == '"':
                value = value[1:-1]
            cookies[name.strip()] = value
        return cookies

    def get(self, name, default=None, domain=None, path=None):
        return dict.get(self, name, default)

    def get_dict(self, domain=None, path=None):
        return dict(self)


class _NetResponse:
    """宿主网络结果包装成 requests.Response 的常用子集。

    旧基类的 fetch/post 强制 utf-8 解码,这里保持一致(调用方可改 encoding 后再取 text)。"""

    def __init__(self, url, code, headers, history=None):
        self.url = url
        self.status_code = int(code or 0)
        self.headers = _CompatHeaders(headers)
        self.cookies = _CompatCookies.parse(self.headers.raw("Set-Cookie"))
        self.history = history or []
        self.encoding = "utf-8"
        self.reason = http.client.responses.get(self.status_code, "")
        self.elapsed = 0
        self._content = None

    @property
    def content(self):
        if self._content is None:
            self._content = b"".join(self.iter_content(65536))
            self.close()
        return self._content

    @property
    def text(self):
        try:
            return str(self.content, self.encoding or "utf-8", errors="replace")
        except LookupError:
            return str(self.content, "utf-8", errors="replace")

    @property
    def ok(self):
        return self.status_code < 400

    def json(self, **kwargs):
        return json.loads(self.text, **kwargs)

    def iter_content(self, chunk_size=1, decode_unicode=False):
        content, offset = self.content, 0
        while offset < len(content):
            yield content[offset:offset + chunk_size]
            offset += chunk_size

    def raise_for_status(self):
        if self.status_code >= 400:
            raise requests.exceptions.HTTPError(f"{self.status_code} Error for url: {self.url}")

    def close(self):
        pass

    def __enter__(self):
        return self

    def __exit__(self, *exc_info):
        self.close()

    def __bool__(self):
        return self.ok

    def __repr__(self):
        return f"<_NetResponse [{self.status_code}]>"


class _NetBuffered(_NetResponse):
    """宿主 req 的结果:正文整体缓冲。"""

    def __init__(self, url, result, history=None):
        content = result.get("content")
        super().__init__(url, result.get("code"), result.get("headers"), history)
        self._content = content if isinstance(content, bytes) else str(content or "").encode("utf-8")


class _NetStream(_NetResponse):
    """stream=True 的响应:宿主 openStream 收到响应头即返回,正文按需分段读。

    活性探测类调用只看 status_code 就 close,不会把正文也拖下来(与 requests 的
    stream=True 一致);取 content/text 时读完整个正文并缓存。"""

    def __init__(self, url, stream, history=None):
        super().__init__(url, stream.code, stream.headers, history)
        self._stream = stream

    def iter_content(self, chunk_size=1, decode_unicode=False):
        if self._content is not None:
            yield from _NetResponse.iter_content(self, chunk_size, decode_unicode)
            return
        size = min(1048576, max(1, int(chunk_size or 1)))
        while True:
            try:
                chunk = self._stream.read(size)
            except Exception as error:
                raise _stream_error(error) from error
            if not chunk:
                break
            yield chunk

    def close(self):
        self._stream.close()


def _timeout_millis(timeout):
    """requests 的超时(秒;数或 (连接, 读取) 元组,None=不限)转宿主毫秒(0=不限)。"""
    if isinstance(timeout, (tuple, list)):
        timeout = next((value for value in reversed(timeout) if value is not None), None)
    return 0 if timeout is None else max(0, int(float(timeout) * 1000))


def _query_params(params):
    """requests 的 params 语义:None 值丢弃,列表/元组值拆成同名多参数,其余转字符串。
    非 dict(如现成的 query 串)返回 None,由调用方原样拼到地址上。"""
    try:
        items = params.items()
    except AttributeError:
        return None
    result = {}
    for key, value in items:
        values = value if isinstance(value, (list, tuple)) else [value]
        converted = [str(item) for item in values if item is not None]
        if converted:
            result[str(key)] = converted if isinstance(value, (list, tuple)) else converted[0]
    return result


def _encode_body(data, json_body):
    """按 requests 的线上形态组请求体,返回 (body, 默认 Content-Type)。

    json= 的序列化结果与 requests 逐字节一致(ensure_ascii、分隔符相同),请求体参与
    签名的接口不受影响;dict data 走表单编码,str/bytes data 原样发送。"""
    if json_body is not None:
        return json.dumps(json_body, allow_nan=False), "application/json"
    if data is None:
        return None, None
    if isinstance(data, str):
        # requests 对字符串正文不带 Content-Type,宿主的原始正文必须带,取最中性的类型
        return data, "text/plain"
    if isinstance(data, (bytes, bytearray)):
        return list(bytes(data)), "application/octet-stream"
    pairs = []
    try:
        items = data.items() if hasattr(data, "items") else list(data)
    except Exception:
        items = []
    for key, value in items:
        values = value if isinstance(value, (list, tuple)) else [value]
        for item in values:
            if item is not None:
                pairs.append((str(key), str(item)))
    return urlencode(pairs), "application/x-www-form-urlencoded"


def _cookie_header(host, jar, base=""):
    """拼请求 Cookie 头:显式 Cookie 头在前,再补其中没有的 cookie。
    jar 元素为 (域名, 名, 值);域名为空表示调用方显式传入,不限域名。"""
    pairs = [pair.strip() for pair in str(base or "").split(";") if pair.strip()]
    names = {pair.split("=", 1)[0].strip() for pair in pairs}
    for cookie_host, name, value in jar:
        if name in names or not (not cookie_host or host == cookie_host or host.endswith("." + cookie_host)):
            continue
        names.add(name)
        pairs.append(f"{name}={value}")
    return "; ".join(pairs)


def _harvest_cookies(host, response, jar):
    for name, value in response.cookies.items():
        jar[:] = [item for item in jar if not (item[0] == host and item[1] == name)]
        jar.append((host, name, value))


def _request_error(message, timeout=None):
    """网络失败还原成 requests 的异常类型,让爬虫里 except ConnectionError/Timeout 的
    分支照常工作。宿主 req 把失败放进结果的 error 字段;timeout 未显式给出时按文案判断。"""
    text = str(message or "network request failed")
    if timeout is None:
        timeout = "timed out" in text.lower()
    return (requests.exceptions.Timeout if timeout else requests.exceptions.ConnectionError)(text)


def _stream_error(error):
    """宿主流式接口(openStream/read)抛的是 Java 异常,同样还原成 requests 的异常类型。"""
    return _request_error(f"{type(error).__name__}: {error}", "Timeout" in type(error).__name__)


def _host_request(spider, method, url, params=None, data=None, json_body=None, cookies=None,
                  headers=None, timeout=5, verify=True, stream=False, allow_redirects=True):
    net = getattr(spider, "net", None)
    if not callable(getattr(net, "req", None)):
        # 宿主未注入网络(如爬虫自行 new 出来、没经 Atvp 同步资源的子爬虫):退回 requests 直连
        rsp = requests.request(method, url, params=params, data=data, json=json_body, cookies=cookies,
                               headers=headers, timeout=timeout, verify=verify, stream=stream,
                               allow_redirects=allow_redirects)
        rsp.encoding = "utf-8"
        return rsp

    headers = {str(key): str(value) for key, value in (headers or {}).items() if value is not None}
    base_cookie = next((value for key, value in headers.items() if key.lower() == "cookie"), "")
    headers = {key: value for key, value in headers.items() if key.lower() != "cookie"}
    jar = [("", str(key), str(value)) for key, value in (cookies or {}).items()]
    body, content_type = _encode_body(data, json_body)
    if content_type and not any(key.lower() == "content-type" for key in headers):
        headers["Content-Type"] = content_type
    query = _query_params(params)
    if isinstance(params, str) and params:
        url = url + (("&" if urlsplit(url).query else "?") + params)
    timeout_ms = _timeout_millis(timeout)
    # stream=True 走宿主的惰性流(宿主没给流接口时退回整体缓冲)
    streaming = bool(stream) and callable(getattr(net, "openStream", None))
    history = []
    for _ in range(_MAX_REDIRECTS + 1):
        host = urlsplit(url).hostname or ""
        request_headers = dict(headers)
        cookie = _cookie_header(host, jar, base_cookie)
        if cookie:
            request_headers["Cookie"] = cookie
        options = {"method": method, "timeout": timeout_ms, "redirect": 0}
        if not streaming:
            options["buffer"] = 3
        if query:
            options["params"] = query
        if body is not None:
            options["body"] = body
        if request_headers:
            options["headers"] = request_headers
        if streaming:
            try:
                response = _NetStream(url, net.openStream(url, options), history)
            except Exception as error:
                raise _stream_error(error) from error
        else:
            result = net.req(url, options)
            if result.get("error"):
                raise _request_error(result["error"])
            response = _NetBuffered(url, result, history)
        _harvest_cookies(host, response, jar)
        # 宿主自动跟随重定向后不回跳转后的地址,所以关掉它的跟随(redirect: 0)在这里自己跟:
        # 最终 url 与沿途 Set-Cookie 的传递都还原成 requests 的样子
        if not allow_redirects or response.status_code not in _REDIRECT_STATUSES or "Location" not in response.headers:
            return response
        # 跳转响应的正文用不上,流式响应先关掉再跟
        response.close()
        history = history + [response]
        url = urljoin(url, response.headers["Location"])
        if method != "HEAD" and response.status_code not in (307, 308):
            method, body = "GET", None
            headers = {key: value for key, value in headers.items() if key.lower() != "content-type"}
    response.close()
    raise requests.exceptions.TooManyRedirects(f"Exceeded {_MAX_REDIRECTS} redirects.")


class _MemoryLocal:
    """宿主没注入 self.local 时的 getCache/setCache 后端:进程内字典,不持久。"""

    def __init__(self):
        self._data = {}

    def get(self, key, default=None):
        return self._data.get(key, default)

    def set(self, key, value):
        self._data[key] = value

    def delete(self, key):
        self._data.pop(key, None)


_MEMORY_LOCAL = _MemoryLocal()


def _host_local(spider):
    local = getattr(spider, "local", None)
    if callable(getattr(local, "get", None)) and callable(getattr(local, "set", None)):
        return local
    return _MEMORY_LOCAL


class _HostCompat:
    """旧宿主爬虫 API 在新版宿主上的等价实现,按需挂到兼容基类上(见 _missing_host_compat)。"""

    def fetch(self, url, params=None, cookies=None, headers=None, timeout=5, verify=True, stream=False,
              allow_redirects=True):
        return _host_request(self, "GET", url, params=params, cookies=cookies, headers=headers,
                             timeout=timeout, verify=verify, stream=stream, allow_redirects=allow_redirects)

    def post(self, url, params=None, data=None, json=None, cookies=None, headers=None, timeout=5, verify=True,
             stream=False, allow_redirects=True):
        return _host_request(self, "POST", url, params=params, data=data, json_body=json, cookies=cookies,
                             headers=headers, timeout=timeout, verify=verify, stream=stream,
                             allow_redirects=allow_redirects)

    def html(self, content):
        return etree.HTML(content)

    def regStr(self, reg, src, group=1):
        m = re.search(reg, src)
        src = ''
        if m:
            src = m.group(group)
        return src

    def removeHtmlTags(self, src):
        clean = re.compile('<.*?>')
        return re.sub(clean, '', src)

    def cleanText(self, src):
        clean = re.sub('[\U0001F600-\U0001F64F\U0001F300-\U0001F5FF\U0001F680-\U0001F6FF\U0001F1E0-\U0001F1FF]', '',
                       src)
        return clean

    def getCache(self, key):
        value = _host_local(self).get(str(key))
        # 旧宿主语义:带 expiresAt 的字典条目到期即删
        if isinstance(value, dict) and "expiresAt" in value:
            try:
                expired = int(value["expiresAt"]) < int(time.time())
            except (TypeError, ValueError):
                expired = False
            if expired:
                self.delCache(key)
                return None
        return value

    def setCache(self, key, value):
        if isinstance(value, (int, float)):
            value = str(value)
        _host_local(self).set(str(key), value)
        return "succeed"

    def delCache(self, key):
        _host_local(self).delete(str(key))
        return "succeed"

    def getProxyUrl(self, params=None, local=True):
        # 旧宿主两种调用形态:getProxyUrl(local) 与 getProxyUrl(params)
        if isinstance(params, bool):
            local, params = params, None
        return self.proxyUrl(params, local=local)


def _process_scope():
    """进程级共享状态。新版宿主每个站点各执行一份 Atvp 模块副本,模块级全局互不相通;
    sys.modules 全解释器唯一,跨副本去重的状态挂在它的私有条目上。"""
    state = sys.modules.get(_PROCESS_SCOPE)
    if state is None:
        state = types.ModuleType(_PROCESS_SCOPE)
        state.preheat_lock = threading.Lock()
        state.preheat_started = False
        # 并发首见时以先落位者为准
        state = sys.modules.setdefault(_PROCESS_SCOPE, state)
    return state


def _positional_params(method):
    """method 能接受的位置参数个数上限;*args 形态记为 99。"""
    try:
        parameters = inspect.signature(method).parameters.values()
    except (TypeError, ValueError):
        return 0
    count = 0
    for param in parameters:
        if param.kind == inspect.Parameter.VAR_POSITIONAL:
            return 99
        if param.kind in (inspect.Parameter.POSITIONAL_ONLY, inspect.Parameter.POSITIONAL_OR_KEYWORD):
            count += 1
    return count


def _adapt_proxy_result(result):
    """内部爬虫按旧契约返回的 [code, mime, body, headers?, base64旗标?] 适配新宿主:
    第五格 base64 旗标宿主已不认,在这里解成 bytes;正文统一成 bytes/str。"""
    if not isinstance(result, (list, tuple)) or len(result) < 3:
        return result
    body = result[2]
    if len(result) > 4 and result[4] == 1 and not isinstance(body, (bytes, bytearray)):
        text = str(body or "")
        if "base64," in text:
            text = text.split("base64,", 1)[1]
        text = text.strip()
        body = base64.b64decode(text + "=" * (-len(text) % 4))
    elif isinstance(body, memoryview):
        body = body.tobytes()
    elif isinstance(body, bytearray):
        body = bytes(body)
    elif body is None:
        body = b""
    adapted = [result[0], result[1], body]
    if len(result) > 3:
        headers = result[3]
        adapted.append(dict(headers) if isinstance(headers, (list, tuple)) else headers)
    return adapted


def _make_inner_import(inner_base):
    """内部爬虫模块的 __import__:把 base / base.spider 指向兼容基类,其余交给标准导入。"""
    real_import = builtins.__import__
    base_module = types.ModuleType("base")
    spider_module = types.ModuleType("base.spider")
    spider_module.Spider = inner_base
    base_module.spider = spider_module

    def _import(name, globals=None, locals=None, fromlist=(), level=0):
        if level == 0 and (name == "base" or name.startswith("base.")):
            return spider_module if fromlist and name != "base" else base_module
        return real_import(name, globals, locals, fromlist, level)

    return _import


def _missing_host_compat(host_spider):
    return [name for name in _HOST_COMPAT_METHODS if not hasattr(host_spider, name)]


try:
    from base.spider import Spider as HostSpider
except Exception:
    HostSpider = _FallbackSpider
# 宿主基类缺旧 API(新版 FongMi)时补齐;内部爬虫 from base.spider import Spider 拿到的
# 仍是宿主原基类,同样缺,装载时把该导入重定向到补齐后的基类(_INNER_IMPORT)。
_missing = _missing_host_compat(HostSpider)
_INNER_IMPORT = None
if _missing:
    HostSpider = type(HostSpider)("_AtvpCompatSpider", (HostSpider,),
                                  {name: getattr(_HostCompat, name) for name in _missing})
    _INNER_IMPORT = _make_inner_import(HostSpider)


class _ModuleFilter:
    def __init__(self, module):
        self._module = module

    def __getattr__(self, name):
        return getattr(self._module, name)


class Spider(HostSpider):
    PUBLIC_KEY_XOR = 23
    MASTER_SECRET_XOR = 41
    DETAIL_PREFIX = "atvp_detail:"
    GROUP_PREFIX = "atvp_group:"
    RESUME_PREFIX = "atvp_resume:"
    PUSH_PREFIX = "push://"
    CHECK_LINK_HOSTS = (
        "alipan.com", "aliyundrive.com", "123pan.com", "123pan.cn",
        "123684.com", "123685.com", "123865.com", "123912.com", "123592.com",
        "123684.cn", "123685.cn", "123865.cn", "123912.cn", "123592.cn",
        "guangyapan.com", "mypikpak.com", "xunlei.com", "quark.cn", "139.com",
        "uc.cn", "115.com", "115cdn.com", "anxia.com", "189.cn", "baidu.com",
    )
    _LEADING_XML_DECL_RE = re.compile(r"<\?xml[^>]*\?>", re.I)
    _LEADING_HTML_TRIM_CHARS = "\ufeff" + "".join(chr(index) for index in range(33))
    _public_key_chunks = [
        "N0dCVVteVDdcUk46Ojo6Og==",
        "ZCBTJG0vKh06Ojo6OlJZUw==",
        "PFZOeHBnQWJ2f2dhe3RTIQ==",
        "cm8mWk1hXCNUQXJbWnlCfg==",
        "Rk5TXCVBYFZuUlZTXnFnIw==",
        "VDdcUk46Ojo6Oh1aVHhgVQ==",
        "Ojo6OjpVUlBeWTdHQlVbXg==",
    ]
    _master_secret_chunks = [
        "T0tPGg==",
        "T0wEER4QHQQdTEtMEEodTw==",
        "HxodEBlLSEoEERFIEQQdHA==",
    ]

    def __init__(self):
        super().__init__()
        self.name = "Atvp"
        self._inner = None
        self._backend_api = ""
        self._vod_token = ""
        self._localProxyConfig = {}
        self._localProxyBase = None
        self._detail_result_cache = {}
        self._search_keyword_cache = {}
        self._play_context_cache = {}
        self._resume_context_cache = {}
        self._filters = []
        self._preheat_cache_dir = None

    def init(self, extend=""):
        self.extend = extend or ""
        payload = self._decode_ext_payload(self.extend)
        source, inner_extend = self._split_ext(self.extend)
        self._backend_api = self._resolve_backend_api(source, payload)
        self._vod_token = self._resolve_vod_token(payload)
        self.log(
            "Atvp link check configured: "
            f"api={self._backend_api or '-'}, token={'yes' if self._vod_token else 'no'}"
        )
        self._localProxyConfig = payload.get("local_proxy_config") if isinstance(payload, dict) else {}
        # T4 服务端运行时身份:后端按代理策略注入(t4=凭证屏障盘强制 /p 且 Cookie 不下发;
        # t4-direct=无凭证屏障盘直链直出)。T3 设备端不注入,维持 client-proxy 语义
        self._t4PlayType = str(payload.get("t4_play_type") or "")
        self._start_preheat_daemon(payload)
        package_text = self._load_source(source)
        source_text = package_text if self._is_raw_source(payload) else self._decrypt_secspider_source(package_text)
        spider_cls = self._load_inner_spider_class(source_text)
        self._inner = spider_cls()
        self._share_host_resources(self._inner)
        # 宿主标记: inner 据此感知自己运行在 TVBox(Atvp)环境。
        # 如红果据此在 playerContent 里经 hgdanmaku:// 标记下发弹幕(由 spring.jar
        # VideoStreamProxy 原生拉取), atv-player 直载宿主不打标记, 走 danmakuContent。
        try:
            self._inner._atvp_host = True
        except Exception:
            pass
        result = self._inner.init(inner_extend)
        self._filters = self._load_filters(payload)
        return result

    def getName(self):
        if self._inner is not None and hasattr(self._inner, "getName"):
            return self._inner.getName()
        return self.name

    def _share_host_resources(self, inner):
        """新版宿主把网络/本地存储/JS/对话框以实例属性注入蜘蛛,宿主代建的子爬虫
        (loadSpider)由宿主同步一份;inner 是这里自己构造的,不经宿主注册,手动同步。
        旧宿主没有这些属性,循环体不执行。"""
        for name in ("net", "local", "js", "dialog", "siteKey"):
            if hasattr(self, name):
                setattr(inner, name, getattr(self, name))

    def _category_mode_enabled(self):
        if self._inner is None:
            return False
        return bool(getattr(self._inner, "backend_parse", False))

    def _split_ext(self, extend):
        raw = str(extend or "").strip()
        payload = self._decode_ext_payload(raw)
        if payload is not None:
            source = str(payload.get("source") or payload.get("api") or "").strip()
            return source, self._compose_inner_extend(payload)
        if "@@" not in raw:
            return raw, ""
        source, inner = raw.split("@@", 1)
        return source.strip(), inner

    def _decode_ext_payload(self, extend):
        raw = str(extend or "").strip()
        if not raw:
            return None
        try:
            decoded = base64.b64decode(raw).decode("utf-8")
            payload = json.loads(decoded)
        except Exception:
            return None
        if not isinstance(payload, dict):
            return None
        return payload if payload.get("source") or payload.get("api") else None

    def _is_raw_source(self, payload):
        return isinstance(payload, dict) and payload.get("raw") is True

    def _compose_inner_extend(self, payload):
        data_value = payload.get("data")
        token_value = str(payload.get("token") or "").strip()
        proxy_value = str(payload.get("local_proxy_config") or "").strip()

        extras = {}
        if token_value:
            extras["token"] = token_value
        if proxy_value:
            extras["local_proxy_config"] = proxy_value

        if data_value is None or data_value == "":
            return json.dumps(extras, ensure_ascii=False, separators=(",", ":")) if extras else ""

        if isinstance(data_value, dict):
            merged = dict(data_value)
            merged.update(extras)
            return json.dumps(merged, ensure_ascii=False, separators=(",", ":"))

        data_text = str(data_value)
        if not extras:
            return data_text

        try:
            parsed = json.loads(data_text)
        except Exception:
            parsed = None

        if isinstance(parsed, dict):
            merged = dict(parsed)
            merged.update(extras)
            return json.dumps(merged, ensure_ascii=False, separators=(",", ":"))

        payload_text = {"data": data_text}
        payload_text.update(extras)
        return json.dumps(payload_text, ensure_ascii=False, separators=(",", ":"))

    def _resolve_backend_api(self, source, payload):
        explicit_api = ""
        if isinstance(payload, dict) and payload.get("source"):
            explicit_api = str(payload.get("api") or "").strip()
        if explicit_api:
            return explicit_api.rstrip("/")
        remote_source = str(source or "").strip()
        if not self._is_remote_source(remote_source):
            return ""
        parsed = urlsplit(remote_source)
        if not parsed.scheme or not parsed.netloc:
            return ""
        return f"{parsed.scheme}://{parsed.netloc}".rstrip("/")

    def _resolve_vod_token(self, payload):
        if not isinstance(payload, dict):
            return ""
        token = str(payload.get("token") or "").strip()
        return "" if token == "-" else token

    def _build_backend_endpoint(self, path):
        backend_api = str(self._backend_api or "").rstrip("/")
        if not backend_api:
            raise ValueError(f"Atvp {path} backend api is empty")
        token = str(self._vod_token or "").strip()
        suffix = f"/{token}" if token else ""
        return f"{backend_api}/{path}{suffix}"

    def _is_remote_source(self, source):
        value = str(source or "").strip().lower()
        return value.startswith("http://") or value.startswith("https://")

    def _load_source(self, source):
        target = str(source or "").strip()
        if not target:
            raise ValueError("Atvp source is empty")
        if self._is_remote_source(target):
            # 预热缓存命中则免网络:密文地址带版本参数,插件更新换地址即换缓存文件
            cached = self._read_preheat_cache(target)
            if cached is not None:
                return cached
            rsp = self.fetch(target, timeout=10)
            body = str(rsp.text or "")
            if rsp.status_code != 200 or not body.strip():
                raise ValueError(f"Atvp remote source load failed: {target}")
            return body
        path = Path(target)
        if not path.is_file():
            raise ValueError(f"Atvp local source not found: {target}")
        return path.read_text(encoding="utf-8")

    def _resolve_preheat_cache_dir(self):
        """密文预下载缓存目录;与 spring.jar 的 PluginPreheat 约定同一子目录,
        双方各自锚定 Application 的 cacheDir(非 Chaquopy 环境返回空,缓存不生效)。"""
        if self._preheat_cache_dir is None:
            try:
                from com.chaquo.python import Python
                cache_dir = Python.getPlatform().getApplication().getCacheDir().getAbsolutePath()
                self._preheat_cache_dir = os.path.join(str(cache_dir), "plugin-preheat")
            except Exception:
                self._preheat_cache_dir = ""
        return self._preheat_cache_dir

    def _preheat_cache_file(self, url):
        directory = self._resolve_preheat_cache_dir()
        if not directory:
            return ""
        digest = hashlib.md5(str(url).encode("utf-8")).hexdigest()
        return os.path.join(directory, digest + ".txt")

    def _read_preheat_cache(self, url):
        path = self._preheat_cache_file(url)
        if not path:
            return None
        try:
            if not os.path.isfile(path):
                return None
            text = Path(path).read_text(encoding="utf-8")
            return text if text.strip() else None
        except Exception:
            return None

    def _start_preheat_daemon(self, payload):
        """Python 原生运行模式不经 spring.jar,Atvp 自己拉清单预下载兜底;
        PyProxy 模式下 jar 已预热过,这里命中缓存即秒回,重复下载无害。

        去重是进程级的:新版宿主每个站点各持一份 Atvp 模块副本,模块级标记挡不住
        多站点并发 init 各起一个下载线程(全局搜索时尤其明显)。"""
        if not isinstance(payload, dict):
            return
        manifest = str(payload.get("preheatUrl") or "").strip()
        if not manifest or not self._is_remote_source(manifest):
            return
        state = _process_scope()
        with state.preheat_lock:
            if state.preheat_started:
                return
            state.preheat_started = True
        threading.Thread(target=self._preheat_worker, args=(manifest,), daemon=True).start()

    def _preheat_worker(self, manifest):
        try:
            directory = self._resolve_preheat_cache_dir()
            if not directory:
                return
            os.makedirs(directory, exist_ok=True)
            data = json.loads(str(self.fetch(manifest, timeout=10).text or "{}"))
            items = data.get("plugins") if isinstance(data, dict) else None
            if not isinstance(items, list):
                return
            fetched = 0
            for item in items:
                url = str(item.get("url") or "").strip() if isinstance(item, dict) else ""
                if not url:
                    continue
                target = self._preheat_cache_file(url)
                if not target or (os.path.isfile(target) and os.path.getsize(target) > 0):
                    continue
                try:
                    body = str(self.fetch(url, timeout=10).text or "")
                    if not body.strip():
                        continue
                    # tmp 后缀带 .py 与 Java 侧的 .tmp 区分,防两端并发写同一临时文件
                    tmp = target + ".tmp.py"
                    with open(tmp, "w", encoding="utf-8") as handle:
                        handle.write(body)
                    os.replace(tmp, target)
                    fetched += 1
                except Exception as error:
                    self.log(f"Atvp preheat fetch failed: {error}")
            self.log(f"Atvp preheat daemon done: fetched={fetched}")
        except Exception as error:
            self.log(f"Atvp preheat daemon error: {error}")

    @staticmethod
    def _obfuscate_text_for_test(text, xor_key, chunk_size=16):
        raw = str(text).encode("utf-8")
        chunks = [raw[index:index + chunk_size] for index in range(0, len(raw), chunk_size)]
        encoded = []
        for chunk in reversed(chunks):
            masked = bytes(byte ^ xor_key for byte in chunk)
            encoded.append(base64.b64encode(masked).decode("ascii"))
        return encoded

    def _deobfuscate_chunks(self, chunks, xor_key):
        decoded = []
        for chunk in reversed(list(chunks or [])):
            data = base64.b64decode(chunk)
            decoded.append(bytes(byte ^ xor_key for byte in data))
        return b"".join(decoded).decode("utf-8")

    def _strip_prefix(self, text, prefix):
        value = str(text or "")
        marker = str(prefix or "")
        if marker and value.startswith(marker):
            return value[len(marker):]
        return value

    def _parse_secspider_text(self, package_text):
        headers = {}
        payload = ""
        for line in str(package_text or "").splitlines():
            if line.startswith("//@"):
                key, _, value = line[3:].partition(":")
                headers[key] = value
            elif line.startswith("payload.base64:"):
                payload = self._strip_prefix(line, "payload.base64:")
        required = [
            "name",
            "version",
            "remark",
            "format",
            "alg",
            "wrap",
            "sign",
            "kid",
            "nonce",
            "ek",
            "hash",
            "sig",
        ]
        missing = [key for key in required if key not in headers]
        if missing or not payload:
            raise ValueError(f"Atvp secspider package is missing fields: {missing}")
        if headers["format"] != "secspider/1":
            raise ValueError("Atvp unsupported secspider format")
        if (
                headers["alg"] != "aes-256-gcm"
                or headers["wrap"] != "hkdf-aes-keywrap"
                or headers["sign"] != "ed25519"
        ):
            raise ValueError("Atvp unsupported secspider algorithm suite")
        return headers, payload

    def _build_signing_bytes(self, headers, payload_b64):
        lines = [
            f"//@name:{headers['name']}",
            f"//@version:{headers['version']}",
            f"//@remark:{headers['remark']}",
        ]
        if "id" in headers:
            lines.append(f"//@id:{headers['id']}")
        lines.extend(
            [
                f"//@format:{headers['format']}",
                f"//@alg:{headers['alg']}",
                f"//@wrap:{headers['wrap']}",
                f"//@sign:{headers['sign']}",
                f"//@kid:{headers['kid']}",
                f"//@nonce:{headers['nonce']}",
                f"//@ek:{headers['ek']}",
                f"//@hash:{headers['hash']}",
                f"payload.base64:{payload_b64}",
            ]
        )
        return "\n".join(lines).encode("utf-8")

    def _verify_signature(self, headers, payload_b64, public_key_text):
        from Crypto.Signature import eddsa

        verifier = eddsa.new(ECC.import_key(public_key_text), "rfc8032")
        verifier.verify(
            self._build_signing_bytes(headers, payload_b64),
            base64.b64decode(self._strip_prefix(headers["sig"], "base64:")),
        )

    def _decrypt_secspider_source(self, package_text):
        headers, payload_b64 = self._parse_secspider_text(package_text)
        public_key_text = self._deobfuscate_chunks(
            self._public_key_chunks,
            self.PUBLIC_KEY_XOR,
        )
        master_secret = self._deobfuscate_chunks(
            self._master_secret_chunks,
            self.MASTER_SECRET_XOR,
        ).encode("utf-8")
        try:
            self._verify_signature(headers, payload_b64, public_key_text)
        except ImportError:
            self.log("Atvp: Crypto.Signature.eddsa unavailable, skip secspider signature verification")
        wrap_key = HKDF(
            master=master_secret,
            key_len=32,
            salt=headers["kid"].encode("utf-8"),
            hashmod=SHA256,
            num_keys=1,
            context=f"secspider:{headers['name']}:{headers['version']}:wrap-key".encode("utf-8"),
        )
        wrap_nonce = HKDF(
            master=master_secret,
            key_len=12,
            salt=headers["kid"].encode("utf-8"),
            hashmod=SHA256,
            num_keys=1,
            context=f"secspider:{headers['name']}:{headers['version']}:wrap-nonce".encode("utf-8"),
        )
        wrap_blob = base64.b64decode(self._strip_prefix(headers["ek"], "base64:"))
        wrap_cipher = AES.new(wrap_key, AES.MODE_GCM, nonce=wrap_nonce)
        content_key = wrap_cipher.decrypt_and_verify(wrap_blob[:-16], wrap_blob[-16:])

        payload_blob = base64.b64decode(payload_b64)
        payload_nonce = base64.b64decode(self._strip_prefix(headers["nonce"], "base64:"))
        payload_cipher = AES.new(content_key, AES.MODE_GCM, nonce=payload_nonce)
        source_bytes = payload_cipher.decrypt_and_verify(payload_blob[:-16], payload_blob[-16:])
        source_hash = SHA256.new(source_bytes).hexdigest()
        if headers["hash"] != f"sha256:{source_hash}":
            raise ValueError("Atvp secspider source hash mismatch")
        return source_bytes.decode("utf-8")

    def _sanitize_html_content(self, content):
        if isinstance(content, bytes):
            text = None
            for encoding in (
                    "utf-8-sig",
                    "utf-8",
                    "utf-16",
                    "utf-16le",
                    "utf-16be",
                    "utf-32",
                    "utf-32le",
                    "utf-32be",
            ):
                try:
                    text = content.decode(encoding)
                    break
                except Exception:
                    continue
            if text is None:
                text = content.decode("utf-8", "ignore")
        elif isinstance(content, str):
            text = content
        elif content is None:
            text = ""
        else:
            text = str(content)

        text = text.replace("\x00", "")
        stripped = text.lstrip(self._LEADING_HTML_TRIM_CHARS)
        if not stripped:
            return stripped

        while stripped:
            match = self._LEADING_XML_DECL_RE.match(stripped)
            if match is None:
                break
            stripped = stripped[match.end():].lstrip(self._LEADING_HTML_TRIM_CHARS)
        return stripped

    def _patch_inner_spider_html(self, spider_cls):
        original_html = getattr(spider_cls, "html", None)
        outer = self

        def _wrapped_html(instance, content):
            sanitized = outer._sanitize_html_content(content)
            if callable(original_html):
                try:
                    return original_html(instance, sanitized)
                except etree.XMLSyntaxError as exc:
                    if "encoding not supported" not in str(exc):
                        raise
                    # original_html 即 etree.HTML(str)，走 lxml 的 _parseUnicodeDoc 路径；
                    # 部分 Chaquopy/libxml2 构建上会对含编码声明的 unicode 串误报
                    # "encoding not supported"（如 "USC4 little endian"）。原来的兜底再次
                    # 用同样的 str 调 etree.HTML，必然重蹈覆辙。这里改用 utf-8 字节走
                    # _parseMemoryDocument 路径（libxml2 自带 BOM/meta charset 检测）重试。
                    print("[ATVP] html bytes-retry head=%r" % sanitized[:80], file=sys.stderr)
                    return HostSpider.html(instance, sanitized.encode("utf-8"))
            return HostSpider.html(instance, sanitized)

        spider_cls.html = _wrapped_html
        return spider_cls

    def _load_inner_spider_class(self, source_text):
        module = types.ModuleType("atvp_inner_spider")
        module.__file__ = "<atvp-inner>"
        if _INNER_IMPORT is not None:
            # 内部爬虫的 from base.spider import Spider 改拿兼容基类
            module.__dict__["__builtins__"] = dict(vars(builtins), __import__=_INNER_IMPORT)
        exec(compile(source_text, module.__file__, "exec"), module.__dict__)
        spider_cls = getattr(module, "Spider", None)
        if spider_cls is None:
            raise ValueError("Atvp inner source does not export Spider")
        return self._patch_inner_spider_html(spider_cls)

    def _load_filter_source(self, source):
        target = str(source or "").strip()
        if not target:
            raise ValueError("Atvp filter source is empty")
        if self._is_remote_source(target):
            rsp = self.fetch(target, timeout=10)
            body = str(rsp.text or "")
            if rsp.status_code != 200 or not body.strip():
                raise ValueError(f"Atvp filter remote source load failed: {target}")
            return body
        path = Path(target)
        if not path.is_file():
            raise ValueError(f"Atvp filter local source not found: {target}")
        return path.read_text(encoding="utf-8")

    def _load_filter_instance(self, source, index):
        source_text = self._load_filter_source(source)
        module = types.ModuleType(f"atvp_filter_{index}")
        module.__file__ = f"<atvp-filter-{index}>"
        exec(compile(source_text, module.__file__, "exec"), module.__dict__)
        filter_cls = getattr(module, "Filter", None) or getattr(module, "Decorator", None)
        if filter_cls is not None:
            return filter_cls()
        return _ModuleFilter(module)

    def _normalize_filter_stages(self, stages):
        if isinstance(stages, (list, tuple, set)):
            values = stages
        else:
            values = str(stages or "").split(",")
        result = []
        for value in values:
            stage = str(value or "").strip()
            if stage and stage not in result:
                result.append(stage)
        return result or ["detail"]

    def _filter_supports(self, filter_item, stage):
        stages = filter_item.get("stages") or []
        return "all" in stages or stage in stages

    def _filter_method(self, instance, stage):
        names = {
            "detail": ("detail", "detailContent"),
            "parse": ("parse",),
            "play": ("play",),
            "player": ("player", "playerContent"),
            "danmaku": ("danmaku",),
            "init": ("init",),
        }.get(stage, (stage,))
        for name in names:
            method = getattr(instance, name, None)
            if callable(method):
                return method
        return None

    def _invoke_filter_callable(self, func, *args):
        try:
            signature = inspect.signature(func)
        except (TypeError, ValueError):
            return func(*args)

        positional = [
            param
            for param in signature.parameters.values()
            if param.kind in (inspect.Parameter.POSITIONAL_ONLY, inspect.Parameter.POSITIONAL_OR_KEYWORD)
        ]
        has_varargs = any(param.kind == inspect.Parameter.VAR_POSITIONAL for param in signature.parameters.values())
        if has_varargs:
            return func(*args)
        return func(*args[:len(positional)])

    def _filter_label(self, filter_item):
        return str(filter_item.get("name") or filter_item.get("source") or "unknown")

    def _build_filter_context(self, stage, filter_item=None, context=None):
        payload = {
            "stage": stage,
            "api": self._backend_api,
            "token": self._vod_token,
            "local_proxy_config": self._localProxyConfig,
        }
        if filter_item is not None:
            payload["filter"] = {
                "name": filter_item.get("name"),
                "source": filter_item.get("source"),
                "stages": filter_item.get("stages"),
            }
        if isinstance(context, dict):
            payload.update(context)
        return payload

    def _init_filter(self, filter_item):
        method = self._filter_method(filter_item["instance"], "init")
        if method is None:
            return
        context = self._build_filter_context("init", filter_item)
        self._invoke_filter_callable(method, filter_item.get("data", ""), context)

    def _load_filters(self, payload):
        filters = payload.get("filters") if isinstance(payload, dict) else None
        if not isinstance(filters, list):
            return []

        result = []
        for index, entry in enumerate(filters, start=1):
            if not isinstance(entry, dict):
                continue
            source = str(entry.get("source") or "").strip()
            if not source:
                continue
            try:
                filter_item = {
                    "name": str(entry.get("name") or ""),
                    "source": source,
                    "stages": self._normalize_filter_stages(entry.get("stages")),
                    "data": entry.get("data", ""),
                    "error_strategy": str(entry.get("error_strategy") or entry.get("errorStrategy") or "skip").strip(),
                    "instance": self._load_filter_instance(source, index),
                }
                self._init_filter(filter_item)
                result.append(filter_item)
            except Exception as e:
                self.log(f"Atvp filter load failed: {source} {e}")
        return result

    def _run_filters(self, stage, result, context=None):
        output = result
        for filter_item in self._filters:
            if not self._filter_supports(filter_item, stage):
                continue
            method = self._filter_method(filter_item["instance"], stage)
            if method is None:
                continue
            try:
                value = self._invoke_filter_callable(
                    method,
                    output,
                    self._build_filter_context(stage, filter_item, context),
                )
                if value is not None:
                    output = value
            except Exception as e:
                self.log(f"Atvp filter {stage} failed: {self._filter_label(filter_item)} {e}")
                if filter_item.get("error_strategy") == "strict":
                    raise
        return output

    def _check_link_key(self, value):
        text = str(value or "").strip()
        if text.startswith(self.PUSH_PREFIX):
            text = text[len(self.PUSH_PREFIX):].strip()
        return text

    def _is_checkable_share_url(self, value):
        text = self._check_link_key(value).lower()
        if text.startswith("magnet:") or text.startswith("ed2k:"):
            return True
        try:
            host = urlsplit(text).hostname or ""
        except Exception:
            return False
        return any(fragment in host for fragment in self.CHECK_LINK_HOSTS)

    def _request_bad_links(self, candidates, source):
        items = []
        seen = set()
        for value in candidates:
            candidate = self._check_link_key(value)
            if candidate and candidate not in seen and self._is_checkable_share_url(candidate):
                seen.add(candidate)
                items.append({"url": candidate})
        if not items:
            self.log(f"Atvp link check skipped: source={source}, reason=no supported links")
            return set()
        if not self._backend_api:
            self.log(f"Atvp link check skipped: source={source}, reason=backend api is empty")
            return set()

        try:
            endpoint = self._build_backend_endpoint("check-links")
            self.log(
                f"Atvp link check request: source={source}, count={len(items)}, api={self._backend_api}"
            )
            response = self.post(
                endpoint,
                json={"items": items},
                timeout=15,
            )
            if getattr(response, "status_code", 0) != 200:
                self.log(
                    f"Atvp link check failed: source={source}, status={getattr(response, 'status_code', 0)}"
                )
                return set()
            try:
                response_payload = response.json()
            except Exception:
                response_payload = json.loads(str(getattr(response, "text", "") or ""))
            bad = {
                self._check_link_key(entry.get("url"))
                for entry in response_payload.get("results", [])
                if isinstance(entry, dict) and entry.get("state") == "bad"
                and self._check_link_key(entry.get("url"))
            } if isinstance(response_payload, dict) else set()
            self.log(
                f"Atvp link check response: source={source}, count={len(items)}, bad={len(bad)}"
            )
            return bad
        except Exception as exc:
            self.log(f"Atvp link check failed: {exc}")
            return set()

    def _check_detail_links(self, result):
        """Remove only links explicitly reported as bad by the token check API."""
        if not isinstance(result, dict):
            return result

        candidates = []
        vod_list = result.get("list")
        if not isinstance(vod_list, list):
            return result
        for vod in vod_list:
            if not isinstance(vod, dict):
                continue
            for group in str(vod.get("vod_play_url") or "").split("$$$"):
                for episode in str(group or "").split("#"):
                    _, _, target = episode.partition("$")
                    candidate = self._check_link_key(target or episode)
                    candidates.append(candidate)
            groups = vod.get("group")
            if isinstance(groups, list):
                for folder in groups:
                    if not isinstance(folder, dict) or not isinstance(folder.get("media"), list):
                        continue
                    for media in folder["media"]:
                        candidate = self._check_link_key(media.get("url") if isinstance(media, dict) else "")
                        candidates.append(candidate)
        bad = self._request_bad_links(candidates, "detail")
        if not bad:
            return result

        payload = dict(result)
        filtered_vods = []
        for original_vod in vod_list:
            if not isinstance(original_vod, dict):
                filtered_vods.append(original_vod)
                continue
            vod = dict(original_vod)
            from_groups = str(vod.get("vod_play_from") or "").split("$$$")
            url_groups = str(vod.get("vod_play_url") or "").split("$$$")
            kept_urls, kept_from = [], []
            for index, url_group in enumerate(url_groups):
                episodes = []
                for episode in str(url_group or "").split("#"):
                    _, _, target = episode.partition("$")
                    if self._check_link_key(target or episode) not in bad:
                        episodes.append(episode)
                if episodes:
                    kept_urls.append("#".join(episodes))
                    kept_from.append(from_groups[index] if index < len(from_groups) else "")
            if "vod_play_url" in vod:
                vod["vod_play_url"] = "$$$".join(kept_urls)
                if "vod_play_from" in vod:
                    vod["vod_play_from"] = "$$$".join(kept_from)
            groups = vod.get("group")
            if isinstance(groups, list):
                kept_groups = []
                for folder in groups:
                    if not isinstance(folder, dict) or not isinstance(folder.get("media"), list):
                        kept_groups.append(folder)
                        continue
                    updated = dict(folder)
                    updated["media"] = [
                        media for media in folder["media"]
                        if not isinstance(media, dict)
                        or self._check_link_key(media.get("url")) not in bad
                    ]
                    if updated["media"]:
                        kept_groups.append(updated)
                vod["group"] = kept_groups
            filtered_vods.append(vod)
        payload["list"] = filtered_vods
        return payload

    def _check_search_links(self, result):
        if not isinstance(result, dict) or not isinstance(result.get("list"), list):
            return result

        candidates_by_item = []
        for item in result["list"]:
            candidates = []
            if isinstance(item, dict):
                for field in ("vod_id", "url", "share_url"):
                    if item.get(field):
                        candidates.append(item[field])
            candidates_by_item.append(candidates)

        bad = self._request_bad_links(
            (candidate for candidates in candidates_by_item for candidate in candidates),
            "search",
        )
        if not bad:
            return result

        payload = dict(result)
        payload["list"] = [
            item for item, candidates in zip(result["list"], candidates_by_item)
            if not any(self._check_link_key(candidate) in bad for candidate in candidates)
        ]
        return payload

    def _require_inner(self):
        if self._inner is None:
            raise RuntimeError("Atvp spider is not initialized")
        return self._inner

    def _decode_parse(self, vod_id):
        value = str(vod_id or "").strip()
        if value.startswith(self.PUSH_PREFIX):
            value = value[len(self.PUSH_PREFIX):].strip()
        if (value.startswith("http://") or value.startswith("https://")
                or value.startswith("magnet:") or value.startswith("ed2k:")):
            return value
        return None

    def _resolve_deferred_share_url(self, source_id, share_url):
        original = str(share_url or "").strip()
        context = self._lookup_play_context(source_id)
        play_id = str(context.get("play_id") or "").strip()
        if not play_id.startswith(self.PUSH_PREFIX):
            return original

        player = getattr(self._require_inner(), "playerContent", None)
        if not callable(player):
            return original
        try:
            result = player(str(context.get("play_from") or ""), play_id, [])
        except Exception as exc:
            self.log(f"Atvp deferred share resolve failed: {exc}")
            return original

        if isinstance(result, str):
            try:
                result = json.loads(result)
            except Exception:
                return original
        if not isinstance(result, dict):
            return original

        resolved = str(result.get("url") or "").strip()
        if resolved.startswith(self.PUSH_PREFIX):
            resolved = resolved[len(self.PUSH_PREFIX):].strip()
        return self._decode_parse(resolved) or original

    def _encode_category_id(self, vod_id):
        return self.DETAIL_PREFIX + vod_id

    def _encode_group_id(self, source_id, group_index):
        payload = json.dumps(
            {"id": str(source_id or ""), "group": int(group_index)},
            ensure_ascii=False,
            separators=(",", ":"),
        ).encode("utf-8")
        encoded = base64.urlsafe_b64encode(payload).decode("ascii").rstrip("=")
        return self.GROUP_PREFIX + encoded

    def _decode_group_id(self, category_id):
        value = str(category_id or "").strip()
        if not value.startswith(self.GROUP_PREFIX):
            return None
        try:
            encoded = value[len(self.GROUP_PREFIX):]
            encoded += "=" * (-len(encoded) % 4)
            payload = json.loads(base64.urlsafe_b64decode(
                encoded.encode("ascii")
            ).decode("utf-8"))
            source_id = str(payload.get("id") or "")
            group_index = int(payload.get("group"))
        except (AttributeError, TypeError, ValueError, json.JSONDecodeError):
            return None
        if not source_id or group_index < 0:
            return None
        return source_id, group_index

    def _encode_resume_id(self, context):
        payload = {
            "id": str(context.get("id") or ""),
            "playlist": int(context.get("playlist") or 0),
        }
        for key in ("group", "source", "subgroup"):
            value = context.get(key)
            if value is not None:
                payload[key] = int(value)
        name = str(context.get("subgroupName") or "").strip()
        if name:
            payload["subgroupName"] = name
        encoded = base64.urlsafe_b64encode(
            json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        ).decode("ascii").rstrip("=")
        return self.RESUME_PREFIX + encoded

    def _decode_resume_id(self, vod_id):
        value = str(vod_id or "").strip()
        if not value.startswith(self.RESUME_PREFIX):
            return None
        try:
            encoded = value[len(self.RESUME_PREFIX):]
            encoded += "=" * (-len(encoded) % 4)
            payload = json.loads(base64.urlsafe_b64decode(
                encoded.encode("ascii")
            ).decode("utf-8"))
            source_id = str(payload.get("id") or "")
            playlist_index = int(payload.get("playlist"))
        except (AttributeError, TypeError, ValueError, json.JSONDecodeError):
            return None
        if not source_id or playlist_index < 0:
            return None
        context = {"id": source_id, "playlist": playlist_index}
        # 跨端同步坐标(atv-player 多级导航);旧格式 resume id 没有这些键。
        for key in ("group", "source", "subgroup"):
            value = payload.get(key)
            if value is None:
                continue
            try:
                context[key] = int(value)
            except (TypeError, ValueError):
                continue
        name = str(payload.get("subgroupName") or "").strip()
        if name:
            context["subgroupName"] = name
        return context

    def _resume_entries(self, vod):
        """按分组返回网盘资源链接:[[group0 的 media url...], [group1 的...]]。

        无有效资源的分组不产生条目,与 atv-player 侧过滤空分组后的坐标一致。
        """
        entries = []
        groups = vod.get("group") if isinstance(vod, dict) else None
        if isinstance(groups, list):
            for group in groups:
                if not isinstance(group, dict) or not isinstance(group.get("media"), list):
                    continue
                media_urls = []
                for media in group["media"]:
                    if not isinstance(media, dict):
                        continue
                    target = str(media.get("url") or "").strip()
                    if target:
                        media_urls.append(target)
                if media_urls:
                    entries.append(media_urls)
            if entries:
                return entries

        for url_group in str(vod.get("vod_play_url") or "").split("$$$"):
            selected = ""
            for episode in str(url_group or "").split("#"):
                label, separator, target = str(episode or "").partition("$")
                candidate = str(target if separator else label).strip()
                if candidate:
                    selected = candidate
                    break
            if selected:
                entries.append([selected])
        return entries

    def _select_resume_target(self, vod, context):
        """优先用跨端坐标 (group, source) 定位网盘资源;旧格式/坐标越界退回平铺 playlist。"""
        entries = self._resume_entries(vod)
        group_index = context.get("group")
        source_index = context.get("source")
        if group_index is not None and 0 <= group_index < len(entries):
            media_urls = entries[group_index]
            if source_index is None:
                source_index = 0
            if 0 <= source_index < len(media_urls):
                return media_urls[source_index]
        targets = [target for media_urls in entries for target in media_urls]
        playlist_index = int(context.get("playlist") or 0)
        if playlist_index >= len(targets):
            raise ValueError(f"Atvp resume source not found: {context.get('id')}")
        return targets[playlist_index]

    def _remember_resume_contexts(self, vod):
        if not isinstance(vod, dict):
            return
        source_id = str(vod.get("vod_id") or "").strip()
        decoded = self._decode_resume_id(source_id)
        if decoded is not None:
            source_id = decoded["id"]
        if not source_id:
            return
        flat_index = 0
        for group_index, media_urls in enumerate(self._resume_entries(vod)):
            for source_index, target in enumerate(media_urls):
                value = str(target or "").strip()
                if value.startswith(self.PUSH_PREFIX):
                    value = value[len(self.PUSH_PREFIX):].strip()
                share_url = self._decode_parse(value)
                if share_url is not None:
                    self._resume_context_cache[share_url] = {
                        "id": source_id,
                        "playlist": flat_index,
                        "group": group_index,
                        "source": source_index,
                    }
                flat_index += 1

    def _apply_resume_context(self, result, context):
        vod_list = result.get("list") if isinstance(result, dict) else None
        if not isinstance(vod_list, list):
            return result
        payload = dict(result)
        encoded_id = self._encode_resume_id(context)
        payload["list"] = [
            dict(vod, vod_id=encoded_id) if isinstance(vod, dict) else vod
            for vod in vod_list
        ]
        return payload

    def _reorder_resume_lines(self, parsed_result, context):
        """跨端续播时把记录中的子目录线路排到第一位。

        宿主(FongMi)按 vodFlag 匹配线路,匹配不上就回退第一条线路;
        服务端线路名经公共前后缀裁剪(如 "S02【2019】"→"2【2019"),与记录里的
        真实目录名常常对不上,不调序就会回落到第一个子目录。
        """
        if not isinstance(parsed_result, dict):
            return parsed_result
        vod_list = parsed_result.get("list")
        if not isinstance(vod_list, list):
            return parsed_result
        subgroup_index = context.get("subgroup")
        subgroup_name = str(context.get("subgroupName") or "").strip()
        if subgroup_index is None and not subgroup_name:
            return parsed_result
        payload = dict(parsed_result)
        payload["list"] = [
            self._reorder_vod_lines(vod, subgroup_index, subgroup_name)
            if isinstance(vod, dict) else vod
            for vod in vod_list
        ]
        return payload

    def _reorder_vod_lines(self, vod, subgroup_index, subgroup_name):
        from_groups = str(vod.get("vod_play_from") or "").split("$$$")
        url_groups = str(vod.get("vod_play_url") or "").split("$$$")
        if len(from_groups) != len(url_groups) or len(from_groups) < 2:
            return vod
        target = None
        if subgroup_index is not None and 0 <= int(subgroup_index) < len(from_groups):
            target = int(subgroup_index)
        else:
            for index, flag in enumerate(from_groups):
                if str(flag or "").strip() and str(flag or "").strip() == subgroup_name:
                    target = index
                    break
        if target is None or target == 0:
            return vod
        order = [target] + [index for index in range(len(from_groups)) if index != target]
        updated = dict(vod)
        updated["vod_play_from"] = "$$$".join(from_groups[index] for index in order)
        updated["vod_play_url"] = "$$$".join(url_groups[index] for index in order)
        return updated

    def _parse(self, share_url, resume_context=None):
        api = self._build_backend_endpoint("parse")
        share_url = str(share_url or "").strip()
        cached_vod = self._detail_result_cache.get(share_url)
        title = str(cached_vod.get("vod_name") or "").strip() if isinstance(cached_vod, dict) else ""
        request = {"url": share_url}
        if title:
            request["title"] = title
        keyword = self._search_keyword_cache.get(share_url, "")
        if keyword:
            request["keyword"] = keyword
        rsp = self.post(api, json=request, params={"ac": "play"}, timeout=10)
        if rsp.status_code != 200:
            return self.PUSH_PREFIX + share_url
        body = str(rsp.text or "")
        if rsp.status_code != 200 or not body.strip():
            raise ValueError(f"Atvp parse failed: {share_url}")
        parsed_result = json.loads(body)
        parsed_result = self._merge_cached_detail_result(share_url, parsed_result)
        parsed_result = self._run_filters("parse", parsed_result, {"share_url": share_url})
        parsed_result = self._run_filters("detail", parsed_result, {"share_url": share_url, "source": "parse"})
        parsed_result = self._check_detail_links(parsed_result)
        context = resume_context or self._resume_context_cache.get(share_url)
        if context is not None:
            parsed_result = self._reorder_resume_lines(parsed_result, context)
            parsed_result = self._apply_resume_context(parsed_result, context)
        if isinstance(parsed_result, dict):
            parsed_result = dict(parsed_result)
            parsed_result["_atvp_backend_parse"] = True
        self._cache_detail_result(parsed_result, keyword)
        self._cache_play_context(parsed_result)
        return parsed_result

    def _remember_search_keyword(self, value, keyword):
        value = str(value or "").strip()
        keyword = str(keyword or "").strip()
        if not value or not keyword:
            return
        self._search_keyword_cache[value] = keyword
        if value.startswith(self.DETAIL_PREFIX):
            self._search_keyword_cache[value[len(self.DETAIL_PREFIX):]] = keyword
        decoded = unquote(value)
        if decoded != value:
            self._search_keyword_cache[decoded] = keyword

    def _remember_result_keywords(self, result, keyword):
        vod_list = result.get("list") if isinstance(result, dict) else None
        if not isinstance(vod_list, list):
            return
        for vod in vod_list:
            if isinstance(vod, dict):
                self._remember_search_keyword(vod.get("vod_id"), keyword)

    def _cache_detail_result(self, detail_result, keyword=None):
        vod_list = detail_result.get("list") if isinstance(detail_result, dict) else None
        if not isinstance(vod_list, list) or len(vod_list) != 1:
            return

        vod = vod_list[0]
        if not isinstance(vod, dict):
            return

        def remember(target):
            target = str(target or "").strip()
            if target.startswith(self.PUSH_PREFIX):
                target = target[len(self.PUSH_PREFIX):].strip()
            share_url = self._decode_parse(target)
            if share_url is not None:
                self._detail_result_cache[share_url] = dict(vod)
                self._remember_search_keyword(share_url, keyword)

        for url_group in str(vod.get("vod_play_url") or "").split("$$$"):
            for episode in str(url_group or "").split("#"):
                _, _, target = episode.partition("$")
                remember(target or episode)

        for group in vod.get("group") or []:
            if not isinstance(group, dict):
                continue
            for media in group.get("media") or []:
                if isinstance(media, dict):
                    remember(media.get("url"))

    def _cache_play_context(self, detail_result):
        vod_list = detail_result.get("list") if isinstance(detail_result, dict) else None
        if not isinstance(vod_list, list):
            return

        total = 0
        for vod in vod_list:
            if not isinstance(vod, dict):
                continue
            self._remember_resume_contexts(vod)
            vod_name = str(vod.get("vod_name") or "").strip()
            from_groups = str(vod.get("vod_play_from") or "").split("$$$")
            url_groups = str(vod.get("vod_play_url") or "").split("$$$")
            cached_count = 0
            for group_index, url_group in enumerate(url_groups):
                play_from = from_groups[group_index] if group_index < len(from_groups) else ""
                for episode_index, episode in enumerate(str(url_group or "").split("#"), start=1):
                    label, _, target = str(episode or "").partition("$")
                    play_id = str(target or label or "").strip()
                    if not play_id:
                        continue
                    episode_name = str(label or "").strip()
                    context = {
                        "vod_name": vod_name,
                        "vod_pic": vod.get("vod_pic", ""),
                        "vod_year": vod.get("vod_year", ""),
                        "vod_remarks": vod.get("vod_remarks", ""),
                        "type_name": vod.get("type_name", ""),
                        "episode_name": episode_name,
                        "episode_index": episode_index,
                        "play_from": play_from,
                        "play_id": play_id,
                    }
                    self._remember_play_context(play_id, context)
                    cached_count += 1
            if cached_count:
                total += cached_count
                self.log(
                    "Atvp filter play context cached: "
                    f"vod_name={vod_name or '-'}, count={cached_count}"
                )
        if total:
            self.log(f"Atvp filter play context cache ready: total={total}")

    def _remember_play_context(self, play_id, context):
        value = str(play_id or "").strip()
        if not value:
            return
        self._play_context_cache[value] = dict(context)
        if value.startswith(self.PUSH_PREFIX):
            self._play_context_cache[value[len(self.PUSH_PREFIX):]] = dict(context)

    def _lookup_play_context(self, play_id):
        value = str(play_id or "").strip()
        if not value:
            return {}
        context = self._play_context_cache.get(value)
        if context is None and value.startswith(self.PUSH_PREFIX):
            context = self._play_context_cache.get(value[len(self.PUSH_PREFIX):])
        if context is None:
            if self._filters:
                self.log(f"Atvp filter play context missing: id={self._short_log_value(value)}")
            return {}
        return dict(context)

    def _short_log_value(self, value, limit=80):
        text = str(value or "")
        if len(text) <= limit:
            return text
        return text[:limit] + "..."

    def _build_player_context(self, flag=None, play_id=None, vip_flags=None):
        context = {
            "flag": flag,
            "id": play_id,
            "vipFlags": vip_flags,
        }
        play_context = self._lookup_play_context(play_id)
        if play_context:
            context.update(play_context)
            context["play"] = play_context
            self.log(
                "Atvp filter play context resolved: "
                f"vod_name={play_context.get('vod_name') or '-'}, "
                f"episode={play_context.get('episode_name') or '-'}, "
                f"play_from={play_context.get('play_from') or '-'}"
            )
        return context

    def _merge_cached_detail_vod(self, cached_vod, parsed_vod):
        merged = dict(parsed_vod)
        for key in (
                "vod_name",
                "vod_pic",
                "vod_year",
                "vod_director",
                "vod_actor",
                "vod_area",
                "vod_lang",
                "type_name",
                "vod_douban_score",
                "vod_content",
        ):
            value = cached_vod.get(key)
            if value not in (None, ""):
                merged[key] = value
        return merged

    def _merge_cached_detail_result(self, share_url, parsed_result):
        cached_vod = self._detail_result_cache.get(str(share_url or "").strip())
        vod_list = parsed_result.get("list") if isinstance(parsed_result, dict) else None
        if not isinstance(cached_vod, dict) or not isinstance(vod_list, list):
            return parsed_result

        payload = dict(parsed_result)
        payload["list"] = [
            self._merge_cached_detail_vod(cached_vod, vod)
            if isinstance(vod, dict) else vod
            for vod in vod_list
        ]
        return payload

    def _play(self, play_id):
        proxy_type = ""
        if getattr(self, "_t4PlayType", ""):
            proxy_type = self._t4PlayType
        elif self._localProxyConfig:
            proxy_type = "client-proxy"
        rsp = self.fetch(
            self._build_backend_endpoint("play"),
            params={"id": str(play_id or ""), "type": proxy_type},
            timeout=10,
        )
        body = str(rsp.text or "")
        if rsp.status_code != 200 or not body.strip():
            raise ValueError(f"Atvp play failed: {play_id}")
        # 播放结果的本地代理改写在 playerContent 出口统一做(与 Java 侧 PyProxy 行为对等)
        return self._run_filters("play", json.loads(body), self._build_player_context(play_id=play_id))

    def _resolve_local_proxy_base(self):
        # 探测同设备 spring.jar(全局 spider)里 VideoStreamProxy 的监听端口(5000 起找可用,可能漂移)。
        # 未运行(如播放器没加载 spring.jar)时返回 None,由调用方降级直连。失败结果短缓存,避免每次播放都全端口扫。
        if self._localProxyBase is not None:
            return self._localProxyBase or None
        for port in range(5000, 5010):
            base = f"http://127.0.0.1:{port}"
            try:
                rsp = self.fetch(base + "/status", timeout=1)
                if rsp.status_code == 200:
                    self._localProxyBase = base
                    self.log(f"Atvp local proxy detected at {base}")
                    return base
            except Exception:
                continue
        self._localProxyBase = ""
        return None

    def _apply_local_proxy(self, result, play_id):
        # 把播放结果交给 VideoStreamProxy 的 /player 接口改写:url/multiUrls 换成本地分片代理地址(多账号加速)。
        # 任何失败(未配置/无代理/非200/坏JSON)原样返回,降级语义与 Java 侧 proxyPlayerContent 一致;
        # parse!=0、天翼、未启用盘位等跳过逻辑由 /player 内部处理。
        if not isinstance(result, dict) or not self._localProxyConfig:
            return result
        if not str(result.get("url") or "").startswith(("http://", "https://")):
            return result
        base = self._resolve_local_proxy_base()
        if not base:
            return result
        try:
            task_seed = str(play_id or "task").replace("/", "_")
            rsp = self.post(base + "/player", json={
                "playerContent": json.dumps(result, ensure_ascii=False),
                "taskSeed": task_seed,
                "localProxyConfig": self._localProxyConfig,
            }, timeout=10)
            if rsp.status_code != 200:
                return result
            proxied = rsp.json()
            return proxied if isinstance(proxied, dict) else result
        except Exception as e:
            self.log(f"Atvp local proxy rewrite failed: {e}")
            return result


    def _empty_category_result(self):
        return {
            "list": [],
            "page": 1,
            "pagecount": 1,
            "limit": 0,
            "total": 0,
        }

    def _category_result(self, items):
        return {
            "list": items,
            "page": 1,
            "pagecount": 1,
            "limit": len(items),
            "total": len(items),
        }

    def _load_category_detail_vod(self, source_id):
        detail_result = self._require_inner().detailContent([source_id])
        detail_result = self._run_filters("detail", detail_result, {"ids": [source_id], "source": "category"})
        detail_result = self._check_detail_links(detail_result)
        keyword = self._search_keyword_cache.get(str(source_id or "").strip(), "")
        self._cache_detail_result(detail_result, keyword)
        self._cache_play_context(detail_result)
        vod_list = detail_result.get("list") if isinstance(detail_result, dict) else None
        if not isinstance(vod_list, list) or len(vod_list) != 1:
            return None

        vod = vod_list[0]
        if not isinstance(vod, dict):
            return None
        return vod

    def _group_folder_items(self, source_id, vod):
        groups = vod.get("group")
        if not isinstance(groups, list):
            return []

        items = []
        for group_index, group in enumerate(groups):
            if not isinstance(group, dict):
                continue
            media = group.get("media")
            if not isinstance(media, list) or not media:
                continue
            resource_count = sum(
                1 for item in media
                if isinstance(item, dict) and str(item.get("url") or "").strip()
            )
            if not resource_count:
                continue
            group_name = str(group.get("name") or "资源").strip() or "资源"
            items.append({
                "vod_id": self._encode_group_id(source_id, group_index),
                "vod_name": f"{group_name} ({resource_count})",
                "vod_pic": vod.get("vod_pic", ""),
                "vod_remarks": vod.get("vod_remarks", ""),
                "vod_tag": "folder",
            })
        return items

    def _split_group_to_vods(self, source_id, group_index):
        vod = self._load_category_detail_vod(source_id)
        if vod is None:
            return self._empty_category_result()

        groups = vod.get("group")
        if not isinstance(groups, list) or group_index >= len(groups):
            return self._empty_category_result()
        group = groups[group_index]
        if not isinstance(group, dict) or not isinstance(group.get("media"), list):
            return self._empty_category_result()

        items = []
        for media in group["media"]:
            if not isinstance(media, dict):
                continue
            target = str(media.get("url") or "").strip()
            if not target:
                continue
            if target.startswith(self.PUSH_PREFIX):
                target = target[len(self.PUSH_PREFIX):]
            items.append({
                "vod_id": target,
                "vod_name": str(media.get("name") or group.get("name") or "资源").strip() or "资源",
                "vod_pic": vod.get("vod_pic", ""),
                "vod_remarks": vod.get("vod_remarks", ""),
                "vod_tag": "file",
            })
        return self._category_result(items)

    def _split_detail_to_vods(self, source_id):
        vod = self._load_category_detail_vod(source_id)
        if vod is None:
            return self._empty_category_result()

        group_items = self._group_folder_items(source_id, vod)
        if group_items:
            return self._category_result(group_items)

        play_from_value = str(vod.get("vod_play_from") or "")
        play_url_value = str(vod.get("vod_play_url") or "")
        if not play_from_value or not play_url_value:
            return self._empty_category_result()

        from_groups = play_from_value.split("$$$")
        url_groups = play_url_value.split("$$$")
        if len(from_groups) != len(url_groups):
            return self._empty_category_result()

        items = []
        for index, (from_group, url_group) in enumerate(zip(from_groups, url_groups), start=1):
            label, _, target = str(url_group or "").partition("$")
            if target.startswith(self.PUSH_PREFIX):
                target = target[len(self.PUSH_PREFIX):]
            line_name = from_group or label
            item = {
                "vod_id": target,
                "vod_name": line_name,
                "vod_pic": vod.get("vod_pic", ""),
                "vod_remarks": vod.get("vod_remarks", ""),
                "vod_tag": "file",
            }
            items.append(item)
        return self._category_result(items)

    def _normalize_category_content(self, result):
        if not isinstance(result, dict):
            return result
        vod_list = result.get("list")
        if not isinstance(vod_list, list):
            return result

        normalized = []
        for vod in vod_list:
            if not isinstance(vod, dict):
                normalized.append(vod)
                continue
            item = dict(vod)
            tag = item.get("vod_tag", "")
            if tag != "folder":
                item["vod_id"] = self._encode_category_id(item.get("vod_id", ""))
                item["vod_tag"] = "folder"
            normalized.append(item)

        payload = dict(result)
        payload["list"] = normalized
        return payload

    def homeContent(self, filter):
        result = self._require_inner().homeContent(filter)
        if not self._category_mode_enabled():
            return result
        return self._normalize_category_content(result)

    def homeVideoContent(self):
        result = self._require_inner().homeVideoContent()
        if not self._category_mode_enabled():
            return result
        return self._normalize_category_content(result)

    def categoryContent(self, tid, pg, filter, extend):
        print('categoryContent', tid, pg, filter, extend)
        if not self._category_mode_enabled():
            return self._require_inner().categoryContent(tid, pg, filter, extend)
        group_target = self._decode_group_id(tid)
        if group_target is not None:
            return self._split_group_to_vods(*group_target)
        if tid.startswith(self.DETAIL_PREFIX):
            tid = tid[len(self.DETAIL_PREFIX):]
            return self._split_detail_to_vods(tid)
        result = self._require_inner().categoryContent(tid, pg, filter, extend)
        self._remember_result_keywords(result, self._search_keyword_cache.get(str(tid or "").strip(), ""))
        return self._normalize_category_content(result)

    def detailContent(self, ids):
        print('detailContent', ids)
        if isinstance(ids, (list, tuple)) and len(ids) == 1:
            raw_id = str(ids[0] or "").strip()
            resume_context = self._decode_resume_id(raw_id)
            if resume_context is not None:
                direct_share_url = self._decode_parse(resume_context["id"])
                if direct_share_url is not None:
                    return self._parse(direct_share_url, resume_context)
                vod = self._load_category_detail_vod(resume_context["id"])
                if vod is None:
                    raise ValueError(f"Atvp resume detail not found: {resume_context['id']}")
                try:
                    share_url = self._decode_parse(self._select_resume_target(vod, resume_context))
                except ValueError:
                    share_url = None
                if share_url is None:
                    # 非网盘选集(如红果短剧的裸集 id/本地代理 URL)或坐标已失效:退回插件
                    # 原始详情,把记录线路排到首位,由宿主按集名/集号续播。此前直接抛错,
                    # 跨端同步(如 atv-player 推来)的这类记录在 FongMi 宿主里永远打不开。
                    return self._reorder_resume_lines({"list": [vod]}, resume_context)
                return self._parse(share_url, resume_context)
            share_url = self._decode_parse(raw_id)
            if share_url is not None:
                resolved_url = self._resolve_deferred_share_url(raw_id, share_url)
                if resolved_url != share_url and share_url in self._detail_result_cache:
                    self._detail_result_cache[resolved_url] = self._detail_result_cache[share_url]
                return self._parse(resolved_url)
        result = self._require_inner().detailContent(ids)
        keyword = self._search_keyword_cache.get(str(ids[0] if ids else "").strip(), "")
        result = self._run_filters("detail", result, {"ids": ids})
        result = self._check_detail_links(result)
        self._cache_detail_result(result, keyword)
        self._cache_play_context(result)
        return result

    def searchContent(self, key, quick, pg="1"):
        print('searchContent', key, quick, pg)
        result = self._require_inner().searchContent(key, quick, int(pg))
        self._remember_result_keywords(result, key)
        result = self._check_search_links(result)
        if not self._category_mode_enabled():
            return result
        return self._normalize_category_content(result)

    def _is_qqmusic_qrc_xml(self, text):
        value = str(text or "").strip()
        return value.startswith("<?xml") and "<QrcInfos" in value and "LyricContent=" in value

    def _qq_qrc_xml_to_apk_lrc(self, xml_text):
        value = str(xml_text or "").strip()
        if not value:
            return ""
        match = re.search(r'<Lyric_1\b[^>]*\bLyricContent="(.*?)"\s*/>', value, re.S)
        if match:
            raw = match.group(1)
        else:
            try:
                root = ElementTree.fromstring(value)
            except ElementTree.ParseError:
                return ""
            lyric_node = root.find(".//Lyric_1")
            if lyric_node is None:
                return ""
            raw = lyric_node.get("LyricContent", "")

        text = html.unescape(raw)
        text = text.replace("\r\n", "\n").replace("\r", "\n")

        lines = []
        for raw_line in text.split("\n"):
            line = raw_line.strip()
            if not line:
                continue
            if line.startswith(("[ti:", "[ar:", "[al:", "[by:", "[offset:")):
                continue
            if re.match(r"^\[\d+,\d+\].*\(\d+,\d+\)", line):
                lines.append(line)
        return "\n".join(lines)

    def _normalize_lyric_value(self, lyric_value):
        if isinstance(lyric_value, dict):
            text = str(lyric_value.get("text") or "")
            if self._is_qqmusic_qrc_xml(text):
                return self._qq_qrc_xml_to_apk_lrc(text) or text
            return text
        return str(lyric_value or "")

    def _normalize_player_content(self, result):
        if not isinstance(result, dict):
            return result

        payload = dict(result)

        lyric_value = payload.pop("lyric", None)
        if "lrc" not in payload and lyric_value is not None:
            payload["lrc"] = self._normalize_lyric_value(lyric_value)

        cover_value = payload.pop("cover", None)
        if "artwork" not in payload and cover_value is not None:
            payload["artwork"] = cover_value

        qualities_value = payload.pop("qualities", None)
        if qualities_value is not None:
            if isinstance(qualities_value, dict):
                qualities_value = [qualities_value]
            urls = []
            for entry in qualities_value:
                if not isinstance(entry, dict):
                    continue
                quality = str(entry.get("quality") or entry.get("label") or "")
                url = str(entry.get("url") or "")
                if not quality or not url:
                    continue
                urls.extend([quality, url])
            if urls:
                payload["url"] = urls

        return payload

    def playerContent(self, flag, id, vipFlags):
        print('playerContent', flag, id, vipFlags)
        vid = str(id)
        if vid.startswith("1@"):
            result = self._play(vid)
        else:
            result = self._require_inner().playerContent(flag, id, vipFlags)
            result = self._normalize_player_content(result)
        result = self._run_filters("player", result, self._build_player_context(flag, id, vipFlags))
        # 出口统一过本地分片代理(后端 1@ 线路与插件自身直链都覆盖,与 Java 侧 PyProxy 对等)
        return self._apply_local_proxy(result, vid)

    def liveContent(self, url):
        return self._require_inner().liveContent(url)

    def localProxy(self, param):
        return self._require_inner().localProxy(param)

    def proxy(self, params):
        # 新版宿主的本地代理入口(旧版叫 localProxy):内部爬虫仍是旧契约,转接并适配返回值
        return _adapt_proxy_result(self.localProxy(params))

    def isVideoFormat(self, url):
        # 新版宿主要求严格 bool(内部爬虫不覆写时旧基类返回 None)
        return bool(self._require_inner().isVideoFormat(url))

    def manualVideoCheck(self):
        return bool(self._require_inner().manualVideoCheck())

    def action(self, action):
        return self._require_inner().action(action)

    def getCache(self, key):
        return self._require_inner().getCache(key)

    def setCache(self, key, value):
        return self._require_inner().setCache(key, value)

    def delCache(self, key):
        return self._require_inner().delCache(key)

    def getProxyUrl(self, local=True):
        inner = self._require_inner()
        if hasattr(inner, "getProxyUrl"):
            return inner.getProxyUrl(local)
        return super().getProxyUrl(local)

    def getDependence(self):
        if self._inner is None:
            return []
        if hasattr(self._inner, "getDependence"):
            return self._inner.getDependence()
        return []

    def danmaku(self, *args):
        inner_danmaku = getattr(self._require_inner(), "danmaku", None)
        if args:
            # 新版宿主的直播弹幕流协议 danmaku(id, emit),与旧版无参的「是否支持弹幕」
            # 声明不是一回事:内部爬虫实现了新签名才转接,否则按宿主基类的口径拒绝
            if callable(inner_danmaku) and _positional_params(inner_danmaku) >= 2:
                return inner_danmaku(*args)
            raise NotImplementedError("Spider does not support live danmaku")
        enabled = False
        if callable(inner_danmaku) and _positional_params(inner_danmaku) in (0, 99):
            enabled = bool(inner_danmaku())
        context = self._build_filter_context("danmaku")
        for filter_item in self._filters:
            if not self._filter_supports(filter_item, "danmaku"):
                continue
            method = self._filter_method(filter_item["instance"], "danmaku")
            if method is None:
                enabled = True
                continue
            try:
                value = self._invoke_filter_callable(method, context)
                if value is not None:
                    enabled = enabled or bool(value)
            except Exception as e:
                self.log(f"Atvp filter danmaku failed: {self._filter_label(filter_item)} {e}")
                if filter_item.get("error_strategy") == "strict":
                    raise
        return enabled

    def getManagerActions(self):
        inner = self._require_inner()
        if hasattr(inner, "getManagerActions"):
            return inner.getManagerActions()
        return []

    def runManagerAction(self, action_id, context):
        inner = self._require_inner()
        if hasattr(inner, "runManagerAction"):
            return inner.runManagerAction(action_id, context)
        raise ValueError(f"unsupported action: {action_id}")

    def runPlayerAction(self, action_id, context):
        inner = self._require_inner()
        if hasattr(inner, "runPlayerAction"):
            return inner.runPlayerAction(action_id, context)
        return {"actions": []}

    def destroy(self):
        if self._inner is not None and hasattr(self._inner, "destroy"):
            return self._inner.destroy()
        return None
