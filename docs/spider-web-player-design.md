# 网页播放 Python 爬虫插件——一期实施方案

日期:2026-11-29
状态:方案定稿,待实施
关联:[t4-server-mode.md](t4-server-mode.md)(T4 契约)、调查定论见记忆 web-play-py-spider-assessment

## 1. 目标与非目标

**目标**:网页端(web-ui)浏览并播放 Python 爬虫插件源(订阅源管理里的插件源)——
源选择 → 分类/搜索 → 影片列表 → 详情(线路+选集)→ 网页内播放。

**非目标(一期不做)**:

- 播放进度记忆/续播(「网页播放」白名单打通 → 二期)
- 服务端 m3u8 改写代理(直链 m3u8 的 CDN CORS 兜底 → 二期)
- 分类筛选面板(home filters 控件 → 二期,一期仅分类条)
- 弹幕(`hgdanmaku://` 等)、外挂字幕消费、DASH/data: 形态(→ 二期)
- `parse=1/jx=1` 嗅探条目的服务端代解析(→ 二期接 /parse)
- LiveView 重构复用(直播调优参数与点播完全不同,一期不动直播,避免回归)

## 2. 方案基座:网页 = T4 客户端

后端**零核心改动**。Python 插件已由 `PluginWorkerService`(python3 子进程 + t4worker.py
行协议)在服务端执行,五动作经 `/t4/{token}/v/{site}` 对外暴露
([T4Controller.java:178](../src/main/java/cn/har01d/alist_tvbox/web/T4Controller.java)),
插件源播放链路的浏览器适配(CENC 解密桥 `/t4cenc/.../cenc/`、loopback 反代桥
`/t4cenc/.../lp/{port}/`、屏障盘强制 `/p` 且 Cookie 不下发)全部现成。

**网页端消费的接口(全部现成)**:

| 动作 | 请求 | 说明 |
|---|---|---|
| home | `GET /t4/{pathToken}/v/{site}` | 响应 `class[]`(分类)+ `list`(推荐位) |
| 分类 | `GET /t4/{token}/v/{site}?ac=detail&t={tid}&pg={页}` | `ext` 筛选一期不传 |
| 搜索 | `GET /t4/{token}/v/{site}?wd={词}&pg={页}` | `pg>1` 才带(契约同 FongMi) |
| 详情 | `GET /t4/{token}/v/{site}?ac=detail&ids={vod_id}` | `vod_play_from`/`vod_play_url` 按 `$$$` 分线路、`#` 分集、`集名$id` |
| 播放 | `GET /t4/{token}/v/{site}?play={id}&flag={线路名}` | 响应见 §5 分发规则 |

pathToken = `store.token`(管理网页登录后经 `GET /api/token` 取得的 vod token,USER 为
`u-{username}` 形态),走旧 vod token 形态五动作(`WebSecurityConfiguration` 对 `/t4/**`
permitAll,控制器内 `checkToken` 校验)。**例外**:`t4_standalone_only` 开启的实例旧形态
404——此时仅 admin 可用(其网页可读 t4_token,见 ConfigView T4 卡片),USER 显示不可用
提示,不做绕行(该开关的语义就是「token 发给谁谁能用」,网页不得自行扩大)。

**唯一后端新增**:可浏览源清单端点(§3.1)。原因:`/api/subscription-sources` 命中
`/api/**` 的 ADMIN|CLIENT 规则([WebSecurityConfiguration.java:106](../src/main/java/cn/har01d/alist_tvbox/config/WebSecurityConfiguration.java)),
USER 拿不到;而「播放」页对 USER 开放,爬虫源浏览理应同级。
可见性安全论证:插件源本就经 T3/T4 配置下发给持有 token 的 USER 客户端,网页清单不比
客户端配置多泄露任何信息。

## 3. 后端改动(最小,约 60 行 + 单测)

### 3.1 新端点 `GET /api/spider-sources`

放 [SubscriptionSourceController.java](../src/main/java/cn/har01d/alist_tvbox/web/SubscriptionSourceController.java)
(数据与 `ManagedSource` 同源):

```java
@GetMapping("/spider-sources")   // 实际路径 /api/subscription-sources/spider-sources?
```

**路由决定**:不挂在 `/api/subscription-sources` 下(会被 `/api/**` ADMIN|CLIENT 规则吞掉,
白名单要写通配),而是新 `@RequestMapping("/api/spider-sources")` 的独立 controller 方法,
白名单精确匹配单端点,零误伤面。

响应(嵌套 record,与 `SubscriptionSourceService.ManagedSource` 同文件同风格先例):

```json
{
  "t4Enabled": true,
  "runtimeAvailable": true,
  "sites": [
    {"key": "wogg", "name": "玩偶", "sortOrder": 1},
    {"key": "plugin-3", "name": "某某源", "sortOrder": 2}
  ]
}
```

实现要点:

