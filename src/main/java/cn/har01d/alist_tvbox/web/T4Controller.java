package cn.har01d.alist_tvbox.web;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.dto.FilterDto;
import cn.har01d.alist_tvbox.dto.LiveFollowDto;
import cn.har01d.alist_tvbox.dto.ParseRequest;
import cn.har01d.alist_tvbox.entity.Plugin;
import cn.har01d.alist_tvbox.entity.PluginRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.exception.NotFoundException;
import cn.har01d.alist_tvbox.live.web.LiveController;
import cn.har01d.alist_tvbox.service.ParseService;
import cn.har01d.alist_tvbox.service.PluginWorkerService;
import cn.har01d.alist_tvbox.service.SubscriptionService;
import cn.har01d.alist_tvbox.service.T4DetailEnhancer;
import cn.har01d.alist_tvbox.tvbox.CategoryList;
import cn.har01d.alist_tvbox.tvbox.MovieDetail;
import cn.har01d.alist_tvbox.tvbox.MovieList;
import cn.har01d.alist_tvbox.youtube.YoutubeController;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T4(type 4)适配层:TVBox 客户端不下 jar,home/category/detail/search/player 五动作全部
 * 以 HTTP 参数打到 /t4/{token}/v/{siteKey},本控制器逐参数复刻 spring.jar 各 csp_* spider
 * 的回源调用(CatVodTVSpider 对应类),业务仍落在既有端点。T4=控制面中转:壳零运行时依赖,
 * 元数据/鉴权/站点请求全由服务端代劳,PC 应用/网页壳/老盒子/Node 壳均可接。
 *
 * 配置入口(三形态):
 *  /t4/{t4token}           独立地址(推荐,与订阅无关;T4 专用 token 见 SubscriptionService)
 *  /t4/{token}/{id}        旧订阅形态(vod token + 订阅号;兼容保留,上游 type3 站点本就全删)
 *  /t4/{id}                旧裸订阅形态(兼容保留)
 * T4 接口总开关 t4_enabled 关闭后全部 404;代理策略 t4_proxy_mode=all(默认)/direct 见下。
 * 仅独立地址 t4_standalone_only 开启后两个旧形态(含其五动作/CENC 面)全部 404,
 * T4 只对 /t4/{t4token} 开放——token 发给谁谁能用,其余用户只能 /sub。
 *
 * FongMi 客户端契约(SiteApi):
 *  home   GET api?filter=true(filter 标志忽略,home 恒带分类+筛选+推荐 list)
 *  分类   GET api?ac=detail&t={tid}&pg={页}&ext={base64UrlSafe(JSON筛选值)}
 *  详情   GET api?ac=detail&ids={id}
 *  搜索   GET api?wd={词}&quick={bool}&pg={页}(pg&gt;1 才带)
 *  播放   GET api?play={id}&flag={线路}(多数站 flag 忽略、线路由 id 自描述;推送站按线路分流)
 * 响应为 spider Result JSON(与 type 3 spider 返回同构)。
 *
 * TG/盘搜族详情依赖条目标题兜底(spring.jar 端为爬虫 titleCache):本层以响应旁路捕获
 * list 条目的 vod_id→vod_name 与最近搜索词,详情请求自动补带 title/wd。
 */
@Slf4j
@RequiredArgsConstructor
@RestController
public class T4Controller {
    /** 需要标题缓存兜底的站点(= 持有 titleCache 的 spider)。 */
    private static final Set<String> TITLE_SITES =
            Set.of("csp_TgDouBan", "csp_TgChannel", "csp_TgWeb", "csp_FishPanSou", "csp_FishPanSouGroup");

    private final SubscriptionService subscriptionService;
    private final AppProperties appProperties;
    private final TvBoxController tvBoxController;
    private final PianDanController pianDanController;
    private final MediaLibraryController mediaLibraryController;
    private final BiliBiliController biliBiliController;
    private final YoutubeController youtubeController;
    private final cn.har01d.alist_tvbox.youtube.YtdlpParseService ytdlpParseService;
    private final EmbyController embyController;
    private final JellyfinController jellyfinController;
    private final FeiniuController feiniuController;
    private final LiveController liveController;
    private final TelegramController telegramController;
    private final RemoteSearchController remoteSearchController;
    private final PlayController playController;
    private final ParseService parseService;
    private final PluginWorkerService pluginWorkerService;
    private final PluginRepository pluginRepository;
    private final ObjectMapper objectMapper;
    private final T4DetailEnhancer t4DetailEnhancer;

    private final Cache<String, String> titleCache =
            Caffeine.newBuilder().maximumSize(5000).expireAfterAccess(Duration.ofHours(2)).build();
    private final Cache<String, String> keywordCache =
            Caffeine.newBuilder().maximumSize(200).expireAfterAccess(Duration.ofHours(1)).build();

    // 单段路径双语义消歧:T4 专用 token 命中 → 独立 T4 配置(与订阅无关,新唯一推荐入口);
    // 未命中 → 旧裸订阅形态(兼容保留)。T4 专用 token 独立于 vod token 体系,泄露只废 T4 一个面。
    @GetMapping("/t4/{x}")
    public Map<String, Object> config(@PathVariable String x) {
        guardT4Enabled();
        if (subscriptionService.isT4Token(x)) {
            // 先映射回背后 vod token 再过 checkToken,建立 currentToken/租户上下文
            subscriptionService.checkToken(subscriptionService.resolveT4Token(x));
            return subscriptionService.standaloneT4(x, pluginWorkerService.isAvailable());
        }
        guardT4StandaloneOnly(x);
        return subscriptionService.subscriptionT4("", x, pluginWorkerService.isAvailable());
    }

