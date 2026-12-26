package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 猫影视 node 接口的 T4 桥:T4 站点(插件源/YouTube)自动并入猫影视配置的站点列表。
 * <p>
 * 通道 = 自定义爬虫分发通道(cat.zip bundle 的 custom.js 注册表:启动拉 custom/spiders.json
 * 清单 + 逐个爬虫文件动态 eval 装载,站点列表实时快照)。本服务在 /node 分发面按需动态生成
 * 两个产物,不写盘、无触发器——站点表(插件上下架/T4 可见性)变化在下一次清单拉取即时生效:
 * <ul>
 * <li>清单条目:每站点一条 {key:"t4_{站点key}", name, type:0, file, md5}(md5=渲染内容指纹,
 *     bundle 磁盘缓存据此失效);</li>
 * <li>爬虫文件:每站点一个零 import 的 OpenCAT 单文件适配器(custom.js 两种形态中的第一种),
 *     五动作逐个转发到该站点的 T4 五动作 HTTP 接口,响应透传(play 补 header→headers 规范化)。</li>
 * </ul>
 * 共存口径:通道层共用清单(custom.js 只读一份 custom/spiders.json),数据/开关层独立——
 * 生成条目不落盘,合并仅是 serve 时的视图合并;用户上传的 key/文件优先,磁盘文件存在则生成内容
 * 让位;桥关闭(cat_t4_enabled=false)或无生成产出时回落现状行为(清单/文件原样读盘)。
 * 硬边界跟随 T4:t4_enabled 关、t4_standalone_only 开(per-token URL 会被 404,生成即死链)时
 * 站点表为空,自然不生成。
 * 详见 docs/t4-to-cat-node-bridge-assessment.md。
 */
@Slf4j
@Service
public class CatT4BridgeService {
    static final String CUSTOM_MANIFEST = "custom/spiders.json";
    static final String GENERATED_PREFIX = "custom/t4_";
    /** 内置源中不转换的(猫影视 bundle 已有原生爬虫直连 L2 端点,全转会成对重复;Push 语义站点形态触达不了)。 */
    private static final Set<String> SKIP_BUILTIN_KEYS = new HashSet<>(SubscriptionService.T4_SITE_KEYS);

    static {
        SKIP_BUILTIN_KEYS.remove("csp_YouTube");
    }

    private final SubscriptionService subscriptionService;
    private final CatPackageService catPackageService;
    private final PluginWorkerService pluginWorkerService;
    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;

    public CatT4BridgeService(SubscriptionService subscriptionService,
                              CatPackageService catPackageService,
                              PluginWorkerService pluginWorkerService,
                              ObjectMapper objectMapper,
                              AppProperties appProperties) {
        this.subscriptionService = subscriptionService;
        this.catPackageService = catPackageService;
        this.pluginWorkerService = pluginWorkerService;
        this.objectMapper = objectMapper;
        this.appProperties = appProperties;
    }

    /**
     * /node 分发拦截:命中桥产物返回内容,否则返回 null 交回常规磁盘分发。
     * 两个模式:custom/spiders.json(合并视图)与 custom/t4_{key}.js(按需渲染)。
     */
    public String serve(String token, String file) {
        if (!appProperties.isCatT4Enabled() || token == null || token.isBlank()) {
            return null;
        }
        try {
            if (CUSTOM_MANIFEST.equals(file)) {
                return manifest(token);
            }
            if (file != null && file.startsWith(GENERATED_PREFIX) && file.endsWith(".js")) {
                return spiderFile(token, file);
            }
        } catch (Exception e) {
            // 任何生成异常回落现状行为:上传通道零波及
            log.warn("cat t4 bridge serve failed: {}", file, e);
        }
        return null;
    }

    /** 生成站点(当前 token 的 T4 type 4 站点表 → 桥条目);无生成产出时返回空表。 */
    private List<BridgeSite> generatedSites(String token) {
        List<BridgeSite> result = new ArrayList<>();
        for (Map<String, Object> site : subscriptionService.t4SitesForCat(token, pluginWorkerService.isAvailable())) {
            if (!(site.get("key") instanceof String rawKey) || !(site.get("api") instanceof String api)
                    || !Integer.valueOf(4).equals(site.get("type"))) {
                continue;
            }
            if (rawKey.startsWith("csp_") && SKIP_BUILTIN_KEYS.contains(rawKey)) {
                continue;
            }
            String baseKey = rawKey.startsWith("csp_") ? rawKey.substring(4) : rawKey;
            String key = sanitize(baseKey);
            if (key.isEmpty()) {
                continue;
            }
            result.add(new BridgeSite("t4_" + key, String.valueOf(site.getOrDefault("name", key)), api));
        }
        return result;
    }

    /** key 限 [A-Za-z0-9_-](cat 站点 key/文件名安全字符),其余替换为下划线。 */
    private static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            sb.append((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' ? c : '_');
        }
        return sb.toString();
    }