- `SubscriptionSourceService.findBrowsableSpiderSites()`:`findAll()` 过滤
  `pluginId != null && enabled && t4Visible`,映射 `ManagedSource.key/name/sortOrder`
  ——与 `applyT4` 的插件站点集合同口径(禁用/T4 关关的源列出来也 404,不如不列)。
- `t4Enabled` = `appProperties.isT4Enabled()`;`runtimeAvailable` =
  `pluginWorkerService.isAvailable()`(python3/依赖缺失时前端给「服务器无 Python 运行时」
  提示,而非逐源 404 猜谜)。
- `key` 即五动作 site 段(无 `csp_` 前缀口径,`T4Controller.vod` 自行补前缀查插件)。

### 3.2 安全白名单

[WebSecurityConfiguration.java](../src/main/java/cn/har01d/alist_tvbox/config/WebSecurityConfiguration.java)
authenticated() 组(`:63-73` 一带)追加:

```java
.requestMatchers(HttpMethod.GET, "/api/spider-sources").authenticated()
```

USER/ADMIN 均可读,内容仅 key/name/sortOrder,无 extend/url/lastError 等管理字段。

### 3.3 native image 注意

响应 record 嵌套在 service 内(先例 `ManagedSource`,native 序列化已验证过该形态);
**JVM jar 是主部署目标**,不受影响。若要在 native 路径保险,实施后跑一次
`mvn clean package -Pnative` 验证(AGENTS.md 规定 native 须单独验证,不阻塞一期)。

## 4. 前端改动

### 4.1 MediaPlayer.vue(新组件,`web-ui/src/components/`)

点播播放器组件,**不复用/不改动 LiveView**(直播参数 `liveBufferLatencyChasing` 等与点播
互斥,抽象公共组件需双配置分支,一期不做,二期再评估统一)。

```
props:  url: string          // 规整后的播放地址
        title?: string
        poster?: string
emits:  ended, error(msg), timeupdate(currentTime, duration)
```

内部嗅探分发(§5);`hls.js` 用点播默认配置(不开 lowLatencyMode/liveSyncDurationCount),
`mpegts.js` 用 `isLive:false`;原生 video 兜底。`timeupdate` 事件预留给二期续播上报。
Safari 的 `canPlayType("application/vnd.apple.mpegurl")` 原生 HLS 兜底照抄 LiveView:196。

### 4.2 SpiderView.vue(新视图,`web-ui/src/views/`)

结构参照 LiveView 的「分类条 + 海报卡片网格 + 播放弹窗」形态(已是项目内验证过的 UI 模式):

```
[源选择 el-select]  [搜索框(vod=wd 回车)]            ← GET /api/spider-sources
[分类条:home class[] 的 type_name,type_id]           ← home 动作
[海报网格 vod_pic/vod_name/vod_remarks]  [下一页]     ← category 动作(pg)
    点击卡片 → 详情 el-dialog:
      海报/简介/vod_actor/vod_year
      线路 tabs(vod_play_from 按 $$$ 拆)
      集网格(每线路 vod_play_url 按 # 拆,再按 $ 拆集名与 id)
          点击集 → play 动作 → 播放 el-dialog:
            <MediaPlayer :url="..." /> + 线路/上一集/下一集切换
```

行为细节:

- **vod_pic 直接 `<img>`,加 `@error` 置占位图**;一期不做防盗链图反代(二期可走
  ImageController /images 口径,与详情增强 vod_pic 反代同源)。
- **翻页无总页数契约**:按「返回 list 为空 → 禁用下一页」处理,不猜总页数。
- **worker 冷启动容忍**:首次切到某源时 worker 须下载/解密插件(秒级),列表请求
  axios timeout 设 30s + loading 提示「首次打开该源较慢」。
- **搜索与分类互斥态**:搜索结果页隐藏分类条;清空搜索词回分类态。
- 请求不建新 service 文件,view 内直接 axios(项目现状:LiveView/VodView 均如此,
  services/ 仅 store/axios 拦截器/utils)。

### 4.3 播放 URL 规整(一行工具函数,view 内)

