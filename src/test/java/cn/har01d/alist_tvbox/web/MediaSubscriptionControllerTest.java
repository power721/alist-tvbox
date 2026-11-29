package cn.har01d.alist_tvbox.web;

import cn.har01d.alist_tvbox.config.RestErrorHandler;
import cn.har01d.alist_tvbox.dto.PanLianAccountStatus;
import cn.har01d.alist_tvbox.dto.SiteCredentialCheckRequest;
import cn.har01d.alist_tvbox.dto.SiteCredentialCheckResult;
import cn.har01d.alist_tvbox.dto.WanouDomainStatus;
import cn.har01d.alist_tvbox.dto.WanouSiteStatus;
import cn.har01d.alist_tvbox.service.MediaSubscriptionCheckService;
import cn.har01d.alist_tvbox.service.MediaSubscriptionService;
import cn.har01d.alist_tvbox.service.MediaSubscriptionTransferService;
import cn.har01d.alist_tvbox.service.PianDanService;
import cn.har01d.alist_tvbox.service.sitesearch.GuanYingSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.KuafuSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.JyingSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.Pan123CommunitySearchService;
import cn.har01d.alist_tvbox.service.sitesearch.PanLianSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.WanouSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.WoniuSearchService;
import cn.har01d.alist_tvbox.service.sitesearch.ZhenCangSearchService;
import cn.har01d.alist_tvbox.tvbox.Category;
import cn.har01d.alist_tvbox.tvbox.CategoryList;
import cn.har01d.alist_tvbox.tvbox.MovieDetail;
import cn.har01d.alist_tvbox.tvbox.MovieList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 片单追更管理端代理端点:免 vod token(登录态鉴权),ac 固定 web(豆瓣封面 /images 代理)。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MediaSubscriptionControllerTest {
    @Mock
    private MediaSubscriptionService subscriptionService;
    @Mock
    private MediaSubscriptionCheckService checkService;
    @Mock
    private MediaSubscriptionTransferService transferService;
    @Mock
    private PianDanService pianDanService;
    @Mock
    private PanLianSearchService panLianSearchService;
    @Mock
    private WoniuSearchService woniuSearchService;
    @Mock
    private GuanYingSearchService guanYingSearchService;
    @Mock
    private ZhenCangSearchService zhenCangSearchService;
    @Mock
    private Pan123CommunitySearchService pan123CommunitySearchService;
    @Mock
    private KuafuSearchService kuafuSearchService;
    @Mock
    private JyingSearchService jyingSearchService;
    @Mock
    private WanouSearchService wanouSearchService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new MediaSubscriptionController(subscriptionService, checkService, transferService, pianDanService,
                                panLianSearchService, woniuSearchService, guanYingSearchService, zhenCangSearchService,
                                pan123CommunitySearchService, kuafuSearchService, jyingSearchService,
                                wanouSearchService))
                .setControllerAdvice(new RestErrorHandler())
                .build();
    }

    @Test
    void wanouDomainStatusReturnsProbeSnapshot() throws Exception {
        when(wanouSearchService.domainStatusDtos()).thenReturn(List.of(
                new WanouSiteStatus("muou", "木偶", true, "https://www.muou.asia", "直连", List.of(
                        new WanouDomainStatus("https://www.muou.asia", true, 320, null),
                        new WanouDomainStatus("https://www.muou.site", false, 8000, "HTTP 504")))));

        mockMvc.perform(get("/api/media-subscriptions/wanou/domains"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].siteId").value("muou"))
                .andExpect(jsonPath("$[0].siteName").value("木偶"))
                .andExpect(jsonPath("$[0].ok").value(true))
                .andExpect(jsonPath("$[0].bestUrl").value("https://www.muou.asia"))
                .andExpect(jsonPath("$[0].accessMode").value("直连"))
                .andExpect(jsonPath("$[0].domains[0].url").value("https://www.muou.asia"))
                .andExpect(jsonPath("$[0].domains[0].latencyMs").value(320))
                .andExpect(jsonPath("$[0].domains[1].error").value("HTTP 504"));
    }

    @Test
    void wanouDomainProbeTriggersFullProbeThenReturnsResult() throws Exception {
        when(wanouSearchService.domainStatusDtos()).thenReturn(List.of(
                new WanouSiteStatus("wanou", "玩偶", false, null, "都可", List.of())));

        mockMvc.perform(post("/api/media-subscriptions/wanou/domains/probe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].siteId").value("wanou"))
                .andExpect(jsonPath("$[0].ok").value(false));

        verify(wanouSearchService).probeAllDomains();
    }

    @Test
    void panlianAccountsDelegatesToService() throws Exception {
        when(panLianSearchService.accountStatuses()).thenReturn(List.of(
                new PanLianAccountStatus("u1@x.com", "moon", "3876534218@qq.com", false,
                        "ok", null, false, true, 20, 49, 50, 1)));

        mockMvc.perform(get("/api/media-subscriptions/panlian/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].identity").value("u1@x.com"))
                .andExpect(jsonPath("$[0].username").value("moon"))
                .andExpect(jsonPath("$[0].quotaRemaining").value(49))
                .andExpect(jsonPath("$[0].quotaLimit").value(50))
                .andExpect(jsonPath("$[0].checkinDone").value(true))
                .andExpect(jsonPath("$[0].checkinBonus").value(20));
        verify(panLianSearchService).accountStatuses();
    }

    @Test
    void siteCredentialCheckDispatchesBySite() throws Exception {
        when(kuafuSearchService.checkCredential(any(SiteCredentialCheckRequest.class))).thenReturn(
                new SiteCredentialCheckResult("kuafu", true, "Cookie 有效(登录态正常)"));

        mockMvc.perform(post("/api/media-subscriptions/site-credentials/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"site\":\"kuafu\",\"cookie\":\"bbs_sid=x; bbs_token=y\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.site").value("kuafu"))
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.message").value("Cookie 有效(登录态正常)"));
        ArgumentCaptor<SiteCredentialCheckRequest> captor = ArgumentCaptor.forClass(SiteCredentialCheckRequest.class);
        verify(kuafuSearchService).checkCredential(captor.capture());
        assertEquals("kuafu", captor.getValue().site());
        assertEquals("bbs_sid=x; bbs_token=y", captor.getValue().cookie());
    }

    @Test
    void siteCredentialCheckPassesAccountFields() throws Exception {
        when(woniuSearchService.checkCredential(any(SiteCredentialCheckRequest.class))).thenReturn(
                new SiteCredentialCheckResult("woniu", true, "账号密码可用(已登录并保存会话)"));

        mockMvc.perform(post("/api/media-subscriptions/site-credentials/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"site\":\"woniu\",\"username\":\"u1\",\"password\":\"pw\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
        ArgumentCaptor<SiteCredentialCheckRequest> captor = ArgumentCaptor.forClass(SiteCredentialCheckRequest.class);
        verify(woniuSearchService).checkCredential(captor.capture());
        assertEquals("u1", captor.getValue().username());
        assertEquals("pw", captor.getValue().password());
    }

    @Test
    void siteCredentialCheckRejectsUnknownSite() throws Exception {
        mockMvc.perform(post("/api/media-subscriptions/site-credentials/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"site\":\"nope\",\"cookie\":\"x=1\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void siteCredentialCheckRejectsEmptyCredentials() throws Exception {
        mockMvc.perform(post("/api/media-subscriptions/site-credentials/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"site\":\"kuafu\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void navigationCategoriesDelegatesToPianDan() throws Exception {
        CategoryList categoryList = new CategoryList();
        Category category = new Category();
        category.setType_id("douban:hot_tv");
        category.setType_name("豆瓣·热门电视");
        categoryList.getCategories().add(category);
        when(pianDanService.subscriptionCategory()).thenReturn(categoryList);

        mockMvc.perform(get("/api/media-subscriptions/navigation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.class[0].type_id").value("douban:hot_tv"))
                .andExpect(jsonPath("$.class[0].type_name").value("豆瓣·热门电视"));
    }

    @Test
    void navigationListFixesAcToWeb() throws Exception {
        MovieList movieList = new MovieList();
        MovieDetail detail = new MovieDetail();
        detail.setVod_id("tmdb:tv:42");
        detail.setVod_name("测试剧");
        movieList.setList(List.of(detail));
        when(pianDanService.list(eq("tmdb:tv_popular"), eq("web"), eq(1), eq(24), any())).thenReturn(movieList);

        mockMvc.perform(get("/api/media-subscriptions/navigation/list")
                        .param("t", "tmdb:tv_popular").param("pg", "1").param("size", "24"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.list[0].vod_id").value("tmdb:tv:42"));

        verify(pianDanService).list(eq("tmdb:tv_popular"), eq("web"), eq(1), eq(24), any());
    }

    @Test
    void navigationListPassesFiltersAsQueryParams() throws Exception {
        when(pianDanService.list(any(), any(), eq(2), eq(24), any())).thenReturn(new MovieList());

        mockMvc.perform(get("/api/media-subscriptions/navigation/list")
                        .param("t", "tmdb:discover_tv").param("pg", "2").param("with_origin_country", "JP"))
                .andExpect(status().isOk());

        verify(pianDanService).list(eq("tmdb:discover_tv"), eq("web"), eq(2), eq(24),
                eq(Map.of("t", "tmdb:discover_tv", "pg", "2", "with_origin_country", "JP")));
    }

    @Test
    void navigationListProxiesTmdbCoverWithoutPollutingCache() throws Exception {
        // 线上形态:TMDB 榜单条目封面是 image.tmdb.org 绝对地址,网页直连被墙 → /images 代理;
        // listCache 共享实例不得被改写
        MovieDetail cached = new MovieDetail();
        cached.setVod_id("tmdb:tv:42");
        cached.setVod_name("测试剧");
        cached.setVod_pic("https://image.tmdb.org/t/p/w500/abc.jpg");
        MovieList movieList = new MovieList();
        movieList.setList(java.util.List.of(cached));
        when(pianDanService.list(any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn(movieList);
        when(subscriptionService.proxiedCover(any())).thenAnswer(invocation -> {
            String cover = invocation.getArgument(0);
            if (cover == null || !cover.startsWith("http")) {
                return cover;
            }
            return "/images?url=" + java.net.URLEncoder.encode(cover, java.nio.charset.StandardCharsets.UTF_8);
        });

        mockMvc.perform(get("/api/media-subscriptions/navigation/list").param("t", "tmdb:tv_popular"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.list[0].vod_pic")
                        .value("/images?url=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw500%2Fabc.jpg"));

        org.junit.jupiter.api.Assertions.assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", cached.getVod_pic());
    }

    @Test
    void navigationDetailTmdbProxiesCoverWithoutPollutingCache() throws Exception {
        MovieDetail cached = new MovieDetail();
        cached.setVod_id("tmdb:tv:42");
        cached.setVod_name("测试剧");
        cached.setVod_pic("https://image.tmdb.org/t/p/w500/abc.jpg");
        cached.setVod_content("剧情简介");
        cached.setExt(List.of(1, 2));
        when(pianDanService.tmdbDetail("tv", 42)).thenReturn(cached);
        when(subscriptionService.proxiedCover(any())).thenAnswer(invocation -> {
            String cover = invocation.getArgument(0);
            if (cover == null || !cover.startsWith("http")) {
                return cover;
            }
            return "/images?url=" + java.net.URLEncoder.encode(cover, java.nio.charset.StandardCharsets.UTF_8);
        });

        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "tmdb:tv:42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vod_name").value("测试剧"))
                .andExpect(jsonPath("$.vod_pic").value("/images?url=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw500%2Fabc.jpg"))
                .andExpect(jsonPath("$.vod_content").value("剧情简介"))
                .andExpect(jsonPath("$.ext[0]").value(1))
                .andExpect(jsonPath("$.ext[1]").value(2));

        // 共享缓存实例不得被改写:tmdbDetail 命中缓存返回同一对象
        org.junit.jupiter.api.Assertions.assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", cached.getVod_pic());
    }

    @Test
    void navigationDetailDoubanLocalHit() throws Exception {
        MovieDetail local = new MovieDetail();
        local.setVod_name("测试剧");
        local.setVod_pic("https://img9.doubanio.com/x.jpg");
        local.setVod_director("导演甲");
        local.setVod_actor("演员甲 / 演员乙");
        when(subscriptionService.localDoubanDetail("测试剧", 2024)).thenReturn(local);
        when(subscriptionService.proxiedCover("https://img9.doubanio.com/x.jpg"))
                .thenReturn("/images?url=https%3A%2F%2Fimg9.doubanio.com%2Fx.jpg");

        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "s:测试剧@2024"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vod_id").value("s:测试剧@2024"))
                .andExpect(jsonPath("$.vod_name").value("测试剧"))
                .andExpect(jsonPath("$.vod_pic").value("/images?url=https%3A%2F%2Fimg9.doubanio.com%2Fx.jpg"))
                .andExpect(jsonPath("$.vod_director").value("导演甲"))
                .andExpect(jsonPath("$.vod_actor").value("演员甲 / 演员乙"));
    }

    @Test
    void navigationDetailDoubanLocalMissFallsBackToTitleOnly() throws Exception {
        when(subscriptionService.localDoubanDetail("冷门剧", null)).thenReturn(null);

        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "s:冷门剧"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vod_id").value("s:冷门剧"))
                .andExpect(jsonPath("$.vod_name").value("冷门剧"))
                .andExpect(jsonPath("$.vod_content").value(""));
    }

    @Test
    void navigationDetailDoubanSubjectIdLocalFirstThenOnline() throws Exception {
        // db:{id}:本地库 id 直取优先
        MovieDetail local = new MovieDetail();
        local.setVod_name("榜单剧");
        local.setVod_pic("https://img9.doubanio.com/x.jpg");
        local.setVod_director("导演甲");
        when(subscriptionService.localDoubanDetailById(36155031)).thenReturn(local);
        when(subscriptionService.proxiedCover("https://img9.doubanio.com/x.jpg"))
                .thenReturn("/images?url=https%3A%2F%2Fimg9.doubanio.com%2Fx.jpg");
        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "db:36155031"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vod_id").value("db:36155031"))
                .andExpect(jsonPath("$.vod_name").value("榜单剧"))
                .andExpect(jsonPath("$.vod_director").value("导演甲"))
                .andExpect(jsonPath("$.vod_pic").value("/images?url=https%3A%2F%2Fimg9.doubanio.com%2Fx.jpg"));

        // 本地 miss:回落 rexxar 在线解析(短缓存实例拷贝)
        MovieDetail online = new MovieDetail();
        online.setVod_id("db:2222");
        online.setVod_name("冷门新片");
        online.setVod_content("在线简介");
        when(subscriptionService.localDoubanDetailById(2222)).thenReturn(null);
        when(pianDanService.doubanSubjectDetail(2222)).thenReturn(online);
        when(subscriptionService.proxiedCover(null)).thenReturn(null);
        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "db:2222"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vod_id").value("db:2222"))
                .andExpect(jsonPath("$.vod_name").value("冷门新片"))
                .andExpect(jsonPath("$.vod_content").value("在线简介"));

        // 两级都 miss:400
        when(subscriptionService.localDoubanDetailById(3333)).thenReturn(null);
        when(pianDanService.doubanSubjectDetail(3333)).thenReturn(null);
        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "db:3333"))
                .andExpect(status().isBadRequest());

        // 格式非法:400
        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "db:notanumber"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void navigationDetailRejectsUnknownId() throws Exception {
        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "msubep-1-2"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/media-subscriptions/navigation/detail").param("id", "tmdb:tv:notanumber"))
                .andExpect(status().isBadRequest());
    }
}