    /**
     * 清单合并视图:磁盘清单(用户上传,优先)+ 生成条目(追加)。
     * 无生成产出返回 null(回落现状:读盘/404 原样);生成产出与磁盘 key/文件冲突时生成侧让位。
     */
    private String manifest(String token) throws com.fasterxml.jackson.core.JsonProcessingException {
        List<BridgeSite> generated = generatedSites(token);
        if (generated.isEmpty()) {
            return null;
        }
        ArrayNode disk = catPackageService.readCustomManifest();
        Set<String> diskKeys = new HashSet<>();
        Set<String> diskFiles = new HashSet<>();
        for (var node : disk) {
            diskKeys.add(node.path("key").asText());
            diskFiles.add(node.path("file").asText());
        }
        ArrayNode merged = objectMapper.createArrayNode();
        merged.addAll(disk);
        for (BridgeSite site : generated) {
            // 清单 file 字段是 custom/ 下的裸文件名(loader 拼取时才加前缀,与 CatPackageService 口径一致)
            String file = site.key() + ".js";
            if (diskKeys.contains(site.key()) || diskFiles.contains(file)) {
                log.debug("cat t4 bridge skip {} (user file takes precedence)", site.key());
                continue;
            }
            ObjectNode entry = merged.addObject();
            entry.put("key", site.key());
            entry.put("name", site.name());
            entry.put("type", 0);
            entry.put("file", file);
            entry.put("md5", Utils.md5(renderSpider(site)));
        }
        return objectMapper.writeValueAsString(merged);
    }

    /**
     * 爬虫文件按需渲染:用户手传同名文件优先(磁盘存在→null 交回常规分发);
     * 非当前 token 生成集内的名字(越权猜测/陈旧缓存)同样回落(磁盘无此文件则 404)。
     */
    private String spiderFile(String token, String file) {
        if (catPackageService.fileExists(file)) {
            return null;
        }
        for (BridgeSite site : generatedSites(token)) {
            if (("custom/" + site.key() + ".js").equals(file)) {
                return renderSpider(site);
            }
        }
        return null;
    }

    private record BridgeSite(String key, String name, String api) {
    }

    /**
     * OpenCAT 单文件适配器(零 import:HTTP 走宿主全局 req(custom.js ensureCatGlobals 注入),
     * 无网络兜底 fetch;custom.js 的同步磁盘缓存层也能装载)。五动作映射 T4 契约:
     * home ?filter=true / category ?ac=detail&t&pg&ext=base64UrlSafe(JSON) / detail ?ac=detail&ids
     * (逐元素 encodeURIComponent 后逗号连接)/ play ?play=&flag= / search ?wd=&quick=&pg=。
     * 响应透传;play 补 header→headers 规范化(cat 生态惯例是 headers,后端是 header)。
     * 确定性渲染:同输入同输出(md5 指纹稳定,bundle 磁盘缓存命中零网络)。
     */
    private String renderSpider(BridgeSite site) {
        String api = objectMapper.valueToTree(site.api()).toString();
        String key = objectMapper.valueToTree(site.key()).toString();
        return """
                // Auto-generated by alist-tvbox (T4 bridge). Do not edit.
                var API = %s;
                var SITE = %s;

                function enc(value) {
                    return encodeURIComponent(String(value == null ? '' : value));
                }

                function b64url(str) {
                    var b = Buffer.from(str, 'utf8').toString('base64');
                    while (b.endsWith('=')) b = b.substring(0, b.length - 1);
                    b = b.split('+').join('-').split('/').join('_');
                    return b;
                }

                async function httpGet(url) {
                    if (typeof req === 'function') {
                        var res = await req(url, {timeout: 20000});
                        if (!res) throw new Error('empty response');
                        if (res.status >= 400) throw new Error('http ' + res.status);
                        return JSON.parse(res.content);
                    }
                    if (typeof fetch === 'function') {
                        var resp = await fetch(url);
                        if (!resp.ok) throw new Error('http ' + resp.status);
                        return await resp.json();
                    }
                    throw new Error('no http client');
                }

                function __jsEvalReturn() {
                    return {
                        init: async function () {
                            return {};
                        },
                        home: async function () {
                            try {
                                return await httpGet(API + '?filter=true');
                            } catch (e) {
                                return {class: [], list: []};
                            }
                        },
                        homeVod: async function () {
                            try {
                                return await httpGet(API + '?filter=true');
                            } catch (e) {
                                return {list: []};
                            }
                        },
                        category: async function (tid, page, filter, extend) {
                            try {
                                var url = API + '?ac=detail&t=' + enc(tid) + '&pg=' + (page || 1);
                                if (extend && Object.keys(extend).length) url += '&ext=' + b64url(JSON.stringify(extend));
                                return await httpGet(url);
                            } catch (e) {
                                return {page: 1, pagecount: 1, limit: 0, total: 0, list: []};
                            }
                        },
                        detail: async function (ids) {
                            try {
                                var arr = Array.isArray(ids) ? ids : [ids];
                                return await httpGet(API + '?ac=detail&ids=' + arr.map(enc).join(','));
                            } catch (e) {
                                return {list: []};
                            }
                        },
                        play: async function (flag, id, flags) {
                            var data;
                            try {
                                data = await httpGet(API + '?play=' + enc(id) + '&flag=' + enc(flag));
                            } catch (e) {
                                return {parse: 0, url: '', msg: SITE + ' T4 play failed: ' + (e && e.message)};
                            }
                            if (data && data.headers === undefined && data.header !== undefined) {
                                var h = data.header;
                                if (typeof h === 'string') {
                                    try {
                                        h = JSON.parse(h);
                                    } catch (e2) {
                                        h = null;
                                    }
                                }
                                if (h && typeof h === 'object') data.headers = h;
                            }
                            return data;
                        },
                        search: async function (wd, quick, page) {
                            try {
                                return await httpGet(API + '?wd=' + enc(wd) + '&quick=' + (quick ? 1 : 0) + '&pg=' + (page || 1));
                            } catch (e) {
                                return {list: []};
                            }
                        },
                    };
                }

                export { __jsEvalReturn };
                """.formatted(api, key);
    }
}
