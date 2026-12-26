# T4 接口自动转换为猫影视 node 配置接口 — 调查结论

日期:2026-12-26(同日已实现)

> **实现状态(2026-12-26)**:已按 §4 草图落地。决策点拍板:转换范围=全部插件源 + csp_YouTube(§2 推荐);开关 `cat_t4_enabled` 默认开;UI=配置页 T4 卡片「猫影视接入」开关 + 订阅页「管理猫源文件 →」后开关(同一 Setting 双控件);type 0/1/2 采集站通用适配留二期。实现件:`CatT4BridgeService`(清单合并+适配器渲染)、`SubscriptionService.t4SitesForCat()`(站点表入口)、`TvBoxController` node/nodeDeep 拦截、`Constants.CAT_T4_ENABLED`/`AppProperties.catT4Enabled`/SettingService 双同步。验证:`CatT4BridgeServiceTest`+`SubscriptionServiceT4Test`/`TvBoxControllerTest` 补例;端到端 `scripts/test-t4-bridge.mjs`(真实 CatVodOpen custom.js eval 链,模板从 Java 源程序化提取防发散)。清单 `file` 字段口径=custom/ 下裸文件名(loader 拼取时才加前缀)。已知边界:token 关闭实例(index.config.js 注入 ATV_TOKEN="-")设备端 loader 本就不拉清单(custom.js backendBase 门禁,既有行为),桥站点到不了设备——桥按 per-token 口径同样不产出,行为自洽。

## 0. 结论摘要

**可行,且存在一条零 bundle 改动、已在生产验证过的现成通道:custom 自定义爬虫分发通道。**

猫影视侧站点列表虽固定在 index.js bundle 内(docs/cat-package-upload-design.md:「站点列表不在任何配置文件里,在 index.js bundle 内」),但 **custom.js 注册表是该铁律的唯一例外**:bundle 启动时从后端拉 `custom/spiders.json` 清单 + 逐个爬虫文件,动态 eval 装载,追加进站点列表(`/config` 实时快照)。后端完全控制清单内容。

因此「T4 → 猫影视 node 配置接口」的自动转换 = **后端在 `/node/{token}/**` 分发面按需动态生成两样东西**:

1. 清单条目:每个 T4 站点一条 `{key: "t4_{站点key}", name, type: 0, file: "t4_{站点key}.js", md5}`;
2. 爬虫文件:每个站点一个 ~40 行的 **OpenCAT 单文件适配器**(五动作逐个转发到该站点的 T4 五动作 HTTP 接口,响应透传)。

无需改 bundle、无需发版、无需重建镜像、无需迁移;存量已部署的猫影视 App 全部立即受益(App 刷新配置 → bundle 重新 start() → 拉新清单自动装载)。

架构叙事与 T4 自身定位完全同构:猫影视 App 变成又一个「零本地运行时的纯 HTTP 壳子」,控制面(元数据/鉴权/站点请求/服务端 Python 插件运行时)全由本服务端代劳——正是 T4「通用性好/老设备能播/多平台」口径在猫生态的复刻。

## 1. 两份契约逐项比对(转换可行性依据)

### 1.1 请求方向:cat 契约 → T4 契约(适配器逐动作映射)

cat 侧(custom.js `catRoutes`,OpenCAT 契约)与 T4 侧(T4Controller `vod`,FongMi SiteApi 契约)参数天然几乎一一对齐:

| 动作 | cat 侧收到(custom.js catRoutes) | T4 侧要发(T4Controller vod) | 适配器工作 |
|---|---|---|---|
| home | `home(filter)` | `?filter=true`(可选) | 直转 |
| category | `category(tid, pg, filter, filters)` | `?ac=detail&t={tid}&pg={pg}&ext={base64UrlSafe(JSON)}` | filters 字典 → JSON.stringify → base64UrlSafe 无填充(`decodeExt` 两者都收:URL decoder 优先、标准 base64 兜底) |
| detail | `detail(id)`(id 可能为数组) | `?ac=detail&ids={id}`(逗号连接) | 数组 join,单值 encodeURIComponent 一次 |
| play | `play(flag, id, flags)` | `?play={id}&flag={flag}` | 直转(quick/flag 均透传) |
| search | `search(wd, quick, pg)` | `?wd={wd}&quick=true&pg={pg}` | 直转 |

编码要点:

- **vod_id 只 encodeURIComponent 一次**:T4 侧 vod_id 本身就是 encodeUrl 形态(内含 %XX 是设计如此,服务端 `normalizeVodId` 仅含 % 才解一层),App 给适配器的是 JSON 里的原始字符串,编码一次后 Spring 解码即还原,恰好对齐。
- 中文/全角站点 key、文件名:`fetchText` 逐段 encodeURIComponent,无障碍。