    @GetMapping("/t4/{token}/{id}")
    public Map<String, Object> config(@PathVariable String token, @PathVariable String id) {
        guardT4Enabled();
        guardT4StandaloneOnly(token);
        subscriptionService.checkToken(token);
        return subscriptionService.subscriptionT4(token, id, pluginWorkerService.isAvailable());
    }

    /** T4 接口总开关(t4_enabled):关闭后配置/五动作/CENC 桥全部 404。 */
    private void guardT4Enabled() {
        if (!appProperties.isT4Enabled()) {
            throw new NotFoundException();
        }
    }

    /**
     * 仅独立地址模式(t4_standalone_only):旧订阅形态一律 404——任何持有 vod token/
     * 订阅号的用户都不再能借 /t4/{token}/{id}、/t4/{id} 及其五动作/CENC 面使用 T4,
     * 只剩 /t4/{t4_token} 独立地址(token 只发给允许用 T4 的少数人),其余用户只能 /sub。
     */
    private void guardT4StandaloneOnly(String rawToken) {
        if (appProperties.isT4StandaloneOnly() && !subscriptionService.isT4Token(rawToken)) {
            throw new NotFoundException();
        }
    }

    /** T4 B站播放身份:全代理=t4(服务端代理地址形态);直连优先=t4d(原始 durl+脱敏头)。 */
    private String t4BiliClient() {
        return "direct".equals(appProperties.getT4ProxyMode()) ? "t4d" : "t4";
    }

    /** T4 网盘族播放身份(经 /play type 参透传,TvBoxService.isT4Play 据此判定):t4=全代理
     *  (直连须带 Cookie 的夸克/UC 强制 /p,Cookie/multiUrls 不下发);t4-direct=直连优先策略
     *  (t4_proxy_mode=direct):无凭证屏障的盘直链直出省带宽。与 B站 t4/t4d、直播 client 同口径。 */
    private String t4DrivePlayType() {
        return "direct".equals(appProperties.getT4ProxyMode()) ? "t4-direct" : "t4";
    }

    /** 网盘族按条目定身份:追剧逻辑线路 msubep- 恒 t4(后端代理是追剧的设计——/p 链路由后端掌控,
     *  死源时重点一次即实时换源,直链过期也由服务端刷新;direct 策略只放行一次性播放:
     *  网盘文件线路 1@{pid}/TG/盘搜/片单动作,这些直连不损失换源语义)。 */
    private String drivePlayType(String play) {
        if (play != null && play.startsWith("msubep-")) {
            return "t4";
        }
        return t4DrivePlayType();
    }

    /** T4 直播详情 client:全代理=web(服务端代理地址形态);直连优先=null(裸直链/dual 双线路)。 */
    private String t4LiveClient() {
        return "direct".equals(appProperties.getT4ProxyMode()) ? null : "web";
    }

    // FongMi type4 恒 GET(catvod 三参 newCall=拼 query);@RequestMapping 兼容杂牌壳子的
    // 表单 POST(Spring 表单参数自动并入绑定);JSON POST 形态见下方 body 兜底
    @RequestMapping("/t4/{token}/v/{site}")
    public Object vod(@PathVariable String token, @PathVariable String site,
                      String t, String ids, String wd, String quick, String play, String ext, Integer pg, String flag,
                      HttpServletRequest request, HttpServletResponse response) throws IOException {
        guardT4Enabled();
        String pathToken = token;
        // 仅独立地址模式:旧形态配置(vod token/裸订阅段)生成的 api 也不再可达
        guardT4StandaloneOnly(pathToken);
        // T4 专用 token 命中则换算回背后 vod token(插件 payload/播放均按 vod token 口径);
        // pathToken 原样保留,用于生成 CENC 桥等对客户端暴露的地址(T4 面不嵌 vod token)
        token = subscriptionService.resolveT4Token(token);
        subscriptionService.checkToken(token);
        // URL 路径段不带 csp_ 前缀(applyT4 生成口径);带前缀的旧形态兼容
        String siteKey = site.startsWith("csp_") ? site : "csp_" + site;
        Plugin plugin = null;
        if (!SubscriptionService.T4_SITE_KEYS.contains(siteKey)) {
            // 插件源(服务端 Python 运行时,PluginWorkerService);运行时不可用则 404。
            // T4 不可见插件(订阅源管理「T4」开关)同样 404:配置不出现,直连五动作也不可达
            plugin = findPluginBySiteKey(site);
            if (plugin == null || !plugin.isT4Visible() || !pluginWorkerService.isAvailable()) {
                throw new NotFoundException();
            }
        }
        // JSON POST 形态(部分壳子):查询/表单参数全缺位时从 JSON body 取参(插件源同享)
        if (StringUtils.isAllBlank(t, ids, wd, play, ext) && pg == null) {
            String contentType = request.getContentType();
            if (contentType != null && contentType.contains("json")) {
                Map<String, String> body = readJsonBody(request);
                t = body.get("t");
                ids = body.get("ids");
                wd = body.get("wd");
                quick = body.get("quick");
                play = body.get("play");
                flag = body.get("flag");
                ext = body.get("ext");
                String page = body.get("pg");
                pg = page == null ? null : parseInt(page);
            }
        }
        if (plugin != null) {
            return pluginVod(token, pathToken, plugin, site, t, ids, wd, quick, play, flag, ext, pg);
        }
        log.info("t4 site: {}  t: {}  ids: {}  wd: {}  play: {}  flag: {}  page: {}",
                siteKey, t, ids, wd, play, flag, pg);
        boolean quickSearch = Boolean.parseBoolean(quick);
        Object result;
        if (StringUtils.isNotBlank(play)) {
            result = player(token, siteKey, play, flag, request);
        } else if (StringUtils.isNotBlank(ids)) {
            result = detail(token, siteKey, ids, request, response);
        } else if (StringUtils.isNotBlank(wd)) {
            result = search(token, siteKey, wd, quickSearch, pg, request, response);
        } else if (StringUtils.isNotBlank(t)) {
            result = category(token, siteKey, t, pg, ext, request, response);
        } else {
            result = home(token, siteKey, request, response);
        }
        return captureTitles(siteKey, result);
    }

