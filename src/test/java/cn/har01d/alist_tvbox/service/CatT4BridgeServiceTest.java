package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 猫影视 T4 桥:清单合并视图(用户上传优先)+ 零 import OpenCAT 适配器按需渲染。
 * 契约见 docs/t4-to-cat-node-bridge-assessment.md §4。
 */
@ExtendWith(MockitoExtension.class)
class CatT4BridgeServiceTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private SubscriptionService subscriptionService;
    @Mock
    private CatPackageService catPackageService;
    @Mock
    private PluginWorkerService pluginWorkerService;

    private AppProperties appProperties;
    private CatT4BridgeService service;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        service = new CatT4BridgeService(subscriptionService, catPackageService, pluginWorkerService,
                objectMapper, appProperties);
    }

    private static Map<String, Object> site(String key, String name, String api) {
        Map<String, Object> site = new LinkedHashMap<>();
        site.put("key", key);
        site.put("name", name);
        site.put("type", 4);
        site.put("api", api);
        return site;
    }

    private void stubSites(Map<String, Object>... sites) {
        lenient().when(pluginWorkerService.isAvailable()).thenReturn(true);
        lenient().when(subscriptionService.t4SitesForCat("Harold", true)).thenReturn(List.of(sites));
    }

    private JsonNode entry(JsonNode manifest, String key) {
        for (JsonNode node : manifest) {
            if (key.equals(node.path("key").asText())) {
                return node;
            }
        }
        return null;
    }

    @Test
    void disabledSwitchServesNothing() {
        appProperties.setCatT4Enabled(false);
        assertNull(service.serve("Harold", "custom/spiders.json"));
        assertNull(service.serve("Harold", "custom/t4_YouTube.js"));
    }

    @Test
    void blankTokenServesNothing() {
        assertNull(service.serve("", "custom/spiders.json"));
        assertNull(service.serve(null, "custom/spiders.json"));
    }

    @Test
    void noGeneratedSitesFallsBackToDiskBehavior() {
        when(pluginWorkerService.isAvailable()).thenReturn(true);
        when(subscriptionService.t4SitesForCat("Harold", true)).thenReturn(List.of());
        // 无生成产出 → null 交回常规磁盘分发(清单缺失即 404,与现状一致)
        assertNull(service.serve("Harold", "custom/spiders.json"));
    }

    @Test
    void manifestAppendsGeneratedEntries() throws Exception {
        stubSites(
                site("csp_Media", "我的追剧", "http://atv.example/t4/Harold/v/Media"),
                site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"),
                site("plugin-9", "玩偶", "http://atv.example/t4/Harold/v/plugin-9"));
        when(catPackageService.readCustomManifest()).thenReturn(objectMapper.createArrayNode());

        JsonNode manifest = objectMapper.readTree(service.serve("Harold", "custom/spiders.json"));

        // 14 个内置源已由 bundle 原生爬虫覆盖,默认跳过(仅 YouTube 例外);插件源全转
        assertEquals(2, manifest.size());
        assertNull(entry(manifest, "t4_Media"));
        JsonNode youtube = entry(manifest, "t4_YouTube");
        assertEquals("YouTube", youtube.path("name").asText());
        assertEquals(0, youtube.path("type").asInt());
        assertEquals("t4_YouTube.js", youtube.path("file").asText());
        assertTrue(youtube.path("md5").asText().matches("[0-9a-f]{32}"));
        JsonNode plugin = entry(manifest, "t4_plugin-9");
        assertEquals("玩偶", plugin.path("name").asText());
        assertEquals("t4_plugin-9.js", plugin.path("file").asText());
    }

    @Test
    void manifestDiskKeyAndFileTakePrecedence() throws Exception {
        stubSites(
                site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"),
                site("plugin-9", "玩偶", "http://atv.example/t4/Harold/v/plugin-9"));
        ArrayNode disk = objectMapper.createArrayNode();
        // key 冲突:用户上传的同名爬虫优先,生成条目让位
        disk.addObject().put("key", "t4_plugin-9").put("name", "我的玩偶").put("type", 0).put("file", "plugin-9.js");
        // file 冲突(不同 key 占了同名文件):同样让位
        disk.addObject().put("key", "other").put("name", "other").put("type", 0).put("file", "t4_YouTube.js");
        when(catPackageService.readCustomManifest()).thenReturn(disk);

        JsonNode manifest = objectMapper.readTree(service.serve("Harold", "custom/spiders.json"));

        assertEquals(2, manifest.size());
        assertEquals("我的玩偶", entry(manifest, "t4_plugin-9").path("name").asText());
        assertNull(entry(manifest, "t4_YouTube"));
        assertEquals("other", entry(manifest, "other").path("key").asText());
    }

    @Test
    void manifestMergesWithDiskEntries() throws Exception {
        stubSites(site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"));
        ArrayNode disk = objectMapper.createArrayNode();
        disk.addObject().put("key", "wogg").put("name", "玩偶哥哥").put("type", 0).put("file", "wogg.js").put("md5", "x");
        when(catPackageService.readCustomManifest()).thenReturn(disk);

        JsonNode manifest = objectMapper.readTree(service.serve("Harold", "custom/spiders.json"));

        assertEquals(2, manifest.size());
        assertEquals("玩偶哥哥", entry(manifest, "wogg").path("name").asText());
        assertEquals("t4_YouTube.js", entry(manifest, "t4_YouTube").path("file").asText());
    }

    @Test
    void manifestIsDeterministicForCacheFingerprint() throws Exception {
        stubSites(site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"));
        when(catPackageService.readCustomManifest()).thenReturn(objectMapper.createArrayNode());

        assertEquals(service.serve("Harold", "custom/spiders.json"), service.serve("Harold", "custom/spiders.json"));
    }

    @Test
    void spiderFileRenderedOnDemand() throws Exception {
        stubSites(site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"));
        when(catPackageService.readCustomManifest()).thenReturn(objectMapper.createArrayNode());
        when(catPackageService.fileExists("custom/t4_YouTube.js")).thenReturn(false);

        String spider = service.serve("Harold", "custom/t4_YouTube.js");
        // OpenCAT 单文件契约:__jsEvalReturn 导出、零 import(同步磁盘缓存层可装载)
        assertTrue(spider.contains("function __jsEvalReturn"));
        assertTrue(spider.contains("export { __jsEvalReturn }"));
        assertFalse(spider.contains("import "));
        // 五动作映射
        assertTrue(spider.contains("var API = \"http://atv.example/t4/Harold/v/YouTube\""));
        assertTrue(spider.contains("?filter=true"));
        assertTrue(spider.contains("?ac=detail&t=' + enc(tid)"));
        assertTrue(spider.contains("?ac=detail&ids=' + arr.map(enc).join(',')"));
        assertTrue(spider.contains("?play=' + enc(id) + '&flag=' + enc(flag)"));
        assertTrue(spider.contains("?wd=' + enc(wd)"));
        // header → headers 规范化(cat 生态惯例 headers,后端 header)
        assertTrue(spider.contains("data.headers"));
        // 清单 md5 指纹与渲染内容一致(bundle 磁盘缓存失效契约)
        JsonNode manifest = objectMapper.readTree(service.serve("Harold", "custom/spiders.json"));
        assertEquals(Utils.md5(spider), entry(manifest, "t4_YouTube").path("md5").asText());
    }

    @Test
    void spiderDiskFileTakesPrecedence() {
        when(catPackageService.fileExists("custom/t4_YouTube.js")).thenReturn(true);
        assertNull(service.serve("Harold", "custom/t4_YouTube.js"));
    }

    @Test
    void spiderUnknownKeyFallsBack() {
        stubSites(site("csp_YouTube", "YouTube", "http://atv.example/t4/Harold/v/YouTube"));
        when(catPackageService.fileExists("custom/t4_nope.js")).thenReturn(false);
        assertNull(service.serve("Harold", "custom/t4_nope.js"));
    }

    @Test
    void otherNodeFilesUntouched() {
        assertNull(service.serve("Harold", "index.config.js"));
        assertNull(service.serve("Harold", "lib/cat.js"));
        assertNull(service.serve("Harold", "custom/wogg.js"));
    }
}