### 1.2 响应方向:透传即可(同为 TVBox 系 DTO)

T4 五动作直接委托本服务端各控制器(与 L2 端点同源),响应即现有 cat 爬虫(atv-*)一直在透传的同一批 DTO:

- home:`{class, filters, list}`(mergeHomeVideo 合并推荐)——cat App 已会渲染 filters(盘搜 9 站筛选已验证),筛选选择经 `body.filters` 回传,闭环成立;
- category/detail/search:`{list: [...]}`,vod 字段(vod_id/vod_play_from/vod_play_url 的 `$$$`/`#` 拼接)两侧同构,透传;
- play:`{url, parse, jx, header, ...}`——**url 全部是绝对地址**(见 1.3),透传可播。

### 1.3 play 响应 URL 形态:绝对,适配器无需改写

逐一核实过 T4 play 链路的地址构造:

- 网盘族 `/p/{token}/...`:`buildProxyUrl` 经 `ServletUriComponentsBuilder.fromCurrentRequest()` 构造,绝对地址(TvBoxService.java:2953);
- B站 t4 短代理 `/proxy/bilibili/{token}/{playId}`:同 fromCurrentRequest 口径(BiliBiliService.java:2634);DASH 代理化 MPD 的 BaseURL 走 live-proxy 同样绝对;
- 插件源 CENC 桥 `/t4cenc/{token}/{site}/...` 与 /lp 桥:`proxy_base = readHostAddress(...)` 嵌入,绝对地址;
- 直播 web 口径走 `/p` 或 live-proxy,绝对。

唯一相对形态是详情页里媒体自身的相对链接——那由播放器按源处理,与适配器无关。

### 1.4 已识别的差异点与风险(实现时需处理/实测)

| 差异点 | 事实 | 处置 |
|---|---|---|
| **header 字段命名** | 后端/T4 用 `header`(Map;直播分支是 JSON 字符串,见 livePlay);cat 生态 OpenCAT 惯例是 `headers`(bilibili.js 证据)。现有 atv 爬虫一直透传后端 `header` 形态但从未被强头线路验证过(全 /p 代理无头要求) | 适配器 play 里规范化:header(字符串则 JSON.parse)→ `headers` 对象;`header` 原样保留兼容双生态。**t4_proxy_mode=direct + 无屏障盘直链线路是唯一实测窗口**(百度 netdisk UA 等),上线时以此验证 |
| subs/danmaku 字段 | T4 play 响应可能带 subs(B站等);cat App 是否消费未验证 | 实现时实测,不消费也无害 |
| `req` 宿主全局 | custom.js 的 `ensureCatGlobals()` 只在网络层(清单读取成功后)注入;「磁盘缓存层唯一装载」的冷启动边缘下适配器拿不到 req | 概率极低(缓存命中通常意味着上轮网络层已跑过);顺手修法=bundle `start()` 无条件调一次 `ensureCatGlobals()`,1 行,随下次 bundle 发版带上即可,不阻塞本方案 |
| 播放头线路兜底 | 直连直播直链(Twitch/SOOP)需要 Referer 等 | 已在 header 规范化覆盖范围内 |

## 2. 转换哪些站点(去重决策)

T4 配置(/t4/{token} 形态)中的 type 4 站点 = 16 内置源 + 插件源(服务端 Python 运行时就绪时)。猫影视 bundle 已内置 atv-* 爬虫直连 L2 端点,**内置源大部分已有猫影视原生等价物**,全量转换会造出成对重复站点(nodejs_atv_media vs nodejs_t4_Media)。

内置源映射与建议:

| T4 站点 | cat bundle 现有等价物 | 建议 |
|---|---|---|
| csp_Media / csp_PianDan / csp_BiliBili / csp_Emby / csp_Jellyfin / csp_FeiNiu / csp_Live | atv-media / atv-pian-dan / bilibili / atv-emby / atv-jellyfin / atv-feiniu / atv-live | 跳过(默认) |
| csp_TgDouBan / csp_TgChannel / csp_TgWeb / csp_FishPanSou / csp_FishPanSouGroup | atv-tg-db / atv-tgsc / atv-tg-web / atv-pansou / atv-pansou-group | 跳过(默认) |
| csp_AList / csp_XiaoYa | xiaoya-alist / xiaoya-tv | 跳过(默认) |
| **csp_YouTube** | 无(youtube 爬虫未在注册表) | **转换**(YouTube 站点已恢复,猫影视侧缺口) |
| csp_Push | push.js(本地嗅探,语义不同) | 跳过——cat App 的推送动作只寻址本地 push 爬虫,站点形态触达不了 T4 Push 的服务端网盘解析;留待将来 App 端配合,勿以站点形态硬塞 |

