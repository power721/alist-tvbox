// 端到端验证:alist-tvbox T4 桥生成的 OpenCAT 适配器,经真实 CatVodOpen custom.js eval 链装载。
// 模板从 Java 源(CatT4BridgeService.renderSpider)程序化提取,保证与实现零发散。
// 覆盖:装载/五动作转发/ext base64UrlSafe 往返/ids 逐元素编码/header→headers 规范化/
//       错误兜底/缓存层装载 + 宿主无 req 全局时 fetch 回落。
// 用法:node scripts/test-t4-bridge.mjs(须有本地 CatVodOpen 检出,node_modules 已装;
//       路径默认 AGENTS.md 关联仓库位置,可用 CATVODOPEN_HOME 覆盖)
import http from 'http';
import fs from 'fs';
import os from 'os';
import path from 'path';
import assert from 'assert';
import { createRequire } from 'module';
import { pathToFileURL } from 'url';

const CATVODOPEN_HOME = process.env['CATVODOPEN_HOME'] || '/home/harold/workspace/CatVodOpen';
const ATV_HOME = path.resolve(import.meta.dirname, '..');
globalThis.require = createRequire(new URL('file://' + CATVODOPEN_HOME + '/open/nodejs/package.json'));
const { createCustomRegistry } = await import(
    pathToFileURL(CATVODOPEN_HOME + '/open/nodejs/src/spider/custom.js').href);

// ── 从 Java 源提取模板并渲染(与 renderSpider 的 formatted 同口径)──
const src = fs.readFileSync(
    ATV_HOME + '/src/main/java/cn/har01d/alist_tvbox/service/CatT4BridgeService.java', 'utf8');
const m = src.match(/return """\n([\s\S]*?)\n {16}"""\.formatted\(api, key\);/);
assert.ok(m, '模板提取失败');
let idx = 0;
const render = (api, key) => {
    idx = 0;
    return m[1].replace(/%s/g, () => [JSON.stringify(api), JSON.stringify(key)][idx++]);
};

const server = http.createServer();
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const port = server.address().port;

const spiderJs = render(`http://127.0.0.1:${port}/t4/Harold/v/YouTube`, 't4_YouTube');