    /** JSON POST body → 参数表;解析失败按空处理(回落 home)。 */
    private Map<String, String> readJsonBody(HttpServletRequest request) {
        try (var reader = request.getReader()) {
            JsonNode node = objectMapper.readTree(reader);
            Map<String, String> result = new LinkedHashMap<>();
            node.fieldNames().forEachRemaining(name -> {
                JsonNode value = node.get(name);
                if (value != null && value.isValueNode()) {
                    result.put(name, value.asText());
                }
            });
            return result;
        } catch (Exception e) {
            log.debug("t4 json body parse failed", e);
            return Map.of();
        }
    }

    /** 插件源(服务端 Python 运行时)五动作:extend 服务端自建,worker 返回原样透传。 */
    private Object pluginVod(String token, String pathToken, Plugin plugin, String site,
                             String t, String ids, String wd, String quick, String play, String flag, String ext, Integer pg)
            throws IOException {
        String extend = t4PluginExtend(token, plugin);
        Map<String, Object> params = new HashMap<>();
        String method;
        if (StringUtils.isNotBlank(play)) {
            method = "play";
            params.put("play", play);
            // 线路 flag 透传:worker playerContent(flag,id,[]) 按线路分发,不传则恒空串
            params.put("flag", StringUtils.defaultString(flag));
            // 红果密文流等需服务端解密的场景:worker 把 #hg-cenc= URL 改写为此桥下地址;
            // 自定义 raw 插件自起的 127.0.0.1 流代理(hgtv.py 类)由 worker 改写为 /lp/{port}/ 桥地址
            // (嵌 pathToken:T4 专用 token 形态下桥地址仍是 T4 面,不泄漏 vod token)
            params.put("proxy_base", subscriptionService.readHostAddress("/t4cenc/" + pathToken + "/" + site));
        } else if (StringUtils.isNotBlank(ids)) {
            method = "detail";
            params.put("ids", ids);
        } else if (StringUtils.isNotBlank(wd)) {
            method = "search";
            params.put("wd", wd);
            params.put("quick", Boolean.parseBoolean(quick));
            // 搜索页码透传:worker searchContent(key,quick,pg) 本就消费,不传则恒第 1 页
            params.put("pg", String.valueOf(pg == null ? 1 : pg));
        } else if (StringUtils.isNotBlank(t)) {
            method = "category";
            params.put("t", t);
            params.put("pg", String.valueOf(pg == null ? 1 : pg));
            Map<String, String> filters = decodeExt(ext);
            if (!filters.isEmpty()) {
                params.put("extend", filters);
            }
        } else {
            method = "home";
        }
        log.info("t4 plugin: {}  method: {}  t: {}  ids: {}  wd: {}  play: {}  flag: {}  page: {}",
                site, method, t, ids, wd, play, flag, pg);
        JsonNode result = pluginWorkerService.call(site, extend, method, params);
        // 详情增强(Setting 键 t4_detail_enhance,默认关):豆瓣/TMDB 双源元数据 + 选集名清洗,
        // 源级短剧/音乐自动跳过;任何异常/超时在增强器内部兜底原样返回
        if ("detail".equals(method) && appProperties.isT4DetailEnhance() && result instanceof JsonNode) {
            result = t4DetailEnhancer.enhance(plugin, result);
        }
        return result;
    }

    // T4 CENC 解密桥:转发到插件 worker 内的 127.0.0.1 解密代理(Range 透传,seek 可用)
    @RequestMapping("/t4cenc/{token}/{site}/**")
    public void cenc(@PathVariable String token, @PathVariable String site,
                     HttpServletRequest request, HttpServletResponse response) throws IOException {
        guardT4Enabled();
        // URI 定位用原始路径段(T4 专用 token 形态下 resolved 与之不同);鉴权按换算后的 vod token。
        // 仅独立地址模式:旧形态配置生成的桥地址同样不再可达
        String pathToken = token;
        guardT4StandaloneOnly(pathToken);
        token = subscriptionService.resolveT4Token(token);
        subscriptionService.checkToken(token);
        String uri = request.getRequestURI();
        int start = uri.indexOf("/t4cenc/" + pathToken + "/" + site + "/");
        if (start < 0) {
            throw new NotFoundException();
        }
        String path = uri.substring(start + ("/t4cenc/" + pathToken + "/" + site).length());
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        String query = request.getQueryString();
        // 查找键与 pluginVod 注册 worker 的键严格同源:URL 路径段原样(裸 hex 或上游
        // csp_ 前缀 key 均为插件 key 本身)。插件 key 无 csp_ 寻址约定,勿再补前缀——
        // 补了查空必报「插件代理服务未运行」(线上 #t4cenc 404 形态)。
        pluginWorkerService.forward(site, "/" + path + (query == null ? "" : "?" + query), request, response);
    }

