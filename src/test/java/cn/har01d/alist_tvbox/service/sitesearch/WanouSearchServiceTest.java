package cn.har01d.alist_tvbox.service.sitesearch;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.dto.tg.Message;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 玩偶聚合搜索源:卡片/详情解析、盘型识别、域名 failover 与粘滞、监控域名刷新、跨站去重。
 */
class WanouSearchServiceTest {

    private static final String SEARCH_HTML = """
            <html><body><div class="module-items">
              <div class="module-search-item">
                <a class="video-serial" href="/voddetail/1.html" title="难哄4K"></a>
                <div class="module-item-pic"><img alt="难哄" data-src="/pic/1.jpg"></div>
                <div class="module-item-text">全40集 夸克</div>
              </div>
              <div class="module-search-item">
                <a class="video-serial" href="/voddetail/1.html" title="难哄重复卡片"></a>
              </div>
              <div class="module-search-item">
                <a href="/voddetail/2.html"></a>
              </div>
              <div class="module-search-item">
                <a class="video-serial" href="/voddetail/3.html" title="难哄剧场版"></a>
                <div class="module-item-text">1080P</div>
              </div>
            </div></body></html>
            """;

    private static final String DETAIL_HTML = """
            <html><body>
              <div class="module-row-info"><p>https://pan.quark.cn/s/abc123 提取码：x7kp</p></div>
              <div class="module-row-info"><p>hhttps://pan.baidu.com/s/1AbCdEfGhIjKlMnOpQrStU</p></div>
              <div class="module-row-info"><p>本资源由站长整理</p></div>
              <div class="module-row-info"><p>https://www.123pan.com/s/xyz-def?pwd=1a2b</p></div>
            </body></html>
            """;

    private static final String HUAJUAN_SEARCH_HTML = """
            <html><body><div class="module-items">
              <a class="module-card-item-poster" href="/voddetail/9.html" title="难哄完整版">
                <img alt="难哄" data-src="/pic/9.jpg"><div class="module-item-note">全40集 夸克</div>
              </a>
              <a class="module-card-item-poster" href="/voddetail/10.html"></a>
            </div></body></html>
            """;

    private static final String HUAJUAN_DETAIL_HTML = """
            <html><body>
              <div class="down-card-url">https://pan.quark.cn/s/hj001 提取码：hj45</div>
              <div class="down-card-url">磁力文本无链接被忽略</div>
            </body></html>
            """;

    private static AppProperties props() {
        AppProperties props = new AppProperties();
        props.getSubscription().setWanouMonitorUrl("");
        return props;
    }

    @Test
    void monitorUrlDefaultsToPanSiteMonitor() {
        // 默认启用 pan-site-monitor(2026-11-29 恢复更新后回填默认值):非全量数据按站合并,
        // 缺失站种子原样、下发与种子并集、死域名垫底留复活;置空即休眠(零请求)
        assertEquals("https://pan-site-monitor.douer.me/api/data",
                new AppProperties().getSubscription().getWanouMonitorUrl());
    }

    @Test
    void normalizeTitleStripsNoise() {
        assertEquals("难哄", WanouSearchService.normalizeTitle(" 难哄4K "));
        assertEquals("斗罗大陆", WanouSearchService.normalizeTitle("斗罗大陆·1080P（木偶）"));
        assertEquals("thelastofus", WanouSearchService.normalizeTitle("The.Last.of.Us"));
    }