play 响应的 `url` 是服务端以请求 host 口径生成的绝对地址(dev 代理/反代下可能是
`127.0.0.1:4567` 口径)。规整规则:**解析 URL 后若 pathname 以 `/p/` 或 `/t4cenc/`
开头,改写为 `location.origin + pathname + search`**;其余(data:、外站直链)原样。
既修 dev 场景,也防反代口径漂移(#1073 的 publicScheme 只管 scheme,host 口径不保证)。

### 4.4 路由与菜单

- [router/index.ts](../web-ui/src/router/index.ts):`/spider` → `SpiderView`,
  `meta: {auth: true}`。
- [App.vue](../web-ui/src/App.vue):桌面 `el-menu` 与移动菜单**两处**各加一项
  「爬虫源」,可见条件照抄「播放」项:`account.authenticated && show && (full || !store.admin)`,
  排在「播放」之后。

### 4.5 vite dev proxy

[vite.config.ts](../web-ui/vite.config.ts) `server.proxy` 追加三条(dev 联调必需,
现状缺这些路径直接 404):

```ts
"/t4": API,
"/t4cenc": API,
"/p": API,
```

## 5. 播放响应分发规则(前端,MediaPlayer 内实现)

play 响应为 worker 原样 JSON:`{parse, jx, url, header, danmaku?, subs?, audio_url?, ...}`。

**url 形态归一**:`url` 可能是字符串或 TVBox 多清晰度列表 `[label, url, label, url, ...]`
(Atvp `_normalize_player_content` 已把 qualities 折成此形态)→ 列表时弹清晰度选择,
取选定档位 URL 继续。

| 判定 | 分发 |
|---|---|
| `parse==1` 或 `jx==1`(嗅探/解析) | 一期不播,提示「该线路需要嗅探解析,网页暂不支持」(二期接 /parse) |
| url 含 `.m3u8`,或指向本服务 `/t4cenc/.../lp/...` 桥 | hls.js(lp 桥同源,m3u8 分片相对路径落回桥内,天然可播) |
| url 含 `.flv` / `.ts` | mpegts.js(isLive:false) |
| pathname `/p/...` 或 `/t4cenc/.../cenc/{sess}.mp4` 或直链 `.mp4/.mkv/...` | 原生 video src(Range/206 均透传,可 seek) |
| `data:application/dash+xml` | 一期不播,提示(二期) |
| header 非空且 url 为外站直链 | **仍尝试播放**,video error 事件触发时提示「该线路需要特殊请求头(Referer/Cookie),浏览器无法携带,请切换线路」 |

错误兜底:所有形态统一监听播放器 error,提示文案区分「CORS/防盗链(换线路)」与
「地址失效(重新进详情)」。CENC 会话随 worker 回收消亡(空闲 10 分钟),续播报错即
重新走 play 动作拿新会话——播放失败自动重试一次 play 再播。

## 6. 边界与已知限制(一期如实呈现)

| 限制 | 说明 |
|---|---|
| 直链 m3u8 的 CDN CORS | hls.js 拉外站分片受 CDN `Access-Control-Allow-Origin` 约束,不保证可播;播不了的线路报错提示换线路,不阻塞其他线路 |
| CENC 分离音频 `audio_url` | video 单轨消费,可能无声;一期不合并(合并=双流同步,二期) |
| `t4_standalone_only` 实例 | USER 网页不可用(设计如此),提示去 /sub 或找管理员 |
| 工人串行 | 每源 worker 串行执行,同源多人同时用会排队(既有行为,不是网页引入的) |
| 集名/id 解析 | 集条目按首个 `$` 拆分(名称可能含 `$`?TVBox 约定用首个 `$`,与 FongMi 一致) |

## 7. 测试与验证

1. **后端单测**:`SubscriptionSourceServiceTest` 补 `findBrowsableSpiderSites`
   过滤口径(pluginId/enabled/t4Visible 三条件)+ controller 层鉴权(USER 可读,
   未登录 401)。全量回归 `mvn test`(管道假绿教训:`cmd > log; echo $?` 检查退出码)。
2. **前端**:`cd web-ui && npm run build`(lint 已坏,build 含 vue-tsc 是有效门禁)。
3. **端到端(dev 模式)**:`npm run dev`(proxy 补齐后)对本机 4567 实例实测一条链:
   源清单 → 玩偶系某源 home 分类 → 列表翻页 → 详情线路/集 → 网盘线路(`1@` id → /p)播放
   + 自解析流播放;再实测 404 提示路径(t4_visible 关闭的源不出现在清单)。
   4567 为只读排障口径,五动作均为只读调用,不碰数据。
4. **发版口径**:随下一个 minor 版本;notes 需涵盖三仓可见改动时只写本仓一条
   (本期无 PL/spider 改动)。

## 8. 工作量与提交切分

| 改动 | 估量 |
|---|---|
| 后端端点+白名单+单测 | ~60 行主代码 + ~50 行测试 |
| MediaPlayer.vue | ~250 行 |
| SpiderView.vue | ~700 行 |
| router/App/vite | ~15 行 |

建议两个 commit:

1. `feat: 新增 /api/spider-sources 可浏览爬虫源清单端点`(后端,含单测)
2. `feat: 网页端爬虫源浏览与播放(SpiderView + MediaPlayer)`

## 9. 二期展望(触发再说,不做承诺)

- 播放进度记忆:`spider_plugin` sourceKind 并入 WEB_PLAYABLE 白名单(前后端两处硬编码
  动态化,顺手修 csp_Media 不同步问题),MediaPlayer 的 timeupdate 已预留。
- 服务端 m3u8 改写代理:拉 manifest 改写分片为服务端相对地址,兜直链 m3u8 CORS。
- 筛选面板(home filters → `ext` base64url JSON)、防盗链图 /images 反代。
- 嗅探条目接 /parse;弹幕;字幕;LiveView/MediaPlayer 统一评估。