**默认转换集合 = 全部插件源 + csp_YouTube**。插件源是本方案的核心价值:几十个 spider 插件(玩偶系等)在服务端 Python 运行时跑,猫影视此前只能靠 CatVodOpen 工程逐站手工转换(wogg/muou/ouge/zhizhen/erxiao/duoduo…),本方案让**所有插件源零成本自动出现在猫影视**,且未来新增插件免任何猫侧动作。

注意:若某插件源与 bundle 手工转换爬虫同站(如插件版玩偶 vs nodejs_wogg),会出现同内容双站点——由用户自行取舍(订阅哪些插件源是用户自己的事),不做名称启发式去重。

**自然扩展(同一机制,二期可选)**:T4 配置中存留的 type 0/1/2 采集站(上游 MacCMS HTTP API)也能用同一通道覆盖——写一个通用 MacCMS 适配器模板,每站一条清单即可,机制完全复用。本调查范围外,记录待议。

## 3. token 口径(关键安全决策)

**推荐 per-token 嵌入**:动态生成发生在 `/node/{token}/**` 分发面(`node()` 内),请求已过 `checkToken`,`getCurrentOrFirstToken()` 上下文现成(index.config.js 的 ATV_TOKEN 注入同一口径)。生成的爬虫文件里 API URL 用 `applyT4` 产出的原始 api 值——u- token 自动是 `{u-token}-{vodSecret}` 凭证形态、共享 token 是共享口径,**凭证隔离与该用户的 /sub 完全一致**,不泄漏任何该用户本不该持有的面。

对照方案:嵌入全局 T4 独立 token(/t4/{t4token})——清单/文件可全用户共享一份,但等于把 T4 独立面发给所有 cat 用户,违背「T4 token 只发给允许用 T4 的少数人」的既有语义(尤其 t4_standalone_only 开启时),**否决**。

硬边界跟随(生成前统一守卫,任一命中即不生成/不列该站):

- `t4_enabled` 关 → 全部不生成;
- `t4_standalone_only` 开 → 不生成(per-token URL /t4/{vodtoken}/v/... 会被 guardT4StandaloneOnly 404,生成即死链,硬边界优先);
- 订阅源管理「T4」可见开关(t4_visible)→ applyT4 已从站点表移除,天然跟随;
- 插件运行时不可用(PluginWorkerService.isAvailable)→ 插件源不出现(生成时传同参);
- 建议加总开关 Setting(如 `cat_t4_enabled`,默认开)——网页 UI 放 T4 卡片或猫源上传页,实现时定。

## 4. 实现草图(后端 ~150 行,零 bundle 改动)