    @Test
    void matchKeywordToleratesSeasonAndQualityMarkers() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        assertTrue(service.matchKeyword("难哄4K", "难哄"));
        assertTrue(service.matchKeyword("斗罗大陆2绝世唐门", "斗罗大陆 第二季"));
        assertTrue(service.matchKeyword("难哄", "难哄 第12集 更新至12集"));
        assertTrue(service.matchKeyword("难哄(2025)", "难哄 2025"));
    }

    @Test
    void parseSearchCards() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        List<WanouSearchService.Card> cards = service.parseSearchCards(WanouSearchService.siteById("muou"), SEARCH_HTML);
        // 重复 href 去重、无标题卡片跳过
        assertEquals(2, cards.size());
        assertEquals("/voddetail/1.html", cards.get(0).href());
        assertEquals("难哄4K", cards.get(0).title());
        assertEquals("全40集 夸克", cards.get(0).remarks());
        // 无 video-serial@title 时回退 img@alt
        assertEquals("难哄", service.parseSearchCards(WanouSearchService.siteById("muou"), """
                <div class="module-search-item"><a href="/voddetail/1.html"></a>
                <img alt="难哄"><div class="module-item-text">HD</div></div>
                """).get(0).title());
    }

    @Test
    void parseSearchCardsPosterShape() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        List<WanouSearchService.Card> cards =
                service.parseSearchCards(WanouSearchService.siteById("huajuan"), HUAJUAN_SEARCH_HTML);
        // 花卷海报卡片:链接在卡片节点自身、标题 img@alt 优先于 a@title、备注走 module-item-note
        assertEquals(1, cards.size());
        assertEquals("/voddetail/9.html", cards.get(0).href());
        assertEquals("难哄", cards.get(0).title());
        assertEquals("全40集 夸克", cards.get(0).remarks());
    }

    @Test
    void parseDetailPanUrlsStandard() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        List<String> urls = service.parseDetailPanUrls(WanouSearchService.siteById("muou"), DETAIL_HTML);
        assertEquals(3, urls.size());
        assertEquals("https://pan.quark.cn/s/abc123?password=x7kp", urls.get(0));
        // hhttps:// 复制瑕疵修正
        assertEquals("https://pan.baidu.com/s/1AbCdEfGhIjKlMnOpQrStU", urls.get(1));
        // 已带 pwd 参数不再追加 password
        assertEquals("https://www.123pan.com/s/xyz-def?pwd=1a2b", urls.get(2));
        assertEquals("5", Message.parseType(urls.get(0)));
        assertEquals("10", Message.parseType(urls.get(1)));
        assertEquals("3", Message.parseType(urls.get(2)));
    }

    @Test
    void parseDetailPanUrlsDownCard() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        List<String> urls = service.parseDetailPanUrls(WanouSearchService.siteById("huajuan"), HUAJUAN_DETAIL_HTML);
        assertEquals(1, urls.size());
        assertEquals("https://pan.quark.cn/s/hj001?password=hj45", urls.get(0));
        assertEquals("5", Message.parseType(urls.get(0)));
    }

    @Test
    void parseDetailPanUrlsRowInfoShape() {
        // 欧歌/虎斑详情形状:分享链接在 module-row-info 容器文本自身(标准站是其下 p)
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper());
        List<String> urls = service.parseDetailPanUrls(WanouSearchService.siteById("ouge"), """
                <html><body>
                  <div class="module-row-info">https://pan.quark.cn/s/og001 提取码：8xk2</div>
                  <div class="module-row-info">https://www.123pan.com/s/og-123</div>
                </body></html>
                """);
        assertEquals(2, urls.size());
        assertEquals("https://pan.quark.cn/s/og001?password=8xk2", urls.get(0));
        assertEquals("https://www.123pan.com/s/og-123", urls.get(1));
        // 虎斑同形状(detailPanCss 同为 .module-row-info)
        assertEquals(1, service.parseDetailPanUrls(WanouSearchService.siteById("hban"), """
                <div class="module-row-info">https://pan.baidu.com/s/1HbAn001</div>
                """).size());
    }

    @Test
    void failoverSkipsDeadDomainAndSticksToWinner() throws IOException {
        List<String> calls = new ArrayList<>();
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper()) {
            @Override
            protected String fetch(String url, int timeoutSeconds) throws IOException {
                calls.add(url);
                if (url.startsWith("https://www.muoua.top")) {
                    return "<html>ok</html>";
                }
                throw new IOException("boom");
            }
        };
        WanouSearchService.Site muou = WanouSearchService.siteById("muou");
        assertEquals("<html>ok</html>", service.requestWithFailover(muou, "/index.php/vod/search/page/1/wd/x.html"));
        // 首选域名失败后依次落到后续域名(种子序:333 → 666 → 123 → muoua.top)
        assertTrue(calls.get(0).startsWith("https://333.333291.xyz/"));
        assertTrue(calls.get(2).startsWith("https://123.666291.xyz/"));
        assertTrue(calls.get(3).startsWith("https://www.muoua.top/"));
        // 成功域名粘滞:下一次直接从 muoua.top 起步
        calls.clear();
        service.requestWithFailover(muou, "/index.php/vod/search/page/1/wd/x.html");
        assertTrue(calls.get(0).startsWith("https://www.muoua.top/"));
    }

    @Test
    void monitorRefreshReordersDomains() throws IOException {
        AppProperties props = props();
        props.getSubscription().setWanouMonitorUrl("https://monitor.test/api/data");
        List<String> calls = new ArrayList<>();
        WanouSearchService service = new WanouSearchService(props, new ObjectMapper()) {
            @Override
            protected String fetch(String url, int timeoutSeconds) throws IOException {
                if (url.equals("https://monitor.test/api/data")) {
                    return """
                            {"sites":{"玩偶":{"site_name":"玩偶","status":"success","best_url":"https://fresh1.example","urls":[
                               {"url":"https://fresh1.example","latency":0.1,"has_keyword":true},
                               {"url":"https://dead.example","latency":null,"has_keyword":false,"error_type":"http_error"}]},
                              "木偶":{"site_name":"木偶","status":"success","best_url":"https://og1.example","urls":[
                               {"url":"https://og1.example","latency":0.3,"has_keyword":true}]}}}}
                            """;
                }
                calls.add(url);
                if (url.startsWith("https://fresh1.example")) {
                    return "<html>ok</html>";
                }
                throw new IOException("boom");
            }
        };
        service.refreshDomainsIfNeeded();
        assertEquals("<html>ok</html>",
                service.requestWithFailover(WanouSearchService.siteById("wanou"), "/vodsearch/-------------.html?wd=x&page=1"));
        // 监控可达域名排在静态种子之前,失败域名垫底
        assertEquals("https://fresh1.example/vodsearch/-------------.html?wd=x&page=1", calls.get(0));
    }

    @Test
    void parkedAndCmsPageDetection() {
        // 停放/过期页标记(muou.site 实测形态:200 + DNSPod「域名已过期」停放页)
        assertTrue(WanouSearchService.isParked("<html><body>This domain is expired</body></html>"));
        assertTrue(WanouSearchService.isParked("<title>域名已过期 - DNSPod</title><body>该域名已过期，暂无法访问</body>"));
        assertTrue(WanouSearchService.isParked("<html><body>Domain is for sale - Buy this domain</body></html>"));
        assertFalse(WanouSearchService.isParked("<html><body class=\"module-\">正常站点</body></html>"));
        assertFalse(WanouSearchService.isParked(""));
        // MacCMS 站点特征
        assertTrue(WanouSearchService.hasCmsFeature("<html><div class=\"module-search-item\">card</div></html>"));
        assertTrue(WanouSearchService.hasCmsFeature("<html>/static/js/player/a.js</html>"));
        assertFalse(WanouSearchService.hasCmsFeature("<html><body>hello world 12345</body></html>"));
    }

    @Test
    void searchAggregatesSitesAndDedupesByLink() {
        AppProperties props = props();
        props.getSubscription().setWanouMaxDetailPages(2);
        WanouSearchService service = new WanouSearchService(props, new ObjectMapper()) {
            @Override
            protected String fetch(String url, int timeoutSeconds) throws IOException {
                if (url.startsWith("https://tv.yydsys.top") && url.contains("/vod/search/")) {
                    return SEARCH_HTML;
                }
                if (url.startsWith("https://www.wogg.net") && url.contains("/vodsearch/")) {
                    return """
                            <div class="module-search-item">
                              <a class="video-serial" href="/voddetail/2.html" title="难哄"></a>
                            </div>
                            """;
                }
                if (url.contains("/voddetail/1.html") || url.contains("/voddetail/3.html")) {
                    return DETAIL_HTML;
                }
                if (url.contains("/voddetail/2.html")) {
                    // 与多多站同一分享链接(含提取码,折成相同的 ?password= 串),聚合时应去重
                    return """
                            <div class="module-row-info"><p>https://pan.quark.cn/s/abc123 提取码：x7kp</p></div>
                            """;
                }
                throw new IOException("site down");
            }
        };
        List<Message> messages = service.search("难哄");
        // 多多产出 3 条(夸克/百度/123),玩偶产出同一条夸克链接 → 去重后 3 条;
        // 夸克那条保留站点优先级最高的玩偶
        assertEquals(3, messages.size());
        Message quark = messages.get(0);
        assertEquals("https://pan.quark.cn/s/abc123?password=x7kp", quark.getLink());
        assertEquals("5", quark.getType());
        assertEquals("难哄", quark.getName());
        assertEquals("玩偶", quark.getChannel());
        assertEquals("10", messages.get(1).getType());
        assertEquals("多多", messages.get(1).getChannel());
        assertEquals("3", messages.get(2).getType());
    }

    @Test
    void disabledReturnsEmpty() {
        AppProperties props = props();
        props.getSubscription().setWanouEnabled(false);
        WanouSearchService service = new WanouSearchService(props, new ObjectMapper());
        assertTrue(service.search("难哄").isEmpty());
    }

    @Test
    void cloudflareChallengePageIsFailure() {
        assertTrue(WanouSearchService.isChallenge("challenge", "<html>ok</html>"));
        assertTrue(WanouSearchService.isChallenge(null,
                "<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title>"));
        assertTrue(WanouSearchService.isChallenge(null, "<script src=\"https://challenges.cloudflare.com/turnstile\"></script>"));
        assertTrue(WanouSearchService.isChallenge(null, ""));
        org.junit.jupiter.api.Assertions.assertFalse(WanouSearchService.isChallenge(null,
                "<html><div class=\"module-search-item\">card</div></html>"));
    }

    /** 探测打桩:muou 全部 4 枚种子按 url 分流 —— 延迟各不相同、一枚 HTTP 504、其余域名/站全失败(不发真实网络);
     *  fetch 只认 muoua.top(验证探测重排后搜索第一发即最优域名)。 */
    private static WanouSearchService probeStubService(List<String> fetchCalls) {
        return new WanouSearchService(props(), new ObjectMapper()) {
            @Override
            protected String probeFetch(String url) {
                try {
                    if (url.equals("https://www.muoua.top")) {
                        Thread.sleep(30);
                        return null;
                    }
                    if (url.equals("https://123.666291.xyz")) {
                        Thread.sleep(60);
                        return null;
                    }
                    if (url.equals("https://333.333291.xyz")) {
                        Thread.sleep(120);
                        return null;
                    }
                    if (url.equals("https://666.666291.xyz")) {
                        return "HTTP 504";
                    }
                    return "timeout";
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "interrupted";
                }
            }

            @Override
            protected String fetch(String url, int timeoutSeconds) throws IOException {
                fetchCalls.add(url);
                if (url.startsWith("https://www.muoua.top")) {
                    return "<html>ok</html>";
                }
                throw new IOException("boom");
            }
        };
    }

    @Test
    void probeReordersDomainsByLatencyWithDeadLast() throws IOException {
        List<String> fetchCalls = new ArrayList<>();
        WanouSearchService service = probeStubService(fetchCalls);
        List<WanouSearchService.SiteProbe> probes = service.probeAllDomains();
        // 12 站全部出结果;muou 可达、最优域名 = 延迟最低的 muoua.top
        assertEquals(12, probes.size());
        WanouSearchService.SiteProbe muou = probes.stream()
                .filter(p -> p.siteId().equals("muou")).findFirst().orElseThrow();
        assertTrue(muou.bestUrl() != null && muou.bestUrl().endsWith("muoua.top"));
        // 探测结果按采用优先级排序:可达按延迟升序,不可达垫底(保持种子原相对顺序)
        assertEquals(List.of("https://www.muoua.top", "https://123.666291.xyz",
                "https://333.333291.xyz", "https://666.666291.xyz"),
                muou.domains().stream().map(WanouSearchService.DomainProbe::url).toList());
        assertTrue(muou.domains().get(0).latencyMs() <= muou.domains().get(1).latencyMs());
        assertEquals("HTTP 504", muou.domains().get(3).error());
        // 状态快照与 DTO 形状
        assertEquals(probes.size(), service.domainStatuses().size());
        var dtos = service.domainStatusDtos();
        var muouDto = dtos.stream().filter(d -> d.siteId().equals("muou")).findFirst().orElseThrow();
        assertTrue(muouDto.ok());
        assertTrue(muouDto.bestUrl().endsWith("muoua.top"));
        assertEquals(4, muouDto.domains().size());
        assertTrue(muouDto.domains().get(3).latencyMs() >= 0);
        // 接入方式列(静态运营知识):木偶封国外 IP=直连、至臻 DNS 污染=代理、表哥整体连接失败=未知、其余双路径=都可
        assertEquals(WanouSearchService.ACCESS_DIRECT, muouDto.accessMode());
        assertEquals(WanouSearchService.ACCESS_PROXY,
                dtos.stream().filter(d -> d.siteId().equals("zhizhen")).findFirst().orElseThrow().accessMode());
        assertEquals(WanouSearchService.ACCESS_UNKNOWN,
                dtos.stream().filter(d -> d.siteId().equals("biaoge")).findFirst().orElseThrow().accessMode());
        assertEquals(WanouSearchService.ACCESS_BOTH,
                dtos.stream().filter(d -> d.siteId().equals("wanou")).findFirst().orElseThrow().accessMode());
        // 全域名失败站点:bestUrl=null、ok=false,但域名池保持完整(快映现 5 种子)
        var kuaiying = dtos.stream().filter(d -> d.siteId().equals("kuaiying")).findFirst().orElseThrow();
        assertFalse(kuaiying.ok());
        assertNull(kuaiying.bestUrl());
        assertEquals(5, kuaiying.domains().size());
        // 探测重排后搜索第一发即最优域名(自动采用,零 failover 撞墙)
        assertEquals("<html>ok</html>",
                service.requestWithFailover(WanouSearchService.siteById("muou"),
                        "/index.php/vod/search/page/1/wd/x.html"));
        assertEquals("https://www.muoua.top/index.php/vod/search/page/1/wd/x.html", fetchCalls.get(0));
    }

    @Test
    void probeAllDeadKeepsPoolOrderAndDoesNotThrow() {
        WanouSearchService service = new WanouSearchService(props(), new ObjectMapper()) {
            @Override
            protected String probeFetch(String url) {
                return "timeout";
            }
        };
        List<WanouSearchService.SiteProbe> probes = service.probeAllDomains();
        // 全域名失败:不出异常、每站 bestUrl=null,域名池保持种子原序(等下轮探测或监控下发复活)
        assertTrue(probes.stream().allMatch(p -> p.bestUrl() == null));
        WanouSearchService.SiteProbe wanou = probes.stream()
                .filter(p -> p.siteId().equals("wanou")).findFirst().orElseThrow();
        assertEquals(WanouSearchService.siteById("wanou").seedDomains(),
                wanou.domains().stream().map(WanouSearchService.DomainProbe::url).toList());
    }
}