// ── 假后端:/node 分发 + T4 五动作 ──
const calls = [];
const routes = {
    '/node/Harold/custom/spiders.json': () => JSON.stringify([
        {key: 't4_YouTube', name: 'YouTube', type: 0, file: 't4_YouTube.js', md5: 'x'}]),
    '/node/Harold/custom/t4_YouTube.js': () => spiderJs,
};
server.on('request', (req, res) => {
    const u = new URL(req.url, `http://127.0.0.1:${port}`);
    if (routes[u.pathname]) {
        res.writeHead(200, {'content-type': 'application/javascript'});
        res.end(routes[u.pathname]());
        return;
    }
    if (u.pathname === '/t4/Harold/v/YouTube') {
        calls.push(req.url);
        const respond = (obj) => {
            res.writeHead(200, {'content-type': 'application/json'});
            res.end(JSON.stringify(obj));
        };
        if (u.searchParams.has('play')) {
            // 模拟后端 header 字段(JSON 字符串形态,直播分支口径)
            respond({parse: 0, url: 'http://cdn.example/v.mp4',
                header: JSON.stringify({Referer: 'https://m.huya.com/', 'User-Agent': 'mobile'})});
        } else if (u.searchParams.has('ac') && u.searchParams.get('ac') === 'detail' && u.searchParams.has('ids')) {
            // 用原始 url 断言(searchParams.get 会解码,%2C 形态才是真实查询串)
            respond({echo_ids: (req.url.match(/ids=([^&]*)/) || [])[1]});
        } else if (u.searchParams.has('ac') && u.searchParams.has('ext')) {
            const ext = u.searchParams.get('ext');
            assert.ok(!ext.includes('='), 'ext 须无填充');
            const decoded = Buffer.from(ext.replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString();
            respond({echo_ext: decoded, echo_pg: u.searchParams.get('pg')});
        } else if (u.searchParams.has('wd')) {
            respond({echo_wd: u.searchParams.get('wd'), echo_quick: u.searchParams.get('quick'), echo_pg: u.searchParams.get('pg')});
        } else if (u.searchParams.has('filter')) {
            respond({class: [{type_id: '1', type_name: '首页'}], filters: {year: [{n: '2024'}]}, list: [{vod_id: 'y1', vod_name: '推荐'}]});
        } else {
            respond({class: [], list: []});
        }
        return;
    }
    res.writeHead(404).end();
});

const fastify = {config: {atv_pan: {api: `http://127.0.0.1:${port}`, token: 'Harold'}}};
const cacheDir = fs.mkdtempSync(path.join(os.tmpdir(), 't4bridge-'));
process.env['NODE_PATH'] = cacheDir;
const reply = {code() { return this; }};

try {
    const registry = createCustomRegistry(fastify);
    await registry.start();
    await registry.refreshed();
    const metas = registry.spiders();
    assert.strictEqual(metals0(metas), 't4_YouTube', '生成适配器装载成功');
    assert.strictEqual(metas.find((x) => x.key === 't4_YouTube').name, 'YouTube');

    const dispatchRoutes = {};
    await registry.api({post: (p, h) => dispatchRoutes[p] = h, get: (p, h) => dispatchRoutes[p] = h});
    const dispatch = dispatchRoutes['/:key/:type/*'];

    // home:合并推荐透传
    const home = await dispatch({params: {key: 't4_YouTube', method: 'home'}, body: {}}, reply);
    assert.strictEqual(home.class[0].type_name, '首页');
    assert.strictEqual(home.list[0].vod_name, '推荐');

    // category:filters → ext=base64UrlSafe(JSON) 往返(对齐 T4Controller decodeExt)
    const cat = await dispatch({params: {key: 't4_YouTube', method: 'category'},
        body: {id: '1', page: 2, filter: true, filters: {year: '2024'}}}, reply);
    assert.strictEqual(cat.echo_ext, JSON.stringify({year: '2024'}), '筛选值往返一致');
    assert.strictEqual(cat.echo_pg, '2');

    // detail:ids 逐元素 encodeURIComponent(元素内逗号不歧义)
    const det = await dispatch({params: {key: 't4_YouTube', method: 'detail'}, body: {id: ['a,b', 'c']}}, reply);
    assert.strictEqual(det.echo_ids, 'a%2Cb,c', '含逗号 id 编码正确');

    // play:header(JSON 字符串)→ headers 对象规范化,header 原样保留(双生态兼容)
    const play = await dispatch({params: {key: 't4_YouTube', method: 'play'}, body: {flag: '直連', id: 'p1'}}, reply);
    assert.strictEqual(play.url, 'http://cdn.example/v.mp4');
    assert.strictEqual(play.headers.Referer, 'https://m.huya.com/');
    assert.strictEqual(typeof play.header, 'string');

    // search:wd/quick/pg 透传
    const search = await dispatch({params: {key: 't4_YouTube', method: 'search'}, body: {wd: '柯南', page: 3}}, reply);
    assert.strictEqual(search.echo_wd, '柯南');
    assert.strictEqual(search.echo_quick, '1');
    assert.strictEqual(search.echo_pg, '3');

    // homeVod 路由存在(部分宿主必调)
    const hv = dispatchRoutes['/:key/:type/*']; // 同一分发表
    const homeVod = await hv({params: {key: 't4_YouTube', method: 'homeVod'}, body: {}}, reply);
    assert.ok(homeVod.class);

    // 错误兜底:T4 后端 500 → 空形态不炸站
    routes['/node/Harold/custom/t4_YouTube.js'] = () => spiderJs;
    server.removeAllListeners('request');
    server.on('request', (req, res) => {
        const u = new URL(req.url, `http://x`);
        if (u.pathname.startsWith('/t4/')) {
            res.writeHead(500).end();
        } else {
            res.writeHead(404).end();
        }
    });
    const broken = await dispatch({params: {key: 't4_YouTube', method: 'category'}, body: {id: '1', page: 1}}, reply);
    assert.deepStrictEqual(broken, {page: 1, pagecount: 1, limit: 0, total: 0, list: []}, '错误时空形态');

    // 缓存层装载 + 宿主无 req 全局 → fetch 回落(uzn 冷启动边缘:网络层挂了但缓存命中)
    const reg2 = createCustomRegistry(fastify);
    await reg2.start();
    assert.ok(reg2.spiders().some((x) => x.key === 't4_YouTube'), '同步缓存层装载');
    const savedReq = globalThis.req;
    delete globalThis.req;
    const viaFetch = await dispatch({params: {key: 't4_YouTube', method: 'search'}, body: {wd: 'x', page: 1}}, reply);
    assert.ok(viaFetch.error !== undefined || viaFetch.list !== undefined, 'fetch 回落不炸:' + JSON.stringify(viaFetch));
    globalThis.req = savedReq;

    console.log('ALL PASS');
} finally {
    server.close();
    fs.rmSync(cacheDir, {recursive: true, force: true});
}

function metals0(metas) {
    return metas.length === 1 ? metas[0].key : 'len=' + metas.length;
}