拦截点:`SubscriptionService.node(String file)`(TvBoxController /node/{token}/** 已建好 token 上下文与深路径分发):

```
node(file):
  ... 现有 index.config.js / index.js 逻辑不变 ...
  if (file == "custom/spiders.json"):
      user 清盘(现有 CatPackageService 双位置清单) + t4Bridge.generatedEntries() 合并
      (key 冲突时用户上传优先;generated key 恒 t4_ 前缀,冲突面极小)
  if (file 匹配 "custom/t4_{key}.js"):
      return t4Bridge.renderSpider(key)   // 不落盘,按需渲染
  ... 其余文件原样落盘读(现有 fallback)...
```

生成器(新服务,如 `CatT4BridgeService`):

1. `sites()`:复用 `subscriptionT4(当前token, "", pluginWorkerService.isAvailable())` 同构调用(subscription(token,"","","","","") + applyT4),**直接吃返回配置里的 sites**——api 已嵌好正确 token 形态、隐藏源已滤、插件可用性已判,零重复逻辑;筛 `type == 4`,按第 2 节跳过表过滤,key 加 `t4_` 前缀(文件名/键值统一 sanitize 为 `[A-Za-z0-9_-]`)。
2. `entries()`:清单条目 `{key, name, type: 0, file, md5}`,md5 = `Utils.md5(渲染内容)`(内容确定性生成,指纹天然稳定,bundle 磁盘缓存据此失效)。
3. `renderSpider(key)`:模板渲染 OpenCAT 单文件。模板要点(全部已核实可行):
   - **零 import**:HTTP 用宿主全局 `req`(custom.js ensureCatGlobals 提供;cat.js 不提供 req 正是全局注入的原因),`JSON.parse(res.content)`——零依赖意味着 custom.js **同步磁盘缓存层也能装载**(loadCachedModule 要求依赖全可解析),uzn 系宿主启动瞬间的 /config 快照不缺站;
   - 五动作映射按 1.1 节表;base64url 用 Buffer/手写,无填充(服务端 getUrlDecoder 兼容);
   - play 响应做 header→headers 规范化(1.4 节);
   - 错误兜底:单动作失败返回空形态(`{list: []}` / `{parse:0,url:""}`)而非炸整站。

App 侧生效节奏:与现有自定义爬虫上传完全一致(App 内刷新配置 → bundle 重新 start() → 拉新清单装载;站点列表实时快照自动出现)。站点增删自愈:清单是每次动态生成的,插件下架/隐藏后下一次装载自然消失,bundle 侧陈旧磁盘文件无害。

**不写任何盘、无触发器、无失效问题**——这是动态生成优于「落盘+变更事件同步」的关键:站点表任何变化在下一次清单拉取即时生效,不需要订阅/插件/T4 设置各处埋事件。

### 4.1 与既有 node 接口的共存关系(通道层共用,数据/开关层独立)

「独立共存」只在分发通道这一层不成立,其余层天然隔离:

- **通道层必须共用**:存量 bundle 的 custom.js 只认 `/node/{token}/custom/spiders.json` 这一份清单(文件路径从清单 `file` 字段取)。独立清单/独立端点 = bundle 发版 + 全设备重拉三件套,即已否决的 GBe 路线变体,零部署优势作废。
- **数据层独立**:生成条目不写盘——`/www/cat`、`/data/cat` 的 `custom/` 目录仍只归用户上传维护,合并仅是 `node()` serve 时的**视图合并**。用户上传/删除动不到 `t4_*` 生成条目,反之亦然;key 冲突在合并点解决——磁盘清单已占用的 key 跳过生成(用户优先,不依赖加载器 Map.set 后到覆盖的语义)。
- **开关层独立**:`cat_t4_enabled`/`t4_enabled`/`t4_standalone_only` 只影响生成部分;桥关闭后清单回落为纯用户上传,磁盘清单缺失时维持现状 404——**关闭态行为与今天逐字节一致**(纯超集新增原则)。桥生成异常 try/catch 回落磁盘清单,上传侧零波及。
- **站点群体层面**:App 内两批站点并存——bundle 原生爬虫(atv-*/外置站)与 `t4_` 桥接站点同处一个 `/config` 列表;§2 默认范围(插件源+YouTube)正是为避免成对重复。将来 bundle 原生某源退役,放开跳过表即可由桥接补位(跳过表可再做成 Setting)。

## 5. 备选方案(评估后否决)

| 方案 | 否决理由 |
|---|---|
| Lmentor GBe t4.list 引擎复辟(bundle 内建通用 T4 引擎,读 index.config.js t4 段) | 需 bundle 发版 + 全设备重拉三件套;uzn 启动竞态需要再造 custom.js 同款磁盘缓存层;后端还要新增 ATV_T4_URL 配置段注入。工作量数倍,收益与 custom 通道完全相同。当年「后端不支持」的前提已反转,但结论仍是:值得做也轮不到它先做——custom 通道零部署即达 |
| 服务端逐站手工转换(CatVodOpen 工程 gen-* 生成器) | 既有模式,每站都要维护;正是本方案要消灭的重复劳动 |
| 猫影视 App 直读 T4 配置 | App 是闭源客户端,无法扩展其配置协议;且 cat 站点必须以爬虫形态注册,「读一份 JSON 就长出站点」的引擎只有 bundle 内建才做得到(即 GBe 方案) |

## 6. 待用户拍板的决策点

1. **默认转换范围**:仅插件源 + YouTube(推荐)vs 全部 type 4(含内置源重复对);
2. **总开关默认值**:`cat_t4_enabled` 默认开(推荐,与 T4 自身默认开对齐)vs 默认关;
3. **UI 摆放**:ConfigView T4 卡片内加开关,或猫源上传页说明文案即可(开关最少化);
4. type 0/1/2 采集站通用 MacCMS 适配是否纳入同期实现(推荐二期)。

## 7. 关联代码索引

- cat 装载器:CatVodOpen/open/nodejs/src/spider/custom.js(清单/双形态 eval/磁盘缓存/心跳);router.js(custom 注册表并入 /config)
- 后端分发:SubscriptionService.node()/replaceLegacyConfig(SubscriptionService.java:610-708);TvBoxController /node/{token}/**(TvBoxController.java:193-212)
- T4 契约:T4Controller vod 五动作(T4Controller.java:178-236)、decodeExt(:830)、player(:528);applyT4(SubscriptionService.java:877-938)
- 现有 atv 适配器形态参照:CatVodOpen/open/nodejs/src/spider/video/atv-util.js(L2 透传工厂,本方案的 T4 版对照物)
- 用户上传通道(本方案复用的清单维护语义):CatPackageService;docs/cat-package-upload-design.md §0