    /** 服务端 worker 的插件 extend:复用 buildPluginExtPayload,剔除设备端专属字段。 */
    private String t4PluginExtend(String token, Plugin plugin) throws IOException {
        String base = subscriptionService.readHostAddress("");
        Map<String, Object> payload = SubscriptionService.buildPluginExtPayload(plugin, base,
                token, token, "", false, null);
        // local_proxy_config 置空:Atvp._play 不带 client-proxy(T4 客户端无本地代理);
        // preheatUrl 是设备端预热清单,worker 无此缓存目录。
        // t4_play_type=T4 播放身份:t4(全代理)=直连带 Cookie 的夸克/UC 强制 /p 且 Cookie/multiUrls
        // 不下发;t4-direct(直连优先策略)=无凭证屏障盘直链直出省带宽(TvBoxService 判定)
        payload.remove("local_proxy_config");
        payload.remove("preheatUrl");
        payload.put("t4_play_type", "direct".equals(appProperties.getT4ProxyMode()) ? "t4-direct" : "t4");
        return java.util.Base64.getEncoder()
                .encodeToString(objectMapper.writeValueAsString(payload).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** 配置站点 key → 插件(pluginSiteKey 反查:externalId 优先,回落 plugin-{id})。 */
    private Plugin findPluginBySiteKey(String key) {
        var byExternal = pluginRepository.findFirstByExternalIdOrderByIdAsc(key);
        if (byExternal.isPresent()) {
            return byExternal.get();
        }
        if (key.startsWith("plugin-")) {
            try {
                return pluginRepository.findById(Integer.parseInt(key.substring(7))).orElse(null);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** home = 分类列表 + homeVideo 推荐位合并(spring.jar 端两次调用,FongMi type 3 合并同构)。 */
    private Object home(String token, String site, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Object home = homeBody(token, site, request, response);
        Object homeVideo = homeVideoBody(token, site, request, response);
        // TG/盘搜族:home/video 两段须在合并成 Map 前分别捕获——mergeHomeVideo 产出 Map 形态,
        // captureTitles 只认 MovieList/CategoryList;用户从 home 推荐卡片直点详情的第一跳
        // 没有 ?t= 分类请求,不在这里捕获 titleCache 就永远 miss(4567 实测三连环第三环)
        home = captureTitles(site, home);
        homeVideo = captureTitles(site, homeVideo);
        return mergeHomeVideo(home, homeVideo);
    }

    private Object homeBody(String token, String site, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return switch (site) {
            case "csp_AList" -> tvBoxController.api(token, null, null, null, null, null, null, 1, 100, 1, 0, request);
            case "csp_XiaoYa" -> tvBoxController.api(token, null, null, null, null, null, null, 1, 100, 0, 0, request);
            case "csp_PianDan" -> pianDanController.browse(token, null, null, null, 1, 20, Map.of());
            case "csp_Media" ->
                    mediaLibraryController.browse(token, null, null, null, null, null, 1, Map.of(), request);
            case "csp_BiliBili" ->
                    biliBiliController.api(token, null, null, null, false, new FilterDto(), null, 1, request, response);
            case "csp_YouTube" -> youtubeController.browse(token, null, null, null, null, null, null, null, 1);
            case "csp_Emby" -> embyController.browse(token, null, null, null, null, 1);
            case "csp_Jellyfin" -> jellyfinController.browse(token, null, null, null, null, 1);
            case "csp_FeiNiu" -> feiniuController.browse(token, null, null, null, null, 1, request);
            case "csp_Live" -> liveController.browse(token, null, null, null, null, null, null, 1);
            case "csp_TgDouBan" -> telegramController.db(token, null, null, null, null, null, null, null, null, null, 1, 30);
            case "csp_TgChannel" -> telegramController.browseTgSearch(token, null, null, null, null, null, 1, 30);
            case "csp_TgWeb" -> telegramController.browse(token, null, null, null, null, null, true, 1);
            case "csp_FishPanSou" -> remoteSearchController.pansou(token, null, null, null, null, 1);
            case "csp_FishPanSouGroup" -> remoteSearchController.pansouGroup(token, null, null, null, null, 1);
            // 推送站无首页内容(Spider 基类空响应同构):入口在壳子推送动作,不在站点浏览
            case "csp_Push" -> Map.of();
            default -> throw new NotFoundException();
        };
    }

    private Object homeVideoBody(String token, String site, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return switch (site) {
            case "csp_AList" -> tvBoxController.api(token, null, null, "recommend", null, null, null, 1, 100, 1, 0, request);
            case "csp_XiaoYa" -> tvBoxController.api(token, null, null, "recommend", null, null, null, 1, 100, 0, 0, request);
            case "csp_PianDan" -> pianDanController.browse(token, "0", null, null, 1, 20, Map.of());
            case "csp_Media" -> mediaLibraryController.browse(token, null, "0", null, null, null, 1, Map.of(), request);
            case "csp_BiliBili" ->
                    biliBiliController.api(token, null, "recommend", null, false, new FilterDto(), null, 1, request, response);
            case "csp_YouTube" -> youtubeController.browse(token, "recommend", null, null, null, null, null, null, 1);
            case "csp_Emby" -> embyController.browse(token, "recommend", null, null, null, 1);
            case "csp_Jellyfin" -> jellyfinController.browse(token, "recommend", null, null, null, 1);
            case "csp_FeiNiu" -> feiniuController.browse(token, "recommend", null, null, null, 1, request);
            case "csp_Live" -> liveController.browse(token, "recommend", null, null, null, null, null, 1);
            case "csp_TgDouBan" -> telegramController.db(token, null, "0", null, null, null, null, null, null, null, 1, 30);
            case "csp_TgChannel" -> telegramController.browseTgSearch(token, null, "0", null, null, null, 1, 30);
            case "csp_TgWeb" -> telegramController.browse(token, null, "0", null, null, null, true, 1);
            case "csp_FishPanSou" -> remoteSearchController.pansou(token, null, "0", null, null, 1);
            default -> null;
        };
    }

    private Object category(String token, String site, String t, Integer pg, String ext,
                            HttpServletRequest request, HttpServletResponse response) throws IOException {
        int page = pg == null ? 1 : pg;
        Map<String, String> extend = decodeExt(ext);
        return switch (site) {
            case "csp_AList" -> tvBoxController.api(token, t, toJson(extend), null, null, null, null, page, 100, 1, 0, request);
            case "csp_XiaoYa" -> tvBoxController.api(token, t, toJson(extend), null, null, null, null, page, 100, 0, 0, request);
            case "csp_PianDan" -> pianDanController.browse(token, t, null, null, page, 20, extend);
            case "csp_Media" -> mediaLibraryController.browse(token, null, t, null, null, null, page, extend, request);
            case "csp_BiliBili" ->
                    biliBiliController.api(token, t, null, null, false, toFilter(extend), null, page, request, response);
            case "csp_YouTube" -> youtubeController.browse(token, null, null, null, null, null, null, t, page);
            case "csp_Emby" -> embyController.browse(token, null, null, t, null, page);
            case "csp_Jellyfin" -> jellyfinController.browse(token, null, null, t, null, page);
            case "csp_FeiNiu" -> feiniuController.browse(token, null, null, t, null, page, request);
            case "csp_Live" -> liveController.browse(token, null, null, null, t, extend.get("platform"), null, page);
            case "csp_TgDouBan" -> telegramController.db(token, null, t, null, null, null, extend.get("sort"),
                    parseInt(extend.get("year")), extend.get("genre"), extend.get("region"), page, 30);
            case "csp_TgChannel" -> telegramController.browseTgSearch(token, null, t, null, null, null, page, 30);
            case "csp_TgWeb" -> telegramController.browse(token, null, t, null, null, null, true, page);
            case "csp_FishPanSou" -> remoteSearchController.pansou(token, null, t, null, null, page);
            case "csp_FishPanSouGroup" -> remoteSearchController.pansouGroup(token, null, t, null, null, page);
            case "csp_Push" -> Map.of();
            default -> throw new NotFoundException();
        };
    }

    private Object detail(String token, String site, String ids, HttpServletRequest request,
                          HttpServletResponse response) throws IOException {
        if (TITLE_SITES.contains(site)) {
            String title = titleCache.getIfPresent(cacheKey(site, normalizeVodId(ids)));
            String keyword = keywordCache.getIfPresent(cacheKey(token, site));
            return switch (site) {
                case "csp_TgDouBan" ->
                        telegramController.db(token, ids, null, null, null, title, null, null, null, null, 1, 30);
                case "csp_TgChannel" ->
                        telegramController.browseTgSearch(token, ids, null, null, null, title, 1, 30);
                case "csp_TgWeb" ->
                        telegramController.browse(token, ids, null, null, null, title, true, 1);
                case "csp_FishPanSou" ->
                        remoteSearchController.pansou(token, ids, null, null, title, 1);
                case "csp_FishPanSouGroup" ->
                        remoteSearchController.pansouGroup(token, ids, null, null, title, 1);
                default -> throw new NotFoundException();
            };
        }
        return switch (site) {
            case "csp_AList" -> tvBoxController.api(token, null, null, ids, null, null, null, 1, 100, 1, 0, request);
            case "csp_XiaoYa" -> tvBoxController.api(token, null, null, ids, null, null, null, 1, 100, 0, 0, request);
            // 推送站:ids 是任意 URL(壳子推送动作/扫码推送直达),按 URL 形态路由到既有服务端能力
            case "csp_Push" -> pushDetail(token, ids);
            // 片单导航:条目 vod_id(db:/tmdb:/s:/douban:)与 /media 片单 id 同族,委托其片单详情
            // = 服务端代搜(豆瓣元数据+按片名搜电报资源网格+msubadd 动作)。T3 靠客户端 indexs=1
            // 全局搜片,但 indexs 仅 FongMi 遵守(docs/t4-sidecar-borrow-assessment.md A3),
            // 通用壳子须服务端代劳;非片单形态 id 维持空详情
            case "csp_PianDan" -> isPianDanNavId(ids)
                    ? mediaLibraryController.browse(token, ids, null, null, null, null, 1, Map.of(), request)
                    : Map.of();
            case "csp_Media" -> mediaLibraryController.browse(token, ids, null, null, null, null, 1, Map.of(), request);
            case "csp_BiliBili" ->
                    biliBiliController.api(token, null, ids, null, false, new FilterDto(), null, 1, request, response);
            case "csp_YouTube" -> youtubeController.browse(token, ids, null, null, null, null, null, null, 1);
            case "csp_Emby" -> embyController.browse(token, ids, null, null, null, 1);
            case "csp_Jellyfin" -> jellyfinController.browse(token, ids, null, null, null, 1);
            case "csp_FeiNiu" -> feiniuController.browse(token, ids, null, null, null, 1, request);
            case "csp_Live" ->
                    // platform 参位在 ids 分支语义为 client:web = 服务端代理地址形态
                    // (Twitch/SOOP 仅 web 代理、酷狗/Inke/看看/YY web 走纯代理模式),
                    // T4 壳子无本地代理/带头能力,与网页端同口径;直连优先策略(t4_proxy_mode=direct)
                    // 下传 null:Twitch/SOOP 裸直链、酷狗/Inke/看看/YY 走 dual 双线路
                    // (直连优先+代理兜底),虎牙恒 /p 不受影响
                    liveController.browse(token, ids, null, null, null, t4LiveClient(), null, 1);
            default -> throw new NotFoundException();
        };
    }

    private Object search(String token, String site, String wd, boolean quick, Integer pg,
                          HttpServletRequest request, HttpServletResponse response) throws IOException {
        int page = pg == null ? 1 : pg;
        if (TITLE_SITES.contains(site)) {
            keywordCache.put(cacheKey(token, site), wd);
        }
        return switch (site) {
            case "csp_AList" -> tvBoxController.api(token, null, null, null, null, wd, null, page, 100, 1, 0, request);
            case "csp_XiaoYa" -> tvBoxController.api(token, null, null, null, null, wd, null, page, 100, 0, 0, request);
            case "csp_PianDan" -> pianDanController.browse(token, null, null, wd, page, 20, Map.of());
            case "csp_Media" -> mediaLibraryController.browse(token, null, null, null, wd, null, page, Map.of(), request);
            case "csp_BiliBili" ->
                    biliBiliController.api(token, null, null, wd, quick, new FilterDto(), null, 1, request, response);
            case "csp_YouTube" -> youtubeController.browse(token, null, wd, null, null, null, null, null, page);
            case "csp_Emby" -> embyController.browse(token, null, wd, null, null, 1);
            case "csp_Jellyfin" -> jellyfinController.browse(token, null, wd, null, null, 1);
            case "csp_FeiNiu" -> feiniuController.browse(token, null, wd, null, null, 1, request);
            case "csp_Live" -> liveController.browse(token, null, wd, null, null, null, null, 1);
            case "csp_TgDouBan" -> telegramController.db(token, null, null, null, wd, null, null, null, null, null, 1, 30);
            case "csp_TgChannel" -> telegramController.browseTgSearch(token, null, null, null, wd, null, page, 30);
            case "csp_TgWeb" -> telegramController.browse(token, null, null, null, wd, null, true, 1);
            case "csp_FishPanSou" -> remoteSearchController.pansou(token, null, null, wd, null, 1);
            case "csp_FishPanSouGroup" -> remoteSearchController.pansouGroup(token, null, null, wd, null, 1);
            // 推送站 searchable=0,搜索不可达;杂牌壳子误调给空结果不报错
            case "csp_Push" -> Map.of();
            default -> throw new NotFoundException();
        };
    }

    private Object player(String token, String site, String play, String flag, HttpServletRequest request) throws IOException {
        return switch (site) {
            // 网盘族(含追剧 msubep-/片单动作条目)须带 T4 播放身份(type 参,同插件源 t4_play_type 口径):
            // 此前漏传 type,T4 独立 token(共享口径 uid=0)下 local proxy 未启用的盘会把夸克/UC Cookie
            // 直接写进 header 下发给 T4 壳子,含各账号 Cookie 的 multiUrls 也照发(凭证泄漏);
            // 且网盘族代理策略不受 t4_proxy_mode 管控——全代理(all)时凭证屏障盘强制 /p,
            // 直连优先(direct)时无屏障盘(百度 netdisk UA/夸克免转存/阿里/115/123)直链直出省带宽
            case "csp_AList", "csp_XiaoYa", "csp_PianDan", "csp_Media", "csp_TgDouBan", "csp_TgChannel",
                 "csp_TgWeb", "csp_FishPanSou", "csp_FishPanSouGroup" ->
                    playController.play(token, null, null, play, null, drivePlayType(play), false, request);
            // B站条目 id 走 bvid 参位;动作前缀(bili-like- 等)由 /play 的 bvid→id 兜底归位。
            // X-CLIENT 标记 t4/t4d:BiliBiliService 据此出服务端代理地址形态(t4)或
            // 直连形态(t4d,原始 durl+脱敏头,由 t4_proxy_mode 直连优先策略触发)
            case "csp_BiliBili" ->
                    playController.play(token, null, null, null, play, null, false, withT4Client(request, t4BiliClient()));
            // YouTube 播放地址本就是服务端 /youtube-proxy 中继,T4 壳子直连即可
            case "csp_YouTube" -> youtubeController.play(token, play, request);
            case "csp_Emby" -> embyController.play(token, play, 0L, request);
            case "csp_Jellyfin" -> jellyfinController.play(token, play, 0L, request);
            case "csp_FeiNiu" -> feiniuController.play(token, play, 0L, request);
            case "csp_Live" -> livePlay(token, play, request);
            // 推送站:flag=直連/嗅探/解析 三线路分流,其余形态(播放 id/videoId)按 id 自描述路由
            case "csp_Push" -> pushPlay(token, play, flag, request);
            default -> throw new NotFoundException();
        };
    }

    /** B站播放请求以 t4/t4d 身份下发(X-CLIENT 头,同 spring.jar 各 spider 报包名的口径)。 */
    private static HttpServletRequest withT4Client(HttpServletRequest request, String client) {
        return new jakarta.servlet.http.HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                return "X-CLIENT".equalsIgnoreCase(name) ? client : super.getHeader(name);
            }

            @Override
            public java.util.Enumeration<String> getHeaders(String name) {
                return "X-CLIENT".equalsIgnoreCase(name)
                        ? java.util.Collections.enumeration(List.of(client))
                        : super.getHeaders(name);
            }
        };
    }

    /** 直播播放:详情 vod_play_url 已是 /p 代理直链,spring.jar Live spider 同样直接透传并补移动端头;
     *  关注轨道动作(follow$/unfollow$平台$房间号)与未开播占位原为设备端拦截,服务端等价复刻。 */
    private Object livePlay(String token, String play, HttpServletRequest request) throws IOException {
        if (play.startsWith("follow$") || play.startsWith("unfollow$")) {
            String[] parts = play.split("\\$");
            if (parts.length < 3) {
                throw new BadRequestException("播放参数格式不正确");
            }
            boolean unfollow = play.startsWith("unfollow$");
            LiveFollowDto dto = new LiveFollowDto();
            dto.setPlatform(parts[1]);
            dto.setRoomId(parts[2]);
            if (unfollow) {
                liveController.unfollow(token, dto);
            } else {
                liveController.follow(token, dto);
            }
            return Map.of("msg", unfollow ? "已取消关注" : "已关注");
        }
        if ("offline".equals(play)) {
            return Map.of("msg", "直播间未开播");
        }
        if (play.startsWith("http")) {
            // 等价 spring.jar Live.play(url):jx/parse=0 直链播放 + 与 spider 相同的移动端头
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("jx", 0);
            result.put("parse", 0);
            result.put("header",
                    "{\"Referer\":\"https://m.huya.com/\",\"User-Agent\":\"Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1\"}");
            result.put("url", play);
            return result;
        }
        return liveController.play(token, play, request);
    }

    // ── 推送站(csp_Push,站点 key=push_agent):spring.jar Push spider 的服务端等价 ──
    // FongMi 推送动作(扫码/分享/推送页)把任意 URL 作为 ids 打到推送站,type4 走本适配层;
    // 配置无此站时壳子只会本地直链播放(SiteApi directDetail),网盘/YouTube 推送无人解析。

    /** spring.jar Push.DRIVE_DOMAINS 同源:命中域名的链接走 /parse 挂载分享出可播详情。 */
    private static final List<String> PUSH_DRIVE_DOMAINS = List.of(
            "alipan.com", "aliyundrive.com", "mypikpak.com", "xunlei.com",
            "123pan.com", "123pan.cn", "123684.com", "123865.com", "123912.com", "123592.com",
            "quark.cn", "139.com", "uc.cn",
            "115.com", "115cdn.com", "anxia.com",
            "189.cn", "baidu.com");

    /**
     * 推送站详情:按 spring.jar Push.detailContent 同序分类——YouTube → csp_YouTube 同源
     * 详情(播放走 /youtube-proxy 中继);网盘/磁力/ed2k → ParseService(T3 Push POST /parse
     * 同链路:挂载分享/离线下载目标),失败回落直链;其余(直链/thunder/file) → 三线路直链详情。
     */
    private Object pushDetail(String token, String ids) throws IOException {
        String url = ids.split("\\R", 2)[0].trim();
        String videoId = matchYouTubeId(url);
        if (videoId != null) {
            return youtubeController.browse(token, videoId, null, null, null, null, null, null, 1);
        }
        if (isNetPanLink(url) || url.startsWith("magnet:?") || url.startsWith("ed2k://")) {
            try {
                return parseService.parse(new ParseRequest(url), "");
            } catch (Exception e) {
                log.warn("t4 push parse failed: {}", url, e);
            }
        }
        // 通用 URL 解析(yt-dlp 1800+ 站点):TikTok/X/Twitch 等非网盘视频站,
        // 详情即播放(代理直链内嵌);失败回落直链三线路
        Map<String, Object> ytdlp = ytdlpParseService.detail(url, token);
        if (ytdlp != null && !ytdlp.isEmpty()) {
            return ytdlp;
        }
        return pushDirectDetail(url);
    }

    /** 直链回落详情:三线路(直連/嗅探/解析)与 spring.jar Push.buildDirectDetail 同构。 */
    private Object pushDirectDetail(String url) {
        Map<String, Object> vod = new LinkedHashMap<>();
        vod.put("vod_id", url);
        vod.put("vod_name", extractFileName(url));
        vod.put("vod_pic", "");
        vod.put("vod_play_from", "直連$$$嗅探$$$解析");
        String episode = "播放$" + url;
        vod.put("vod_play_url", episode + "$$$" + episode + "$$$" + episode);
        return Map.of("list", List.of(vod));
    }

    /**
     * 推送站播放:spring.jar Push.playerContent 同构——嗅探/解析线路交壳子处理(parse=1),
     * YouTube(videoId/整链)走中继,/parse 详情产出的播放 id(1@/msubep-/路径形态)走网盘族
     * 口径(含 T4 播放身份与 t4_proxy_mode 代理策略),直連直链直出(无凭证不套 /p)。
     */
    private Object pushPlay(String token, String play, String flag, HttpServletRequest request) throws IOException {
        if ("嗅探".equals(flag)) {
            return Map.of("parse", 1, "url", play);
        }
        if ("解析".equals(flag)) {
            return Map.of("parse", 1, "jx", 1, "url", play);
        }
        String videoId = matchYouTubeId(play);
        if (videoId != null) {
            return youtubeController.play(token, videoId, request);
        }
        if (!play.startsWith("http") && !play.startsWith("data:")) {
            return playController.play(token, null, null, play, null, drivePlayType(play), false, request);
        }
        return Map.of("parse", 0, "url", play);
    }

    /** spring.jar Push.matchYouTubeId 服务端版:裸 11 字符 id/youtu.be/watch?v=/shorts|embed|live 路径;URL 编码形态解码一层再试。 */
    static String matchYouTubeId(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        String candidate = url.trim();
        if (candidate.matches("[a-zA-Z0-9_-]{11}")) {
            return candidate;
        }
        String id = extractYouTubeId(candidate);
        return id != null ? id : extractYouTubeId(decodeOnce(candidate));
    }

    private static String extractYouTubeId(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if ("youtu.be".equals(host) || host.endsWith(".youtu.be")) {
                return sanitizeYouTubeId(firstPathSegment(uri.getPath()));
            }
            if ("youtube.com".equals(host) || host.endsWith(".youtube.com")) {
                String path = uri.getPath() == null ? "" : uri.getPath();
                if (path.startsWith("/shorts/") || path.startsWith("/embed/") || path.startsWith("/live/")) {
                    return sanitizeYouTubeId(firstPathSegment(path));
                }
                if ("/watch".equals(path)) {
                    return sanitizeYouTubeId(queryParam(uri.getRawQuery(), "v"));
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String sanitizeYouTubeId(String id) {
        return id != null && id.matches("[a-zA-Z0-9_-]{11}") ? id : null;
    }

    private static String firstPathSegment(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        String normalized = path.startsWith("/") ? path.substring(1) : path;
        int slash = normalized.indexOf('/');
        String segment = slash >= 0 ? normalized.substring(0, slash) : normalized;
        return segment.isEmpty() ? null : segment;
    }

    private static String queryParam(String query, String name) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        for (String part : query.split("&")) {
            int idx = part.indexOf('=');
            if (idx > 0 && name.equals(part.substring(0, idx))) {
                return decodeOnce(part.substring(idx + 1));
            }
        }
        return null;
    }

    private static String decodeOnce(String value) {
        if (value == null || !value.contains("%")) {
            return value;
        }
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }

    private static boolean isNetPanLink(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        for (String domain : PUSH_DRIVE_DOMAINS) {
            if (lower.contains(domain)) {
                return true;
            }
        }
        return false;
    }

    private static String extractFileName(String url) {
        Matcher matcher = Pattern.compile(".*/([^/?]+)").matcher(url);
        return matcher.find() ? matcher.group(1) : "video";
    }

    /** TG/盘搜族响应旁路捕获 vod_id→vod_name(spring.jar 端 titleCache 的服务端等价)。 */
    private Object captureTitles(String site, Object result) {
        if (!TITLE_SITES.contains(site)) {
            return result;
        }
        List<MovieDetail> list = null;
        if (result instanceof MovieList movieList) {
            list = movieList.getList();
        } else if (result instanceof CategoryList categoryList) {
            list = categoryList.getList();
        }
        if (list != null) {
            for (MovieDetail item : list) {
                if (StringUtils.isNotBlank(item.getVod_id()) && StringUtils.isNotBlank(item.getVod_name())) {
                    // putIfAbsent(asMap 并发视图):分类/搜索的正确标题先到即冻结;detail 响应的
                    // vod_name 可能是挂载目录名(拆字混淆),不得反向覆盖列表捕获的正确标题
                    titleCache.asMap().putIfAbsent(cacheKey(site, normalizeVodId(item.getVod_id())), item.getVod_name());
                }
            }
        }
        return result;
    }

    /**
     * titleCache key 规范化:列表侧 vod_id 是 encodeUrl 形态(TelegramService.toMovieDetail),
     * 详情侧 ids 经 Spring 参数解码已是裸链接——不统一形态则永不命中,详情退化为用挂载目录名
     * (防审核拆字名如「【X】⺌丨Cheng丨丶艮丨Fang」)匹配豆瓣,元数据必失。两侧统一解码后作 key。
     * 仅含 '%' 才尝试解码:裸链接不含 % 直接原样,URLDecoder 的 '+'→空格副作用不会误伤。
     */
    private static String normalizeVodId(String id) {
        if (id == null || id.indexOf('%') < 0) {
            return id;
        }
        try {
            return java.net.URLDecoder.decode(id, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return id;
        }
    }

    private Object mergeHomeVideo(Object home, Object homeVideo) {
        Map<String, Object> base;
        try {
            base = home == null ? new LinkedHashMap<>() : objectMapper.convertValue(home, new TypeReference<>() {});
            if (homeVideo != null) {
                Map<String, Object> part = objectMapper.convertValue(homeVideo, new TypeReference<>() {});
                Object list = part.get("list");
                if (list != null) {
                    base.put("list", list);
                }
            }
        } catch (IllegalArgumentException e) {
            log.debug("t4 home merge skipped: {}", e.getMessage());
            return home;
        }
        base.putIfAbsent("list", List.of());
        return base;
    }

    /** FongMi type 4 分类筛选值:ext=base64UrlSafe(JSON)。异常静默降级为无筛选。 */
    private Map<String, String> decodeExt(String ext) {
        if (StringUtils.isBlank(ext)) {
            return Map.of();
        }
        try {
            byte[] bytes;
            try {
                bytes = Base64.getUrlDecoder().decode(ext);
            } catch (IllegalArgumentException e) {
                bytes = Base64.getDecoder().decode(ext);
            }
            JsonNode node = objectMapper.readTree(bytes);
            Map<String, String> result = new LinkedHashMap<>();
            node.fieldNames().forEachRemaining(name -> {
                JsonNode value = node.get(name);
                if (value != null && value.isValueNode()) {
                    result.put(name, value.asText());
                }
            });
            return result;
        } catch (Exception e) {
            log.debug("t4 ext decode failed", e);
            return Map.of();
        }
    }

    private String toJson(Map<String, String> extend) {
        if (extend.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(extend);
        } catch (Exception e) {
            return null;
        }
    }

    private FilterDto toFilter(Map<String, String> extend) {
        if (extend.isEmpty()) {
            return new FilterDto();
        }
        try {
            return objectMapper.convertValue(extend, FilterDto.class);
        } catch (IllegalArgumentException e) {
            return new FilterDto();
        }
    }

    private static Integer parseInt(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String cacheKey(String a, String b) {
        return a + '\u0000' + b;
    }

    /** 片单导航条目 id 族(与 MediaLibraryController.isPianDanId 同口径)。 */
    private static boolean isPianDanNavId(String id) {
        return id != null && (id.startsWith("db:") || id.startsWith("douban:") || id.startsWith("tmdb:")
                || id.startsWith("s:"));
    }
}
