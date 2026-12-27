package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.dto.FilterDto;
import cn.har01d.alist_tvbox.dto.NavigationDto;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliChannelItem;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliChannelListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliChannelResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliCoinListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliCollectionItem;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliCollectionResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliFavItemsResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliFavListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliFeedResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliFollowings;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliFollowingsResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliHistoryResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliHistoryResult;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliHotResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliInfo;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliInfoListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliInfoResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliLoginResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliPlay;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliPlayResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliQrCodeResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliRelatedResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliTag;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliTagsResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchInfo;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchInfoResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchPgcResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchPgcResult;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSearchResult;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonArchivesDetail;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonArchivesDetailResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonInfo;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonInfo2;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonInfoList;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonResponse2;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeasonsArchivesListResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeriesArchives;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeriesArchivesResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeriesMeta;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliSeriesMetaResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliTokenResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliV2Info;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliV2InfoResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliWatchLaterResponse;
import cn.har01d.alist_tvbox.dto.bili.BiliBiliWatchLaterResult;
import cn.har01d.alist_tvbox.dto.bili.ChannelArchive;
import cn.har01d.alist_tvbox.dto.bili.ChannelArchives;
import cn.har01d.alist_tvbox.dto.bili.ChannelList;
import cn.har01d.alist_tvbox.dto.bili.CookieData;
import cn.har01d.alist_tvbox.dto.bili.Data;
import cn.har01d.alist_tvbox.dto.bili.FavItem;
import cn.har01d.alist_tvbox.dto.bili.FavItems;
import cn.har01d.alist_tvbox.dto.bili.QrCode;
import cn.har01d.alist_tvbox.dto.bili.QrCodeResult;
import cn.har01d.alist_tvbox.dto.bili.Resp;
import cn.har01d.alist_tvbox.dto.bili.Sub;
import cn.har01d.alist_tvbox.dto.bili.SubtitleData;
import cn.har01d.alist_tvbox.dto.bili.SubtitleDataResponse;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.model.Filter;
import cn.har01d.alist_tvbox.model.FilterValue;
import cn.har01d.alist_tvbox.tvbox.Category;
import cn.har01d.alist_tvbox.tvbox.CategoryList;
import cn.har01d.alist_tvbox.tvbox.MovieDetail;
import cn.har01d.alist_tvbox.tvbox.MovieList;
import cn.har01d.alist_tvbox.util.BiliBiliUtils;
import cn.har01d.alist_tvbox.util.BiliCookieRefreshUtils;
import cn.har01d.alist_tvbox.util.BiliGaiaFingerprintUtils;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.DashUtils;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.exception.NotFoundException;
import cn.har01d.alist_tvbox.live.service.LiveProxyService;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.LoadingCache;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.time.Duration;

import static cn.har01d.alist_tvbox.util.Constants.ALI_SECRET;
import static cn.har01d.alist_tvbox.util.Constants.BILIBILI_CODE;
import static cn.har01d.alist_tvbox.util.Constants.BILIBILI_COOKIE;
import static cn.har01d.alist_tvbox.util.Constants.BILIBILI_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.BILI_BILI;
import static cn.har01d.alist_tvbox.util.Constants.FILE;
import static cn.har01d.alist_tvbox.util.Constants.FOLDER;

@Slf4j
@Service
public class BiliBiliService {
    private static final int VIDEO_DASH = 16;
    private static final int VIDEO_HDR = 64;
    private static final int VIDEO_4K = 128;
    private static final int DOLBY_AUDIO = 256;
    private static final int DOLBY_VIDEO = 512;
    private static final int VIDEO_8K = 1024;
    private static final int VIDEO_AV1 = 2048;
    private static final int FN_VAL = VIDEO_DASH + VIDEO_HDR + VIDEO_4K + DOLBY_AUDIO + DOLBY_VIDEO + VIDEO_8K + VIDEO_AV1;
    private static final String INFO_API = "https://api.bilibili.com/x/web-interface/view?bvid=";
    private static final String TAG_API = "https://api.bilibili.com/x/tag/archive/tags?bvid=";
    private static final String HOT_API = "https://api.bilibili.com/x/web-interface/ranking/v2?type=%s&rid=%d";
    private static final String SEASON_RANK_API = "https://api.bilibili.com/pgc/season/rank/web/list?day=3&season_type=%d";
    private static final String SEASON_API = "https://api.bilibili.com/pgc/season/index/result?st=1&style_id=%s&season_version=-1&spoken_language_type=-1&area=-1&is_finish=%s&copyright=-1&season_status=-1&season_month=-1&year=%s&order=0&sort=0&page=%d&season_type=%s&pagesize=30&type=1";
    private static final String HISTORY_API = "https://api.bilibili.com/x/web-interface/history/cursor?ps=30&type=archive&business=archive&max=%s&view_at=%s";
    private static final String WATCHLATER_API = "https://api.bilibili.com/x/v2/history/toview/web";
    private static final String WATCHLATER_ADD_API = "https://api.bilibili.com/x/v2/history/toview/add";
    private static final String WATCHLATER_DEL_API = "https://api.bilibili.com/x/v2/history/toview/del";
    private static final String PLAY_API1 = "https://api.bilibili.com/pgc/player/web/playurl?avid=%s&cid=%s&ep_id=%s&qn=127&type=&otype=json&fourk=1&fnver=0&fnval=%d"; //dash
    private static final String PLAY_API = "https://api.bilibili.com/x/player/wbi/playurl";
    private static final String PLAY_API_NOT_DASH = "https://api.bilibili.com/x/player/wbi/playurl";
    private static final String PLAY_API2 = "https://api.bilibili.com/pgc/player/web/v2/playurl?avid=%s&cid=%s&qn=127&fnver=0&fnval=4048&fourk=1";
    private static final String PLAYER2 = "https://api.bilibili.com/x/player/wbi/v2";
    private static final String VIDEOSHOT_API = "https://api.bilibili.com/x/player/videoshot?aid=%s&cid=%s&index=1";
    private static final String TOKEN_API = "https://api.bilibili.com/x/player/playurl/token?%said=%d&cid=%d";
    private static final String POPULAR_API = "https://api.bilibili.com/x/web-interface/popular?ps=30&pn=";
    private static final String SEARCH_API = "https://api.bilibili.com/x/web-interface/wbi/search/type?search_type=%s&page_size=50&keyword=%s&order=%s&duration=%s&page=%d&tids=0";
    private static final String NEW_SEARCH_API = "https://api.bilibili.com/x/space/wbi/arc/search";
    private static final String TOP_FEED_API = "https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd";
    private static final String FEED_API = "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/all?timezone_offset=-480&type=video&offset=%s&page=%d&features=itemOpusStyle";
    private static final String CHAN_API = "https://api.bilibili.com/x/web-interface/web/channel/category/channel_arc/list?id=%s&offset=%s";
    public static final String NAV_API = "https://api.bilibili.com/x/web-interface/nav";
    public static final String HEARTBEAT_API = "https://api.bilibili.com/x/click-interface/web/heartbeat";
    private static final String LIKE_API = "https://api.bilibili.com/x/web-interface/archive/like";
    private static final String COIN_ADD_API = "https://api.bilibili.com/x/web-interface/coin/add";
    private static final String FAV_DEAL_API = "https://api.bilibili.com/x/v3/fav/resource/deal";
    private static final String HAS_LIKE_API = "https://api.bilibili.com/x/web-interface/archive/has/like?aid=%s";
    private static final String COINS_API = "https://api.bilibili.com/x/web-interface/archive/coins?aid=%s";
    private static final String FAVOURED_API = "https://api.bilibili.com/x/v2/fav/video/favoured?aid=%s";
    private static final String FAV_FOLDER_API = "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=%s&type=2&rid=%s";
    private static final String FINGER_SPI_API = "https://api.bilibili.com/x/frontend/finger/spi";
    private static final String GAIA_REPORT_API = "https://api.bilibili.com/x/internal/gaia-gateway/ExClimbWuzhi";
    /** TVBox 详情点赞/投币/收藏/稍后再看条目 id 前缀(载荷 aid,条目并入首线路),与追剧 msubstat-/msubcheck- 家族同款形态 */
    public static final String BILI_STAT_PLAY_PREFIX = "bilistat-";
    public static final String BILI_LIKE_PLAY_PREFIX = "bililike-";
    public static final String BILI_COIN_PLAY_PREFIX = "bilicoin-";
    public static final String BILI_FAV_PLAY_PREFIX = "bilifav-";
    public static final String BILI_WATCH_PLAY_PREFIX = "biliwatch-";

    /** @return 播放参数是否为 B站详情动作条目 id(任一动作前缀);新增动作前缀须同步收录。 */
    public static boolean isActionPlayId(String value) {
        if (StringUtils.isBlank(value)) {
            return false;
        }
        return value.startsWith(BILI_STAT_PLAY_PREFIX) || value.startsWith(BILI_LIKE_PLAY_PREFIX)
                || value.startsWith(BILI_COIN_PLAY_PREFIX) || value.startsWith(BILI_FAV_PLAY_PREFIX)
                || value.startsWith(BILI_WATCH_PLAY_PREFIX);
    }
    public static final String RELATED_API = "https://api.bilibili.com/x/web-interface/archive/related?bvid=%s";
    // dynamic/region 已被 B 站下线(-404),改走 newlist:结构同为 data.archives,仅认主分区 rid,且 page.count 恒 0
    public static final String REGION_API = "https://api.bilibili.com/x/web-interface/newlist?ps=%d&rid=%s&pn=%d&type=0";
    // B 站 2026 分区改版撤销的主分区(动物圈/运动/汽车,均 2022 年从生活拆出):newlist 无流,分区内热榜 ranking/v2 仍在
    private static final Set<Integer> RANK_ONLY_REGION_RIDS = Set.of(217, 234, 223);
    public static final String CHANNEL_API = "https://api.bilibili.com/x/web-interface/web/channel/multiple/list?channel_id=%s&sort_type=%s&offset=%s&page_size=30";
    public static final String FAV_API = "https://api.bilibili.com/x/v3/fav/resource/list?media_id=%s&keyword=&order=%s&type=0&tid=0&platform=web&pn=%d&ps=20";
    public static final String FOLLOW_API = "https://api.bilibili.com/x/relation/followings";
    public static final String FOLLOW_LIST_API = "https://api.bilibili.com/x/space/bangumi/follow/list";
    public static final String COIN_LIST_API = "https://api.bilibili.com/x/space/coin/video?vmid=%d";
    public static final String LIKE_LIST_API = "https://api.bilibili.com/x/space/like/video?vmid=%d";
    public static final String COLLECTED_API = "https://api.bilibili.com/x/v3/fav/folder/collected/list?pn=%d&ps=30&up_mid=%d&platform=web&web_location=333.1387";
    public static final String FAV_LIST_API = "https://api.bilibili.com/x/space/fav/season/list?season_id=%s&pn=%d&ps=30&web_location=333.1387";
    public static final String SEASONS_SERIES_LIST_API = "https://api.bilibili.com/x/polymer/web-space/seasons_series_list";
    public static final String SEASON_ARCHIVES_DETAIL_API = "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list";
    public static final String SERIES_ARCHIVES_API = "https://api.bilibili.com/x/series/archives";
    public static final String SERIES_META_API = "https://api.bilibili.com/x/series/series";
    public static final String REPLY_MAIN_API = "https://api.bilibili.com/x/v2/reply/wbi/main";
    public static final String REPLY_REPLY_API = "https://api.bilibili.com/x/v2/reply/reply";
    public static final String REPLY_ACTION_API = "https://api.bilibili.com/x/v2/reply/action";
    public static final String REPLY_ADD_API = "https://api.bilibili.com/x/v2/reply/add";
    public static final String DM_POST_API = "https://api.bilibili.com/x/v2/dm/post";

    private final List<FilterValue> filters1 = Arrays.asList(
            new FilterValue("综合排序", ""),
            new FilterValue("最多播放", "click"),
            new FilterValue("最新发布", "pubdate"),
            new FilterValue("最多弹幕", "dm"),
            new FilterValue("最多收藏️", "stow"),
            new FilterValue("最多评论", "scores")
    );

    private final List<FilterValue> filters3 = Arrays.asList(
            new FilterValue("全部", ""),
            new FilterValue("60分钟以上", "4"),
            new FilterValue("30~60分钟", "3"),
            new FilterValue("10~30分钟", "2"),
            new FilterValue("10分钟以下", "1")
    );

    private final List<FilterValue> filters2 = Arrays.asList(
            new FilterValue("最多播放", "hot"),
            new FilterValue("最新发布", "new")
    );

    private final List<FilterValue> filters4 = Arrays.asList(
            new FilterValue("最近收藏", "mtime"),
            new FilterValue("最多播放", "view"),
            new FilterValue("最新投稿", "pubtime")
    );

    private final List<FilterValue> filters5 = Arrays.asList(
            new FilterValue("全部", "0"),
            new FilterValue("动漫", "1"),
            new FilterValue("游戏", "2"),
            new FilterValue("电竞", "3"),
            new FilterValue("鬼畜", "4"),
            new FilterValue("时尚", "5"),
            new FilterValue("音乐", "6"),
            new FilterValue("科技", "7"),
            new FilterValue("数码", "8"),
            new FilterValue("知识", "9"),
            new FilterValue("动物圈", "10"),
            new FilterValue("美食", "11"),
            new FilterValue("虚拟UP主", "12"),
            new FilterValue("明星", "13"),
            new FilterValue("舞蹈", "14"),
            new FilterValue("生活", "15"),
            new FilterValue("综艺", "16"),
            new FilterValue("电影", "17"),
            new FilterValue("电视剧", "18"),
            new FilterValue("相声", "19"),
            new FilterValue("特摄", "20"),
            new FilterValue("运动", "21"),
            new FilterValue("星海", "22")
    );

    private final List<FilterValue> filters6 = Arrays.asList(
            new FilterValue("最多播放", "click"),
            new FilterValue("最新发布", "pubdate"),
            new FilterValue("最多收藏️", "stow")
    );

    private final List<FilterValue> filters7 = Arrays.asList(
            new FilterValue("全部", "-1"),
            new FilterValue("原创", "10010"),
            new FilterValue("漫画改", "10011"),
            new FilterValue("小说改", "10012"),
            new FilterValue("游戏改", "10013"),
            new FilterValue("特摄", "10102"),
            new FilterValue("布袋戏", "10015"),
            new FilterValue("热血", "10016"),
            new FilterValue("穿越", "10017"),
            new FilterValue("奇幻", "10018"),
            new FilterValue("战斗", "10020"),
            new FilterValue("搞笑", "10021"),
            new FilterValue("日常", "10022"),
            new FilterValue("科幻", "10023"),
            new FilterValue("萌系", "10024"),
            new FilterValue("治愈", "10025"),
            new FilterValue("校园", "10026"),
            new FilterValue("少儿", "10027"),
            new FilterValue("泡面", "10028"),
            new FilterValue("恋爱", "10029"),
            new FilterValue("少女", "10030"),
            new FilterValue("魔法", "10031"),
            new FilterValue("冒险", "10032"),
            new FilterValue("历史", "10033"),
            new FilterValue("架空", "10034"),
            new FilterValue("机战", "10035"),
            new FilterValue("神魔", "10036"),
            new FilterValue("声控", "10037"),
            new FilterValue("运动", "10038"),
            new FilterValue("励志", "10039"),
            new FilterValue("音乐", "10040"),
            new FilterValue("推理", "10041"),
            new FilterValue("社团", "10042"),
            new FilterValue("智斗", "10043"),
            new FilterValue("催泪", "10044"),
            new FilterValue("美食", "10045"),
            new FilterValue("偶像", "10046"),
            new FilterValue("乙女", "10047"),
            new FilterValue("职场", "10048")
    );

    private final List<FilterValue> filters8 = Arrays.asList(
            new FilterValue("全部", "-1"),
            new FilterValue("2023", Utils.encodeUrl("[2023,2024)")),
            new FilterValue("2022", Utils.encodeUrl("[2022,2023)")),
            new FilterValue("2021", Utils.encodeUrl("[2021,2022)")),
            new FilterValue("2020", Utils.encodeUrl("[2020,2021)")),
            new FilterValue("2019", Utils.encodeUrl("[2019,2020)")),
            new FilterValue("2018", Utils.encodeUrl("[2018,2019)")),
            new FilterValue("2017", Utils.encodeUrl("[2017,2018)")),
            new FilterValue("2016", Utils.encodeUrl("[2016,2017)")),
            new FilterValue("2015", Utils.encodeUrl("[2015,2016)")),
            new FilterValue("2010-2014", Utils.encodeUrl("[2010,2015)")),
            new FilterValue("2005-2009", Utils.encodeUrl("[2005,2010)")),
            new FilterValue("2000-2004", Utils.encodeUrl("[2000,2005)")),
            new FilterValue("90年代", Utils.encodeUrl("[1990,2000)")),
            new FilterValue("80年代", Utils.encodeUrl("[1980,1990)")),
            new FilterValue("更早", Utils.encodeUrl("[,1980)"))
    );

    private final List<FilterValue> filters9 = Arrays.asList(
            new FilterValue("全部", "-1"),
            new FilterValue("完结", "1"),
            new FilterValue("连载", "0")
    );

    private final SettingRepository settingRepository;
    private final NavigationService navigationService;
    private final AppProperties appProperties;
    private final BiliCookieRefreshService biliCookieRefreshService;
    private final RestTemplate restTemplate;
    private final RestTemplate restTemplate1;
    private final ObjectMapper objectMapper;
    /** T4(全走服务端)播放地址改写用;单测旧构造下为 null。 */
    private final LiveProxyService liveProxyService;
    /** T4 短代理地址(/proxy/{token}/{id})取当前 token 用;单测旧构造下为 null。 */
    private final SubscriptionService subscriptionService;
    /** 无美化输出 mapper:WBI 签名载荷(pagination_str 等)必须是紧凑 JSON,见 getComments 注释。 */
    private static final ObjectMapper COMPACT_JSON = new ObjectMapper();
    private final OkHttpClient client = new OkHttpClient();
    private final LoadingCache<String, BiliBiliInfo> cache = Caffeine.newBuilder()
            .maximumSize(10)
            .build(this::getInfo);
    /** 已删/失效视频的负缓存:getInfo 失败时抛 NotFoundException(loader 返 null 不落 Caffeine),短 TTL 防重试风暴。 */
    private final Cache<String, Boolean> infoMissCache = Caffeine.newBuilder()
            .expireAfterWrite(5, java.util.concurrent.TimeUnit.MINUTES)
            .maximumSize(500)
            .build();
    /** newlist 分区页短缓存:子分区扫描单请求连打 10 页、翻页跨请求重叠,同页 2 分钟内免重复请求(412 是 IP 频率风控)。 */
    private final Cache<String, List<BiliBiliInfo>> regionPageCache = Caffeine.newBuilder()
            .expireAfterWrite(2, java.util.concurrent.TimeUnit.MINUTES)
            .maximumSize(200)
            .build();
    /** 分区热榜短缓存:子分区列表/撤区兜底/主分区热门全走此榜,2 分钟免重复请求。 */
    private final Cache<String, List<BiliBiliInfo>> regionRankCache = Caffeine.newBuilder()
            .expireAfterWrite(2, java.util.concurrent.TimeUnit.MINUTES)
            .maximumSize(50)
            .build();
    /** newlist 412 风控熔断到期时间戳(毫秒):触发后冷却期内直接返空,避免连环撞加重拦截。 */
    private volatile long newlistBlockedUntil;
    /** 单设备翻页会话:游标/搜索词/收藏夹选择原先存单例字段,共享 token 部署(亲友同链)多设备并发互串页 ——
     *  按客户端标识(配置下发时烤进 BILIBILI_URL 的 ?client=,一次性随机)分桶隔离,30 分钟无访问过期回收。 */
    static final class BiliSession {
        MovieDetail searchPlaylist;
        String keyword = "";
        int searchPage;
        String favId = "";
        List<BiliBiliHistoryResult.Cursor> cursors = new ArrayList<>();
        List<String> feedOffsets = new ArrayList<>(); // 动态列表
        List<String> chanOffsets = new ArrayList<>(); // 频道列表
        List<String> channelOffsets = new ArrayList<>();
    }

    /** 详情动作(点赞/投币/收藏/稍后再看)状态:has/like 等接口有近期窗口与同步延迟,点击瞬间的重查可能和
     *  加载时(客户端按钮所见)不一致,导致首次点击方向反了、要点两次 —— 翻转方向一律取加载时快照。 */
    static final class ActionState {
        final boolean liked;
        final int coins;
        final boolean favoured;
        final boolean watchLater;

        ActionState(boolean liked, int coins, boolean favoured, boolean watchLater) {
            this.liked = liked;
            this.coins = coins;
            this.favoured = favoured;
            this.watchLater = watchLater;
        }
    }

    private final Cache<String, ActionState> actionStates = Caffeine.newBuilder()
            .expireAfterWrite(10, java.util.concurrent.TimeUnit.MINUTES)
            .maximumSize(200)
            .build();

    private final Cache<String, BiliSession> sessions = Caffeine.newBuilder()
            .expireAfterAccess(30, java.util.concurrent.TimeUnit.MINUTES)
            .maximumSize(200)
            .build();

    /** 视频TAG(详情页「标签」行):稿件标签近乎不变,1h 足够;loader 失败返 null 不落缓存,下轮重试 */
    private final Cache<String, List<String>> tagCache = Caffeine.newBuilder()
            .expireAfterWrite(1, java.util.concurrent.TimeUnit.HOURS)
            .maximumSize(1000)
            .build();

    private BiliSession sessionOf(String client) {
        return sessions.get(StringUtils.defaultString(client), k -> new BiliSession());
    }

    private Long mid;
    private volatile String imgKey;
    private volatile String subKey;
    private volatile LocalDate keyTime;
    private volatile String cachedBuvid3;
    /** 指纹建档失败后的重试门限(epoch 毫秒):建档挂在请求热路径上,失败退避防每个请求都重试上游 */
    private volatile long gaiaEnrollRetryAfter;
    /** bili_ticket 获取失败后的重试门限(epoch 毫秒) */
    private volatile long biliTicketRetryAfter;
    /** 当前扫码登录使用的匿名设备指纹(generate/poll 共享同一设备上下文;登录成功后合并落库) */
    private volatile String pendingDeviceCookie;

    public BiliBiliService(SettingRepository settingRepository,
                           NavigationService navigationService,
                           AppProperties appProperties,
                           BiliCookieRefreshService biliCookieRefreshService,
                           RestTemplateBuilder builder,
                           ObjectMapper objectMapper) {
        this(settingRepository, navigationService, appProperties, biliCookieRefreshService, builder, objectMapper, null, null);
    }

    public BiliBiliService(SettingRepository settingRepository,
                           NavigationService navigationService,
                           AppProperties appProperties,
                           BiliCookieRefreshService biliCookieRefreshService,
                           RestTemplateBuilder builder,
                           ObjectMapper objectMapper,
                           LiveProxyService liveProxyService) {
        this(settingRepository, navigationService, appProperties, biliCookieRefreshService, builder, objectMapper, liveProxyService, null);
    }

    // 双构造器并存(旧 6/7 参保单测)时 Spring 无法自选,主构造器须显式标注
    @Autowired
    public BiliBiliService(SettingRepository settingRepository,
                           NavigationService navigationService,
                           AppProperties appProperties,
                           BiliCookieRefreshService biliCookieRefreshService,
                           RestTemplateBuilder builder,
                           ObjectMapper objectMapper,
                           LiveProxyService liveProxyService,
                           SubscriptionService subscriptionService) {
        this.settingRepository = settingRepository;
        this.navigationService = navigationService;
        this.appProperties = appProperties;
        this.biliCookieRefreshService = biliCookieRefreshService;
        this.restTemplate1 = builder
                .defaultHeader(HttpHeaders.ACCEPT, Constants.ACCEPT)
                .defaultHeader(HttpHeaders.USER_AGENT, Constants.OK_USER_AGENT)
                .build();
        this.restTemplate = builder
                .defaultHeader(HttpHeaders.USER_AGENT, Constants.USER_AGENT)
                .connectTimeout(Duration.ofSeconds(10))
                .readTimeout(Duration.ofSeconds(30))
                .build();
        this.objectMapper = objectMapper;
        this.liveProxyService = liveProxyService;
        this.subscriptionService = subscriptionService;
    }

    public Map<String, Object> updateCookie(CookieData cookieData) {
        String cookie = BiliCookieRefreshUtils.ensureBuvid3(cookieData.getCookie());
        settingRepository.save(new Setting(BILIBILI_COOKIE, cookie));
        if (cookieData.getRefreshToken() != null) {
            settingRepository.save(new Setting(BILIBILI_TOKEN, cookieData.getRefreshToken().trim()));
        }
        return getLoginStatus();
    }

    public Map<String, Object> refreshCookie() {
        log.info("手动触发 B站 Cookie 刷新检查");
        String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
        String refreshedCookie = biliCookieRefreshService.refreshIfNeeded(cookie, true);
        if (StringUtils.isNotBlank(refreshedCookie) && !StringUtils.equals(cookie, refreshedCookie)) {
            settingRepository.save(new Setting(BILIBILI_COOKIE, refreshedCookie));
        }
        return getLoginStatus();
    }

    public String getBiliBiliCookie(String id) {
        if (!appProperties.isClientCookieSync()) {
            return "";
        }
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (aliSecret.equals(id)) {
            return settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
        }
        return "";
    }

    public Map<String, Object> getLoginStatus() {
        HttpEntity<Void> entity = buildHttpEntity(null);
        Map<String, Object> json = restTemplate.exchange(NAV_API, HttpMethod.GET, entity, Map.class).getBody();
        Map<String, Object> data = (Map<String, Object>) json.get("data");
        Map<String, Object> result = new HashMap<>();
        if (data != null) {
            if (data.get("mid") instanceof Long) {
                mid = ((Long) data.get("mid"));
            } else if (data.get("mid") instanceof Integer) {
                mid = Long.valueOf((Integer) data.get("mid"));
            }
            if (mid != null && mid.equals(BiliBiliUtils.getMid())) {
                data.put("uname", "内置账号");
                data.remove("mid");
            }
            result.put("uname", data.get("uname"));
            result.put("mid", data.get("mid"));
            result.put("isLogin", data.get("isLogin"));
            result.put("vipType", data.get("vipType"));
            result.put("vip", data.get("vip"));
            result.put("vip_label", data.get("vip_label"));
            result.put("level_info", data.get("level_info"));
            try {
                Map<String, Object> wbi = (Map<String, Object>) data.get("wbi_img");
                if (wbi != null) {
                    imgKey = getKey((String) wbi.get("img_url"));
                    subKey = getKey((String) wbi.get("sub_url"));
                    keyTime = LocalDate.now();
                }
            } catch (Exception e) {
                log.warn("", e);
            }
            log.info("user: {} {} isLogin: {} vip: {}", data.get("uname"), data.get("mid"), data.get("isLogin"), data.get("vipType"));
        }
        result.put("hasRefreshToken", settingRepository.findById(BILIBILI_TOKEN).map(Setting::getValue).filter(StringUtils::isNotBlank).isPresent());
        return result;
    }

    public QrCode scanLogin() throws IOException {
        // 生成二维码须带设备指纹上下文:裸请求签发的会话会被风控标记为「无设备上下文」,
        // 登录后点赞/投币等写操作稳定 -403 账号异常(2026-10 变体矩阵实验实证,cookie 字段事后补救无效)
        HttpHeaders headers = loginDeviceHeaders();
        QrCode qrCode = restTemplate.exchange("https://passport.bilibili.com/x/passport-login/web/qrcode/generate",
                HttpMethod.GET, new HttpEntity<>(null, headers), BiliBiliQrCodeResponse.class).getBody().getData();
        qrCode.setImage(Utils.getQrCode(qrCode.getUrl()));
        log.debug("{}", qrCode);
        return qrCode;
    }

    public int checkLogin(String key) {
        String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + key;
        log.debug("{}", url);
        ResponseEntity<BiliBiliLoginResponse> response = restTemplate.exchange(url, HttpMethod.GET,
                new HttpEntity<>(null, loginDeviceHeaders()), BiliBiliLoginResponse.class);
        if (response.getBody() != null && response.getBody().getData() != null) {
            QrCodeResult result = response.getBody().getData();
            log.debug("checkLogin: {}", result);
            int code = result.getCode();
            if (code == 0) {
                if (StringUtils.isNotBlank(result.getRefresh_token())) {
                    log.info("扫码登录成功");
                    String cookie = response.getHeaders().get("set-cookie").stream().map(e -> e.split(";")[0]).collect(Collectors.joining(";"));
                    // 会话 cookie 与登录时的设备上下文合并(poll 裸请求签发的会话无设备绑定,写操作会被风控拒)
                    String deviceContext = loginDeviceHeaders().getFirst(HttpHeaders.COOKIE);
                    if (StringUtils.isNotBlank(deviceContext)) {
                        List<String> deviceEntries = new ArrayList<>();
                        for (String entry : deviceContext.split(";")) {
                            String name = entry.trim().split("=", 2)[0].trim();
                            if (name.equals("SESSDATA") || name.equals("bili_jct") || name.equals("DedeUserID")
                                    || name.equals("DedeUserID__ckMd5") || name.equals("sid")) {
                                continue;
                            }
                            deviceEntries.add(entry.trim());
                        }
                        cookie = BiliCookieRefreshUtils.mergeCookieHeader(cookie, deviceEntries);
                    }
                    // 浏览器扫码流程 poll 成功后会请求 crossDomain URL 完成跨域收尾(落地 www 域补充 cookie 如 bp_t_offset)
                    if (StringUtils.isNotBlank(result.getUrl())) {
                        try {
                            HttpHeaders cdHeaders = new HttpHeaders();
                            cdHeaders.set(HttpHeaders.USER_AGENT, BiliGaiaFingerprintUtils.USER_AGENT);
                            cdHeaders.set(HttpHeaders.COOKIE, cookie);
                            ResponseEntity<Void> crossDomain = restTemplate.exchange(result.getUrl(), HttpMethod.GET, new HttpEntity<>(null, cdHeaders), Void.class);
                            List<String> setCookies = crossDomain.getHeaders().get(HttpHeaders.SET_COOKIE);
                            if (setCookies != null && !setCookies.isEmpty()) {
                                cookie = BiliCookieRefreshUtils.mergeCookieHeader(cookie, setCookies);
                            }
                        } catch (Exception e) {
                            log.warn("B站 crossDomain 收尾失败: {}", e.getMessage());
                        }
                    }
                    // 设备上下文已并入,这里兜底建档查漏 + 换 bili_ticket(写操作风控因子)
                    cookie = ensureDeviceProfile(cookie, true);
                    pendingDeviceCookie = null;
                    settingRepository.save(new Setting(BILIBILI_COOKIE, cookie));
                    settingRepository.save(new Setting(BILIBILI_TOKEN, result.getRefresh_token()));
                    return code;
                }
            } else if (code == 86038) {
                log.warn(result.getMessage());
                return code;
            }
        }
        return 1;
    }

    public CategoryList getCategoryList(String client) {
        BiliSession s = sessionOf(client);
        // NAV 别每请求一发:mid/wbi key 拉过一次就留在内存(游客态也缓存),冷启动或 key 缺失才再拉
        if (mid == null || keyTime == null) {
            getLoginStatus();
        }
        List<NavigationDto> ups = new ArrayList<>();
        List<NavigationDto> list = navigationService.list();
        boolean merge = list.stream().filter(NavigationDto::isShow).map(NavigationDto::getValue).anyMatch("ups"::equals);
        CategoryList result = new CategoryList();
        list.stream()
                .filter(NavigationDto::isShow)
                .forEach(item -> {
                    if (merge && item.getType() == 5) {
                        ups.add(item);
                        return;
                    }
                    Category category = new Category();
                    String value = item.getValue();
                    if (item.getType() == 3) {
                        value = "channel:" + value;
                    }
                    if (item.getType() == 4) {
                        value = "search:" + value;
                    }
                    if (item.getType() == 5) {
                        value = "up:" + value;
                    }
                    category.setType_id(value);
                    category.setType_name(item.getName());
                    category.setType_flag(0);
                    category.setLand(1);
                    category.setRatio(1.33);
                    if (!item.getChildren().isEmpty()) {
                        List<FilterValue> filters = new ArrayList<>();
                        filters.add(new FilterValue("主分区", ""));
                        item.getChildren().stream().filter(NavigationDto::isShow).map(e -> new FilterValue(e.getName(), e.getValue())).forEach(filters::add);
                        Filter filter1 = new Filter("category", "分类", filters);
                        Filter filter2 = new Filter("type", "类型", List.of(new FilterValue("最新", ""), new FilterValue("热门", "hot")));
                        result.getFilters().put(category.getType_id(), List.of(filter1, filter2));
                    }
                    if (item.getType() == 3) {
                        result.getFilters().put(category.getType_id(), List.of(new Filter("sort", "排序", filters2)));
                    }
                    if (item.getType() == 4) {
                        result.getFilters().put(category.getType_id(), List.of(new Filter("sort", "排序", filters1), new Filter("duration", "时长", filters3)));
                    }
                    if (item.getType() == 5) {
                        result.getFilters().put(category.getType_id(), List.of(new Filter("sort", "排序", filters6)));
                    }
                    try {
                        if (value.equals("fav$0")) {
                            List<Filter> filters = getFavFilters(s);
                            category.setType_id(value + "$" + s.favId);
                            result.getFilters().put(category.getType_id(), filters);
                        }
                    } catch (Exception e) {
                        log.warn("", e);
                        return;
                    }
                    if (value.equals("channel$0")) {
                        List<Filter> filters = List.of(new Filter("type", "分类", filters5));
                        result.getFilters().put(category.getType_id(), filters);
                    }
                    if (value.equals("index$1")) {
                        List<Filter> filters = List.of(new Filter("type", "风格", filters7), new Filter("year", "年份", filters8), new Filter("status", "状态", filters9));
                        result.getFilters().put(category.getType_id(), filters);
                    }
                    result.getCategories().add(category);
                });

        if (merge && !ups.isEmpty()) {
            List<FilterValue> filters = ups.stream().map(e -> new FilterValue(e.getName(), e.getValue())).toList();
            result.getFilters().put("ups", List.of(new Filter("type", "作者", filters), new Filter("sort", "排序", filters6)));
        }

        result.setTotal(result.getCategories().size());
        result.setLimit(result.getCategories().size());

        log.debug("getCategoryList: {}", result);
        return result;
    }

    private List<Filter> getFavFilters(BiliSession s) {
        String url = "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=" + mid;
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliFavListResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliFavListResponse.class);
        log.debug("getFavlist: {}", response.getBody());
        List<FilterValue> filters = response.getBody().getData().getList().stream().map(e -> new FilterValue(e.getTitle(), String.valueOf(e.getId()))).collect(Collectors.toList());
        s.favId = filters.get(0).getV();
        return List.of(new Filter("sort", "排序", filters4), new Filter("type", "分类", filters));
    }

    public MovieList recommend() {
        return recommend(1, false);
    }

    public MovieList recommend(int page, boolean collect) {
        List<BiliBiliInfo> list = getTopFeed(page);
        MovieList result = new MovieList();

        if (collect) {
            int seconds = list.stream().mapToInt(e -> Math.toIntExact(e.getDuration())).sum();
            MovieDetail movieDetail = new MovieDetail();
            movieDetail.setVod_id("recommend$0$0$" + page);
            movieDetail.setVod_name("推荐合集" + page);
            movieDetail.setVod_tag(FILE);
            movieDetail.setVod_pic(getListPic());
            movieDetail.setVod_play_from(BILI_BILI);
            String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
            movieDetail.setVod_play_url(playUrl);
            movieDetail.setVod_content("共" + list.size() + "个视频");
            movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
            result.getList().add(movieDetail);
        }

        for (BiliBiliInfo info : list) {
            if (info.getCid() != 0) {
                MovieDetail movieDetail = getMovieDetail(info);
                result.getList().add(movieDetail);
            }
        }

        result.setPagecount(page + 1);
        result.setTotal(result.getList().size());
        result.setLimit(result.getList().size());
        return result;
    }

    private MovieDetail getMovieDetail(BiliBiliSeasonInfo info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("season$" + info.getSeason_id());
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setType_name(info.getBadge());
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_remarks(StringUtils.isBlank(info.getRating()) ? info.getBadge() : info.getBadge() + " - " + info.getRating());
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliSeasonInfo2 info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("season$" + info.getSeason_id());
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setType_name(info.getBadge());
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_remarks(info.getRating() == null ? info.getBadge() : info.getBadge() + " - " + info.getRating().getScore());
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliCollectionItem info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("fav-season$" + info.getId());
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FOLDER);
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_remarks(String.valueOf(info.getMedia_count()));
        return movieDetail;
    }

    private MovieDetail getMovieDetail(FavItem info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(info.getBvid());
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_remarks(playCount(info.getInfo().getPlay()) + seconds2String(info.getDuration()));
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliHistoryResult.Video info) {
        String id = info.getHistory().getBvid();
        if (id == null || id.isEmpty()) {
            id = "ep" + info.getHistory().getEpid();
        }
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(id);
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_play_from(BILI_BILI);
        movieDetail.setVod_play_url("视频$" + buildPlayUrl(id));
        movieDetail.setVod_remarks(seconds2String(info.getDuration()));
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliWatchLaterResult.Video info) {
        String id = info.getBvid();
        if (id == null || id.isEmpty()) {
            id = String.valueOf(info.getAid());
        }
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(id);
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(fixCover(info.getPic()));
        movieDetail.setVod_play_from(BILI_BILI);
        movieDetail.setVod_play_url("视频$" + buildPlayUrl(id));
        String remarks = seconds2String(info.getDuration());
        if (info.getProgress() > 0 && info.getProgress() < info.getDuration()) {
            remarks = "已看" + seconds2String(info.getProgress()) + "/" + remarks;
        }
        movieDetail.setVod_remarks(remarks);
        if (info.getOwner() != null) {
            movieDetail.setVod_director(info.getOwner().getName());
        }
        if (info.getAddAt() > 0) {
            movieDetail.setVod_time(Instant.ofEpochSecond(info.getAddAt()).toString());
        }
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliChannelItem info) {
        String id = info.getBvid();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(id);
        movieDetail.setVod_name(info.getName());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_director(info.getAuthor());
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_play_from(BILI_BILI);
        movieDetail.setVod_play_url("视频$" + buildPlayUrl(id));
        movieDetail.setVod_remarks(info.getDuration());
        return movieDetail;
    }

    private MovieDetail getMovieDetail(BiliBiliInfo info) {
        return getMovieDetail(info, "", false);
    }

    private MovieDetail getMovieDetail(BiliBiliInfo info, String client, boolean full) {
        String id = info.getBvid();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(id);
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setType_name(getTypeName(info));
        movieDetail.setVod_remarks(seconds2String(info.getDuration()));
        movieDetail.setVod_pic(fixCover(info.getPic()));
        if (full) {
            movieDetail.setVod_time(Instant.ofEpochSecond(info.getPubdate()).toString());
            movieDetail.setVod_play_from(BILI_BILI);
            if (info.getPages() == null || info.getPages().size() <= 1) {
                if ("gui".equals(client)) {
                    movieDetail.setVod_play_url("视频(" + seconds2String(info.getDuration()) + ")$" + buildPlayUrl(id));
                } else {
                    movieDetail.setVod_play_url("视频$" + buildPlayUrl(id));
                }
            } else {
                movieDetail.setVod_play_url(info.getPages().stream().map(e -> buildTitle(e, client) + "$" + info.getAid() + "-" + e.getCid()).collect(Collectors.joining("#")));
            }
            if (info.getOwner() != null) {
                movieDetail.setVod_director(info.getOwner().getName());
            }
            if (info.getStaff() != null) {
                movieDetail.setVod_actor(info.getStaff().stream().map(BiliBiliInfo.User::getName).collect(Collectors.joining(",")));
            }
            String time = "发布于" + Instant.ofEpochSecond(info.getPubdate()).atZone(ZoneId.systemDefault()).toLocalDateTime();
            time = time.replace("T", " ");
            if (info.getStat() != null) {
                if ("gui".equals(client)) {
                    movieDetail.setExt(info.getStat());
                    movieDetail.setVod_content(time + "; " + info.getDesc());
                } else {
                    String stat = info.getStat().getCoin() + "投币; "
                            + info.getStat().getLike() + "点赞; "
                            + info.getStat().getFavorite() + "收藏; "
                            + info.getStat().getDanmaku() + "弹幕";
                    movieDetail.setVod_content(time + "; " + info.getDesc() + "; " + stat);
                }
            } else {
                movieDetail.setVod_content(time + info.getDesc());
            }
        }

        if (info.getStat() != null) {
            movieDetail.setVod_remarks(playCount(info.getStat().getView()) + movieDetail.getVod_remarks());
        }

        return movieDetail;
    }

    /** view 接口 tname/tname_v2 已被 B 站清空(分区改版):空值时按 tid 反查本地分类表 */
    private String getTypeName(BiliBiliInfo info) {
        String name = StringUtils.defaultIfBlank(info.getTname(),
                navigationService.getNameByValue(String.valueOf(info.getTid())));
        String name2 = StringUtils.trimToNull(info.getTname_v2());
        if (name == null) {
            return name2 == null ? "" : name2;
        }
        return name2 == null ? name : name + " / " + name2;
    }

    private String buildTitle(BiliBiliInfo.PageInfo info, String client) {
        String title = fixTitle(info.getPart());
        if ("gui".equals(client)) {
            title += "(" + seconds2String(info.getDuration()) + ")";
        }
        return title;
    }

    private String buildTitle(BiliBiliInfo info, String client) {
        String title = fixTitle(info.getTitle());
        if ("gui".equals(client)) {
            title += "(" + seconds2String(info.getDuration()) + ")";
        }
        return title;
    }

    private String buildTitle(BiliBiliSearchInfo.Video info, String client) {
        String title = fixTitle(info.getTitle());
        if ("gui".equals(client)) {
            title += "(" + info.getLength() + ")";
        }
        return title;
    }

    private String playCount(String view) {
        try {
            return playCount(Integer.parseInt(view));
        } catch (Exception e) {
            return "";
        }
    }

    private String playCount(long view) {
        if (view >= 10000) {
            return (view / 10000) + "万播放 ";
        } else if (view >= 1000) {
            return (view / 1000) + "千播放 ";
        } else {
            return view + "播放 ";
        }
    }

    private String seconds2String(long total) {
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long seconds = total % 60;

        if (hours > 0) {
            return String.format("%02d:%02d:%02d", hours, minutes, seconds);
        } else if (minutes > 0) {
            return String.format("%02d:%02d", minutes, seconds);
        } else {
            return String.format("0:%02d", seconds);
        }
    }

    public MovieList getPopular(int page) {
        MovieList result = new MovieList();
        BiliBiliHotResponse hotResponse = restTemplate.getForObject(POPULAR_API + page, BiliBiliHotResponse.class);
        List<MovieDetail> list = new ArrayList<>();

        for (BiliBiliInfo info : hotResponse.getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        long seconds = hotResponse.getData().getList().stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("popular$0$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        result.getList().add(movieDetail);

        result.getList().addAll(list);

        result.setTotal(600);
        result.setPage(page);
        result.setPagecount(20);

        result.setLimit(result.getList().size());
        return result;
    }

    public MovieList getPopularPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        int page = Integer.parseInt(parts[3]);
        String url = POPULAR_API + page;
        log.debug("getPopularPlaylist: {}", url);
        BiliBiliHotResponse hotResponse = restTemplate.getForObject(url, BiliBiliHotResponse.class);
        log.debug("{}", hotResponse);
        List<BiliBiliInfo> list = hotResponse.getData().getList();

        long seconds = list.stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("popular$0$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e)).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        return result;
    }

    /** 空间投稿接口(x/space/wbi/arc/search)风控校验依赖 Cookie:无 Cookie 直接 412 回 HTML 挑战页(JsonParseException '<')。
     *  entity 头(buildHttpEntity 注入的 Cookie/UA/Referer)必须随 OkHttp 请求发出,原实现造了 entity 只用于 WBI 签名却丢头。 */
    private <T> T getJson(String url, Class<T> clazz, HttpEntity<Void> entity) throws IOException {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .addHeader(HttpHeaders.ACCEPT, "*/*");
        if (entity != null) {
            entity.getHeaders().forEach((name, values) -> {
                for (String value : values) {
                    builder.addHeader(name, value);
                }
            });
        } else {
            builder.addHeader(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
            builder.addHeader(HttpHeaders.REFERER, "https://space.bilibili.com");
        }
        Request request = builder.build();

        Call call = client.newCall(request);
        Response response = call.execute();
        String json = response.body().string();
        response.close();

        return objectMapper.readValue(json, clazz);
    }

    public MovieList getFollowings(int page) {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        Map<String, Object> map = new HashMap<>();
        map.put("vmid", mid);
        map.put("pn", page);
        map.put("ps", 30);
        map.put("order", "desc");
        map.put("order_type", "attention");
        map.put("gaia_source", "main_web");
        map.put("web_location", "333.999");

        HttpEntity<Void> entity = buildHttpEntity(null);
        getKeys(entity);
        String url = FOLLOW_API + "?" + Utils.encryptWbi(map, imgKey, subKey);
        log.debug("getFollowings: {}", url);

        ResponseEntity<BiliBiliFollowingsResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliFollowingsResponse.class);
        log.debug("{}", response.getBody());
        BiliBiliFollowings followings = response.getBody().getData();

        List<MovieDetail> list = new ArrayList<>();
        for (var info : followings.getList()) {
            MovieDetail movieDetail = new MovieDetail();
            movieDetail.setVod_id("up:" + info.getMid());
            movieDetail.setVod_name(info.getUname());
            movieDetail.setVod_tag(FOLDER);
            movieDetail.setVod_pic(fixCover(info.getFace()));
            movieDetail.setCate(new CategoryList());
            list.add(movieDetail);
        }

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(followings.getTotal());
        result.setPagecount((followings.getTotal() + 29) / 30);
        log.debug("getFollowings: {}", result);
        return result;
    }

    public MovieList getBangumiFollowings(String type, int page) {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        Map<String, Object> map = new HashMap<>();
        map.put("vmid", mid);
        map.put("type", type);
        map.put("pn", page);
        map.put("ps", 30);
        map.put("playform", "web");
        map.put("follow_status", 0);
        map.put("web_location", "333.1387\n");

        HttpEntity<Void> entity = buildHttpEntity(null);
        getKeys(entity);
        String url = FOLLOW_LIST_API + "?" + Utils.encryptWbi(map, imgKey, subKey);
        log.debug("getBangumiFollowings: {}", url);

        ResponseEntity<BiliBiliSeasonResponse2> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSeasonResponse2.class);
        log.debug("{}", response.getBody());
        var followings = response.getBody().getData();

        List<MovieDetail> list = new ArrayList<>();
        for (var info : followings.getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(followings.getTotal());
        result.setPagecount((followings.getTotal() + 29) / 30);
        log.debug("getBangumiFollowings: {}", result);
        return result;
    }

    public MovieList getLikeList() {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        String url = String.format(LIKE_LIST_API, mid);
        log.debug("getLikeList: {}", url);

        HttpEntity<Void> entity = buildHttpEntity(null);
        var response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliInfoListResponse.class);

        List<MovieDetail> list = new ArrayList<>();
        for (var info : response.getBody().getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(result.getList().size());
        log.debug("getLikeList: {}", result);
        return result;
    }

    public MovieList getCoinList() {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        String url = String.format(COIN_LIST_API, mid);
        log.debug("getCoinList: {}", url);

        HttpEntity<Void> entity = buildHttpEntity(null);
        var response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliCoinListResponse.class);

        List<MovieDetail> list = new ArrayList<>();
        for (var info : response.getBody().getData()) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(result.getList().size());
        log.debug("getCoinList: {}", result);
        return result;
    }

    public MovieList getCollections(int page) {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        String url = String.format(COLLECTED_API, page, mid);
        log.debug("getCollections: {}", url);

        HttpEntity<Void> entity = buildHttpEntity(null);
        var response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliCollectionResponse.class);

        List<MovieDetail> list = new ArrayList<>();
        for (var info : response.getBody().getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(result.getList().size());
        log.debug("getCollections: {}", result);
        return result;
    }

    public FavItems getFavList(String id, int page) {
        if (mid == null) {
            getLoginStatus();
        }
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return new FavItems();
        }

        String url = String.format(FAV_LIST_API, id, page);
        log.debug("getFavCollection: {}", url);

        HttpEntity<Void> entity = buildHttpEntity(null);
        var response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliFavItemsResponse.class);
        return response.getBody().getData();
    }

    public MovieList getFavCollection(String id, int page) {
        if (mid == null) {
            getLoginStatus();
        }
        MovieList result = new MovieList();
        if (mid != null && mid == BiliBiliUtils.getMid()) {
            return result;
        }

        List<FavItem> medias = getFavList(id, page).getMedias();
        List<MovieDetail> list = new ArrayList<>();
        for (var info : medias) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("collect$" + id + "$0$" + page);
        movieDetail.setVod_name("合集");
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        //movieDetail.setVod_play_from(BILI_BILI);
        //String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        //movieDetail.setVod_play_url(playUrl);
        //movieDetail.setVod_content("共" + list.size() + "个视频");
        result.getList().add(movieDetail);

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(result.getList().size());
        log.debug("getFavCollection: {}", result);
        return result;
    }

    private String getWebId(String mid) {
        String url = "https://space.bilibili.com/" + mid + "/video";
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);
        String html = response.getBody();
        int start = html.indexOf("__RENDER_DATA__");
        start = html.indexOf("access_id", start) + 18;
        int end = html.indexOf("</script>", start) - 6;
        String result = html.substring(start, end);
        log.debug("{}", result);
        return result;
    }

    public MovieList getUpMedia(String mid, String sort, int page) throws IOException {
        if (StringUtils.isBlank(sort)) {
            sort = "pubdate";
        }
        Map<String, Object> map = new HashMap<>();
        map.put("mid", mid);
        map.put("pn", page);
        map.put("ps", 30);
        map.put("tid", 0);
        map.put("index", 0);
        map.put("keyword", "");
        map.put("special_type", "");
        map.put("order", sort);
        map.put("platform", "web");
        map.put("web_location", "333.1387");
        map.put("order_avoided", true);
        map.put("dm_img_list", "[]");
        map.put("dm_img_inter", "{\"ds\":[{\"t\":1,\"c\":\"\",\"p\":[330,110,110],\"s\":[61,61,122]}],\"wh\":[6025,5600,11],\"of\":[316,632,316]}");
        map.put("dm_img_str", BiliBiliUtils.getDmString(35));
        map.put("dm_cover_img_str", BiliBiliUtils.getDmString(110));

        HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://space.bilibili.com"));
        getKeys(entity);
        String url = NEW_SEARCH_API + "?" + Utils.encryptWbi(map, imgKey, subKey);
        log.debug("getUpMedia: {}", url);

        BiliBiliSearchInfoResponse response = getJson(url, BiliBiliSearchInfoResponse.class, entity);
        log.debug("{}", response);
        BiliBiliSearchInfo searchInfo = response.getData();
        List<MovieDetail> list = new ArrayList<>();
        MovieList result = new MovieList();
        for (BiliBiliSearchInfo.Video info : searchInfo.getList().getVlist()) {
            MovieDetail movieDetail = new MovieDetail();
            movieDetail.setVod_id(info.getBvid());
            movieDetail.setVod_name(info.getTitle());
            movieDetail.setVod_tag(FILE);
            movieDetail.setVod_pic(fixCover(info.getPic()));
            movieDetail.setVod_remarks(playCount(info.getPlay()) + info.getLength());
            list.add(movieDetail);
        }

        // 获取用户的合集和系列（使用同一个API）
        try {
            String seasonsUrl = SEASONS_SERIES_LIST_API + "?mid=" + mid + "&page_size=18&page_num=" + page + "&web_location=333.1387";
            HttpEntity<Void> seasonsEntity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://space.bilibili.com"));
            BiliBiliSeasonsArchivesListResponse seasonsResponse = restTemplate.exchange(
                    seasonsUrl, HttpMethod.GET, seasonsEntity, BiliBiliSeasonsArchivesListResponse.class
            ).getBody();

            if (seasonsResponse != null && seasonsResponse.getCode() == 0 && seasonsResponse.getData() != null
                    && seasonsResponse.getData().getItems_lists() != null) {

                // 处理合集列表
                var seasonsList = seasonsResponse.getData().getItems_lists().getSeasons_list();
                if (seasonsList != null) {
                    for (var season : seasonsList) {
                        if (season.getMeta() != null) {
                            MovieDetail movieDetail = new MovieDetail();
                            movieDetail.setVod_id("archive$" + season.getMeta().getSeason_id() + "$" + mid);
                            movieDetail.setVod_name(season.getMeta().getName());
                            movieDetail.setVod_tag(FILE);
                            movieDetail.setVod_pic(fixCover(season.getMeta().getCover()));
                            movieDetail.setVod_remarks(season.getMeta().getTotal() + "个视频");
                            movieDetail.setVod_content(season.getMeta().getDescription());
                            result.getList().add(movieDetail);
                        }
                    }
                }

                // 处理系列列表
                var seriesList = seasonsResponse.getData().getItems_lists().getSeries_list();
                if (seriesList != null) {
                    for (var series : seriesList) {
                        if (series.getMeta() != null) {
                            MovieDetail movieDetail = new MovieDetail();
                            movieDetail.setVod_id("series$" + series.getMeta().getSeries_id() + "$" + mid);
                            movieDetail.setVod_name(series.getMeta().getName() + " (系列)");
                            movieDetail.setVod_tag(FILE);
                            movieDetail.setVod_pic(fixCover(series.getMeta().getCover()));
                            movieDetail.setVod_remarks(series.getMeta().getTotal() + "个视频");
                            movieDetail.setVod_content(series.getMeta().getDescription());
                            result.getList().add(movieDetail);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to fetch seasons and series list: {}", e.getMessage());
        }

        long seconds = searchInfo.getList().getVlist().stream().map(BiliBiliSearchInfo.Video::getLength).mapToLong(Utils::durationToSeconds).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("up$" + mid + "$" + sort + "$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        result.getList().add(movieDetail);

        result.getList().addAll(list);
        result.setLimit(result.getList().size());
        result.setTotal(searchInfo.getPage().getCount());
        result.setPagecount((searchInfo.getPage().getCount() + 29) / 30);
        log.debug("getUpMedia: {}", result);
        return result;
    }

    public MovieList getUpPlaylist(String tid, String client) throws IOException {
        String[] parts = tid.split("\\$");
        String id = parts[1];
        String sort = "new";
        if (parts.length > 2) {
            sort = parts[2];
        }
        String page = "1";
        if (parts.length > 3) {
            page = parts[3];
        }
        Map<String, Object> map = new HashMap<>();
        map.put("mid", id);
        map.put("pn", page);
        map.put("ps", 30);
        map.put("tid", 0);
        map.put("index", 0);
        map.put("keyword", "");
        map.put("special_type", "");
        map.put("order", sort);
        map.put("platform", "web");
        map.put("web_location", "333.1387");
        map.put("order_avoided", true);
        map.put("dm_img_list", "[]");
        map.put("dm_img_inter", "{\"ds\":[{\"t\":1,\"c\":\"\",\"p\":[330,110,110],\"s\":[61,61,122]}],\"wh\":[6025,5600,11],\"of\":[316,632,316]}");
        map.put("dm_img_str", BiliBiliUtils.getDmString(35));
        map.put("dm_cover_img_str", BiliBiliUtils.getDmString(110));

        HttpEntity<Void> entity = buildHttpEntity(null, Map.of("Referer", "https://space.bilibili.com"));
        getKeys(entity);
        String url = NEW_SEARCH_API + "?" + Utils.encryptWbi(map, imgKey, subKey);
        log.debug("getUpPlaylist: {}", url);

        BiliBiliSearchInfoResponse response = getJson(url, BiliBiliSearchInfoResponse.class, entity);
        log.debug("{}", response);
        List<BiliBiliSearchInfo.Video> list = new ArrayList<>();
        List<BiliBiliSearchInfo.Video> videos = response.getData().getList().getVlist();
        list.addAll(videos);

        long seconds = list.stream().map(BiliBiliSearchInfo.Video::getLength).mapToLong(Utils::durationToSeconds).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("up$" + id + "$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> buildTitle(e, client) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        log.debug("getUpPlaylist: {}", result);
        return result;
    }

    private MovieList getArchiveSeasonPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        String seasonId = parts[1];
        String mid = parts[2];

        long views = 0;
        long seconds = 0;
        MovieList result = new MovieList();
        List<MovieDetail> allArchives = new ArrayList<>();
        BiliBiliSeasonArchivesDetail.SeasonMeta meta = null;

        try {
            int page = 1;
            while (true) {
                String url = SEASON_ARCHIVES_DETAIL_API + "?mid=" + mid + "&season_id=" + seasonId
                        + "&sort_reverse=false&page_size=30&page_num=" + page + "&web_location=333.1387";
                HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://space.bilibili.com"));
                log.debug("getArchiveSeasonPlaylist: {}", url);

                BiliBiliSeasonArchivesDetailResponse response = restTemplate.exchange(
                        url, HttpMethod.GET, entity, BiliBiliSeasonArchivesDetailResponse.class
                ).getBody();

                if (response != null && response.getCode() == 0 && response.getData() != null) {
                    BiliBiliSeasonArchivesDetail detail = response.getData();
                    if (meta == null) {
                        meta = detail.getMeta();
                    }

                    if (detail.getArchives().isEmpty()) {
                        break;
                    }

                    for (BiliBiliSeasonArchivesDetail.Archive archive : detail.getArchives()) {
                        seconds += archive.getDuration();
                        views += archive.getStat() == null ? 0 : archive.getStat().getView();
                        MovieDetail movieDetail = new MovieDetail();
                        movieDetail.setVod_id(archive.getBvid());
                        movieDetail.setVod_name(archive.getTitle());
                        allArchives.add(movieDetail);
                    }

                    if (detail.getArchives().size() < 30) {
                        break;
                    }
                    page++;
                } else {
                    break;
                }
            }

            if (!allArchives.isEmpty() && meta != null) {
                MovieDetail movieDetail = new MovieDetail();
                movieDetail.setVod_id("archive$" + seasonId + "$" + mid);
                movieDetail.setVod_name(meta.getName());
                movieDetail.setVod_tag(FILE);
                movieDetail.setVod_pic(fixCover(meta.getCover()));
                movieDetail.setVod_play_from(BILI_BILI);
                String playUrl = allArchives.stream()
                        .map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id()))
                        .collect(Collectors.joining("#"));
                movieDetail.setVod_play_url(playUrl);
                movieDetail.setVod_content(meta.getDescription());
                movieDetail.setVod_remarks(playCount(views) + Utils.secondsToDuration(seconds));
                result.getList().add(movieDetail);
            }
        } catch (Exception e) {
            log.warn("Failed to get archive season playlist", e);
        }
        log.debug("getArchiveSeasonPlaylist: {}", result);
        return result;
    }

    private MovieList getSeriesPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        String seriesId = parts[1];
        String mid = parts[2];

        MovieList result = new MovieList();
        List<MovieDetail> allArchives = new ArrayList<>();
        BiliBiliSeriesMeta.SeriesMeta meta = null;

        try {
            // 先获取 series metadata
            String metaUrl = SERIES_META_API + "?series_id=" + seriesId + "&web_location=333.1387";
            HttpEntity<Void> metaEntity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://space.bilibili.com"));
            BiliBiliSeriesMetaResponse metaResponse = restTemplate.exchange(
                    metaUrl, HttpMethod.GET, metaEntity, BiliBiliSeriesMetaResponse.class
            ).getBody();

            if (metaResponse == null || metaResponse.getCode() != 0 || metaResponse.getData() == null) {
                return result;
            }

            meta = metaResponse.getData().getMeta();
            long views = 0;
            long seconds = 0;

            // 获取所有视频列表
            int page = 1;
            while (true) {
                String url = SERIES_ARCHIVES_API + "?mid=" + mid + "&current_mid=" + mid + "&series_id=" + seriesId
                        + "&only_normal=true&sort=desc&ps=30&pn=" + page + "&web_location=333.1387";
                HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://space.bilibili.com"));
                log.debug("getSeriesPlaylist: {}", url);

                BiliBiliSeriesArchivesResponse response = restTemplate.exchange(
                        url, HttpMethod.GET, entity, BiliBiliSeriesArchivesResponse.class
                ).getBody();

                if (response != null && response.getCode() == 0 && response.getData() != null) {
                    BiliBiliSeriesArchives detail = response.getData();

                    if (detail.getArchives().isEmpty()) {
                        break;
                    }

                    for (BiliBiliSeriesArchives.Archive archive : detail.getArchives()) {
                        seconds += archive.getDuration();
                        views += archive.getStat() == null ? 0 : archive.getStat().getView();
                        MovieDetail movieDetail = new MovieDetail();
                        movieDetail.setVod_id(archive.getBvid());
                        movieDetail.setVod_name(archive.getTitle());
                        allArchives.add(movieDetail);
                    }

                    if (detail.getArchives().size() < 30) {
                        break;
                    }
                    page++;
                } else {
                    break;
                }
            }

            if (!allArchives.isEmpty() && meta != null) {
                MovieDetail movieDetail = new MovieDetail();
                movieDetail.setVod_id("series$" + seriesId + "$" + mid + "$1");
                movieDetail.setVod_name(meta.getName() + " (系列)");
                movieDetail.setVod_tag(FILE);
                movieDetail.setVod_pic(fixCover(""));
                movieDetail.setVod_play_from(BILI_BILI);
                String playUrl = allArchives.stream()
                        .map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id()))
                        .collect(Collectors.joining("#"));
                movieDetail.setVod_play_url(playUrl);
                movieDetail.setVod_content(meta.getDescription());
                movieDetail.setVod_remarks(playCount(views) + Utils.secondsToDuration(seconds));
                result.getList().add(movieDetail);
            }
        } catch (Exception e) {
            log.warn("Failed to get series playlist", e);
        }
        log.debug("getSeriesPlaylist: {}", result);
        return result;
    }

    private void getKeys(HttpEntity<Void> entity) {
        LocalDate now = LocalDate.now();
        if (keyTime == null || now.getDayOfYear() != keyTime.getDayOfYear()) {
            Map<String, Object> json = restTemplate.exchange(NAV_API, HttpMethod.GET, entity, Map.class).getBody();
            Map<String, Object> data = (Map<String, Object>) json.get("data");
            Map<String, Object> wbi = (Map<String, Object>) data.get("wbi_img");
            imgKey = getKey((String) wbi.get("img_url"));
            subKey = getKey((String) wbi.get("sub_url"));
            keyTime = LocalDate.now();
            log.info("get WBI key: {} {}", imgKey, subKey);
        }
    }

    public List<BiliBiliInfo> getTopFeed(int page) {
        Map<String, Object> map = new HashMap<>();
        map.put("web_location", "");
        map.put("y_num", "4");
        map.put("fresh_type", "4");
        map.put("feed_version", "V8");
        map.put("fresh_idx_1h", String.valueOf(page));
        map.put("fetch_row", "4");
        map.put("fresh_idx", String.valueOf(page));
        map.put("brush", "1");
        map.put("homepage_ver", "1");
        map.put("ps", "30");
        map.put("last_y_num", "5");

        HttpEntity<Void> entity = buildHttpEntity(null);
        getKeys(entity);
        String url = TOP_FEED_API + "?" + Utils.encryptWbi(map, imgKey, subKey);
        log.debug("{}", url);

        entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliFeedResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliFeedResponse.class);
        return response.getBody().getData().getItem();
    }

    private String getKey(String url) {
        int start = url.lastIndexOf('/') + 1;
        int end = url.lastIndexOf('.');
        return url.substring(start, end);
    }

    public List<BiliBiliInfo> getHotRank(String type, int rid, int page) {
        if (page > 1) {
            return new ArrayList<>();
        }
        String cacheKey = type + ":" + rid;
        List<BiliBiliInfo> cached = regionRankCache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }
        // ranking/v2 分区改版后要求浏览器头+buvid3:裸 getForObject 恒 -352(data=null)
        String url = String.format(HOT_API, type, rid);
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliHotResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliHotResponse.class);
        BiliBiliHotResponse body = response.getBody();
        if (body == null || body.getData() == null || body.getData().getList() == null) {
            log.warn("getHotRank empty response: {}", url);
            return new ArrayList<>();
        }
        List<BiliBiliInfo> list = body.getData().getList();
        regionRankCache.put(cacheKey, list);
        return list;
    }

    public MovieList getSeasonResult(String type, FilterDto filter, int page) {
        MovieList result = new MovieList();
        String url = String.format(SEASON_API, filter.getType(), filter.getStatus(), filter.getYear(), page, type);
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliSeasonResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSeasonResponse.class);
        BiliBiliSeasonResponse seasonResponse = response.getBody();
        for (BiliBiliSeasonInfo info : seasonResponse.getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            result.getList().add(movieDetail);
        }
        result.setLimit(result.getList().size());
        result.setTotal(seasonResponse.getData().getTotal());
        result.setPagecount(result.getTotal() / 30 + 1);
        log.debug("getSeasonResult: {} {}", url, result);
        return result;
    }

    public MovieList getSeasonRank(int type, int page) {
        MovieList result = new MovieList();
        if (page > 1) {
            return result;
        }
        String url = String.format(SEASON_RANK_API, type);
        HttpEntity<Void> entity = buildHttpEntity(null);
        log.debug("getSeasonRank: {}", url);
        ResponseEntity<BiliBiliSeasonResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSeasonResponse.class);
        BiliBiliSeasonResponse hotResponse = response.getBody();
        for (BiliBiliSeasonInfo info : hotResponse.getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            result.getList().add(movieDetail);
        }
        result.setLimit(result.getList().size());
        result.setTotal(1000);
        result.setPagecount(1);
        log.debug("getSeasonRank: {} {}", url, result);
        return result;
    }

    public MovieList getRegion(String tid, int page) {
        MovieList result = new MovieList();
        int size = 30;
        List<BiliBiliInfo> archives;
        int total;
        if (isRankOnlyRegion(tid)) {
            // 已撤分区(动物圈/运动/汽车):newlist 无流,分区内热榜切片兜底,翻页深度按实际条数
            List<BiliBiliInfo> all = getHotRank("all", Integer.parseInt(tid), 1);
            total = all.size();
            int from = (page - 1) * size;
            archives = from >= total ? new ArrayList<>() : new ArrayList<>(all.subList(from, Math.min(from + size, total)));
        } else {
            archives = getRegionArchives(tid, page);
            total = size * 100; // newlist 不返回总数(page.count 恒 0),给固定翻页深度(深翻页实测 200+ 页仍可用)
        }
        if (archives.isEmpty()) {
            // 412 风控降级/熔断冷却/翻页越界:返回空页而非「共0个视频」合集占位——客户端见空页即停止翻页,避免连环刷屏
            result.setLimit(0);
            result.setTotal(0);
            result.setPagecount(1);
            result.setPage(page);
            log.debug("getRegion empty: {} {}", tid, result);
            return result;
        }
        List<MovieDetail> list = new ArrayList<>();
        for (BiliBiliInfo info : archives) {
            MovieDetail movieDetail = getMovieDetail(info);
            list.add(movieDetail);
        }

        long seconds = archives.stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("region$" + tid + "$" + 0 + "$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        result.getList().add(movieDetail);

        result.getList().addAll(list);

        result.setLimit(result.getList().size());
        result.setTotal(total + total / size);
        result.setPagecount((result.getTotal() + size - 1 + total / size) / size);
        log.debug("getRegion: {} {}", tid, result);
        return result;
    }

    /** 分区最新列表取数:已撤分区(newlist 无流)回退分区内热榜切片 */
    private List<BiliBiliInfo> getRegionVideos(String tid, int page) {
        if (isRankOnlyRegion(tid)) {
            List<BiliBiliInfo> all = getHotRank("all", Integer.parseInt(tid), 1);
            int from = (page - 1) * 30;
            if (from >= all.size()) {
                return new ArrayList<>();
            }
            return new ArrayList<>(all.subList(from, Math.min(from + 30, all.size())));
        }
        return getRegionArchives(tid, page);
    }

    private boolean isRankOnlyRegion(String tid) {
        try {
            return RANK_ONLY_REGION_RIDS.contains(Integer.parseInt(tid));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public MovieList getRegionPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        String id = parts[1];
        int page = Integer.parseInt(parts[3]);
        List<BiliBiliInfo> list = getRegionVideos(id, page);

        long seconds = list.stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("region$" + id + "$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e)).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        return result;
    }

    public MovieList getHistory(int page, BiliSession s) {
        if (page == 1) {
            s.cursors = new ArrayList<>();
            s.cursors.add(new BiliBiliHistoryResult.Cursor());
        }
        if (page - 1 < 0 || page - 1 >= s.cursors.size()) {
            // 直达高页码(会话过期游标列表为空/深链跳页):回退第 1 页重建游标
            page = 1;
            s.cursors = new ArrayList<>();
            s.cursors.add(new BiliBiliHistoryResult.Cursor());
        }
        BiliBiliHistoryResult.Cursor cursor = s.cursors.get(page - 1);
        String url = String.format(HISTORY_API, cursor.getMax(), cursor.getViewAt());
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliHistoryResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliHistoryResponse.class);
        BiliBiliHistoryResponse hotResponse = response.getBody();
        log.debug("getHistory: {} {}", url, hotResponse);
        MovieList result = new MovieList();
        for (BiliBiliHistoryResult.Video info : hotResponse.getData().getList()) {
            MovieDetail movieDetail = getMovieDetail(info);
            result.getList().add(movieDetail);
        }
        s.cursors.add(hotResponse.getData().getCursor());

        result.setLimit(result.getList().size());
        result.setTotal(2000);
        result.setPagecount(50);
        result.setPage(page);
        log.debug("{}", result);
        return result;
    }

    /**
     * 稍后再看:单接口全量返回(无游标),首页后无更多;未登录(code -101)等异常态回空列表,不炸分类。
     */
    public MovieList getWatchLater(int page) {
        MovieList result = new MovieList();
        result.setPage(page);
        result.setPagecount(1);
        if (page > 1) {
            return result;
        }
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliWatchLaterResponse> response = restTemplate.exchange(WATCHLATER_API, HttpMethod.GET, entity, BiliBiliWatchLaterResponse.class);
        log.debug("getWatchLater: {}", response.getBody());
        BiliBiliWatchLaterResult data = response.getBody() == null ? null : response.getBody().getData();
        if (data == null || data.getList() == null) {
            return result;
        }
        for (BiliBiliWatchLaterResult.Video info : data.getList()) {
            result.getList().add(getMovieDetail(info));
        }
        result.setLimit(result.getList().size());
        result.setTotal(result.getList().size());
        log.debug("{}", result);
        return result;
    }

    public MovieList getDetail(String bvid, String client) throws IOException {
        log.debug("--- getDetail --- {}", bvid);
        BiliSession s = sessionOf(client);
        if (bvid.startsWith("channel$")) {
            return getChannelPlaylist(bvid, s);
        }

        if (bvid.startsWith("search$")) {
            return getSearchPlaylist(bvid, s);
        }

        if (bvid.startsWith("up:")) {
            bvid = bvid.replace("up:", "up$");
        }

        if (bvid.startsWith("up$")) {
            return getUpPlaylist(bvid, client);
        }

        if (bvid.startsWith("popular$")) {
            return getPopularPlaylist(bvid);
        }

        if (bvid.startsWith("region$")) {
            return getRegionPlaylist(bvid);
        }

        if (bvid.startsWith("type$")) {
            return getTypePlaylist(bvid);
        }

        if (bvid.startsWith("collect$")) {
            return getFavCollectPlaylist(bvid);
        }

        if (bvid.startsWith("recommend$")) {
            return getRecommendPlaylist(bvid);
        }

        if (bvid.startsWith("ss")) {
            return getBangumi(bvid.substring(2));
        }

        if (bvid.startsWith("ep")) {
            return getBangumi(bvid);
        }

        if (bvid.startsWith("season$")) {
            return getBangumi(bvid);
        }

        if (bvid.startsWith("archive$")) {
            return getArchiveSeasonPlaylist(bvid);
        }

        if (bvid.startsWith("series$")) {
            return getSeriesPlaylist(bvid);
        }

        // 相关视频/合集线路条目 id 为 aid-cid(或 aid-cid-epId,与 /play 同款格式),稍后再看等场景还有纯 aid 回落;
        // view 接口只认 BV,统一折 BV 后走正常详情链路。否则这些条目"能播不能看详情":
        // getPlayUrl 原生拆 aid-cid 照常出流,而详情恒 404,客户端播放列表树逐条切换时影片详情永远停在打开时的视频上。
        if (bvid.matches("\\d+.*")) {
            String aid = bvid.contains("-") ? bvid.substring(0, bvid.indexOf('-')) : bvid;
            bvid = BiliBiliUtils.av2bv(Long.parseLong(aid));
        }

        BiliBiliInfo info = cache.get(bvid);
        MovieDetail movieDetail = getMovieDetail(info, client, true);

        // 点赞/投币/收藏/稍后再看条目(「互动状态」零副作用占位守在动作之前,防自动下一集/误按直接撞上有副作用的动作;
        // gui/atv-player 不下发,动作按钮由 getPlayUrl 的 actions 键下发)。默认并入第一条 BiliBili 线路
        // (视频条目之后 # 追加,选集网格直接可见,OK影视等内核自动下一集不跨线路、不会越界打断相关视频连播);
        // 开关 bilibili_action_separate_line=true 时单独「操作」线路,置于线路末位(相关视频/UP主视频之后)
        boolean separateActionLine = appProperties.isActionSeparateLine();
        String biliActions = null;
        if (!"gui".equals(client)) {
            String actionAid = String.valueOf(info.getAid());
            biliActions = "互动状态$" + BILI_STAT_PLAY_PREFIX + actionAid
                    + "#点赞$" + BILI_LIKE_PLAY_PREFIX + actionAid
                    + "#投币$" + BILI_COIN_PLAY_PREFIX + actionAid
                    + "#收藏$" + BILI_FAV_PLAY_PREFIX + actionAid
                    + "#稍后再看$" + BILI_WATCH_PLAY_PREFIX + actionAid;
            if (!separateActionLine) {
                movieDetail.setVod_play_url(movieDetail.getVod_play_url() + "#" + biliActions);
            }
        }

        // 合集线路:ugc_season 随 view 接口已在 cache 里(info),零额外请求;置于相关视频之前(合集是同系列正片,续看价值高于推荐流)
        String seasonPlayUrl = buildUgcSeasonPlayUrl(info, client);
        if (seasonPlayUrl != null) {
            movieDetail.setVod_play_from(movieDetail.getVod_play_from() + "$$$合集·" + fixTitle(info.getUgcSeason().getTitle()));
            movieDetail.setVod_play_url(movieDetail.getVod_play_url() + "$$$" + seasonPlayUrl);
        }

        // 相关视频与 UP 主列表并发拉取(原 view→related→UP 串行三连发是详情打开慢的主体);
        // 两个块都改写 movieDetail 的播放字段,并发只拉数据、装配回主线程串行做,防丢更新
        final String bvidKey = bvid;
        java.util.concurrent.CompletableFuture<List<BiliBiliInfo>> relatedFuture =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> fetchRelatedList(bvidKey));
        // 视频TAG与 related/UP 并发拉取(gui 专属,TVBox 文本客户端不下发),不占详情打开串行路径
        java.util.concurrent.CompletableFuture<List<String>> tagsFuture = "gui".equals(client)
                ? java.util.concurrent.CompletableFuture.supplyAsync(() -> tagCache.get(bvidKey, this::getTags))
                : null;
        String upPlayUrl = null;
        if (info.getOwner() != null) {
            if ("com.fongmi.android.tv".equals(client)) {
                long id = info.getOwner().getMid();
                String name = info.getOwner().getName();
                String owner = String.format("[a=cr:{\"id\":\"up:%d\",\"name\":\"%s\"}/]%s[/a]", id, name, name);
                movieDetail.setVod_director(owner);
            } else if ("gui".equals(client)) {
                // atv-player(X-CLIENT: gui):详情「导演」行把 [a=cr:...] 渲染为内联链接,点击经 detail-field(category) 跳 t=up:<mid> 的 UP 主视频列表
                long id = info.getOwner().getMid();
                String name = info.getOwner().getName();
                String owner = String.format("[a=cr:{\"target\":\"bilibili\",\"type\":\"category\",\"value\":\"up:%d\"}/]%s[/a]", id, name);
                movieDetail.setVod_director(owner);
            }
            upPlayUrl = fetchUpPlayUrl(info.getOwner().getMid(), client);
        }
        // 联合投稿 staff:「演员」行同款 [a=cr:...] 内联链接(与导演行 owner 链接同通道,点击跳该成员的 UP 主视频列表);文本客户端保持纯名字串
        if (info.getStaff() != null && !info.getStaff().isEmpty()) {
            if ("com.fongmi.android.tv".equals(client)) {
                movieDetail.setVod_actor(info.getStaff().stream()
                        .map(u -> String.format("[a=cr:{\"id\":\"up:%d\",\"name\":\"%s\"}/]%s[/a]", u.getMid(), u.getName(), u.getName()))
                        .collect(Collectors.joining(",")));
            } else if ("gui".equals(client)) {
                movieDetail.setVod_actor(info.getStaff().stream()
                        .map(u -> String.format("[a=cr:{\"target\":\"bilibili\",\"type\":\"category\",\"value\":\"up:%d\"}/]%s[/a]", u.getMid(), u.getName()))
                        .collect(Collectors.joining(",")));
            }
        }

        List<BiliBiliInfo> list = relatedFuture.join();
        if (list != null && !list.isEmpty()) {
            movieDetail.setVod_play_from(movieDetail.getVod_play_from() + "$$$相关视频");
            String related = list.stream().map(e -> buildTitle(e, client) + "$" + e.getAid() + "-" + e.getCid()).collect(Collectors.joining("#"));
            movieDetail.setVod_play_url(movieDetail.getVod_play_url() + "$$$" + related);
        }
        if (upPlayUrl != null) {
            movieDetail.setVod_play_from(movieDetail.getVod_play_from() + "$$$UP主视频");
            movieDetail.setVod_play_url(movieDetail.getVod_play_url() + "$$$" + upPlayUrl);
        }
        // gui 详情 ext 并入 tags(「标签」行):ext 原为 stat 对象,转 Map 平铺保留 coin/like 等键再添 tags,旧客户端读法不变
        if (tagsFuture != null) {
            List<String> tags = tagsFuture.join();
            if (tags != null && !tags.isEmpty()) {
                Map<String, Object> ext = movieDetail.getExt() != null
                        ? objectMapper.convertValue(movieDetail.getExt(), new TypeReference<Map<String, Object>>() {})
                        : new java.util.HashMap<String, Object>();
                ext.put("tags", tags);
                movieDetail.setExt(ext);
            }
        }
        if (biliActions != null && separateActionLine) {
            movieDetail.setVod_play_from(movieDetail.getVod_play_from() + "$$$操作");
            movieDetail.setVod_play_url(movieDetail.getVod_play_url() + "$$$" + biliActions);
        }

        MovieList result = new MovieList();
        result.getList().add(movieDetail);
        result.setTotal(result.getList().size());
        result.setLimit(result.getList().size());
        log.debug("--- detail --- {}", result);
        return result;
    }

    /** 详情页「合集」线路条目:aid-cid 载荷与相关视频线路同款;当前视频 ▶ 前缀定位;
     * 多 section(正片/花絮)时条目名带【分区名】;无合集返回 null 不出线路。
     * 多P成员按分P展开成多条(B 站原生连播顺序:先走完该视频全部分P再到下一成员),
     * ▶ 只标当前视频首个分P;pages 缺失的老载荷回落单条(P1=episode.cid)。 */
    private String buildUgcSeasonPlayUrl(BiliBiliInfo info, String client) {
        BiliBiliInfo.UgcSeason season = info.getUgcSeason();
        if (season == null || season.getSections() == null || season.getSections().isEmpty()) {
            return null;
        }
        boolean multipleSections = season.getSections().size() > 1;
        String current = info.getBvid();
        StringBuilder playUrl = new StringBuilder();
        for (BiliBiliInfo.UgcSeason.Section section : season.getSections()) {
            if (section.getEpisodes() == null) {
                continue;
            }
            for (BiliBiliInfo.UgcSeason.Episode episode : section.getEpisodes()) {
                List<BiliBiliInfo.PageInfo> pages = playablePages(episode);
                if (pages.isEmpty()) {
                    continue;
                }
                boolean isCurrent = episode.getBvid() != null && episode.getBvid().equals(current);
                for (int i = 0; i < pages.size(); i++) {
                    BiliBiliInfo.PageInfo page = pages.get(i);
                    String title = fixTitle(episode.getTitle());
                    if (pages.size() > 1) {
                        String part = StringUtils.trimToNull(page.getPart());
                        int no = page.getPage() > 0 ? page.getPage() : i + 1;
                        title += " P" + no + (part == null ? "" : " " + fixTitle(part));
                    }
                    appendSeasonEntry(playUrl, title, section, multipleSections,
                            isCurrent && i == 0, episode.getAid(), page.getCid(),
                            pages.size() > 1 ? page.getDuration() : episode.getDuration(), client);
                }
            }
        }
        return playUrl.isEmpty() ? null : playUrl.toString();
    }

    /** 成员视频的可播分P集合:优先 ugc_season 载荷自带的 pages[](各P独立 cid);
     * 缺失或全无 cid 时回落单条(P1=episode.cid 本身)。 */
    private List<BiliBiliInfo.PageInfo> playablePages(BiliBiliInfo.UgcSeason.Episode episode) {
        if (episode.getPages() != null) {
            List<BiliBiliInfo.PageInfo> pages = episode.getPages().stream()
                    .filter(e -> e != null && e.getCid() > 0).toList();
            if (!pages.isEmpty()) {
                return pages;
            }
        }
        BiliBiliInfo.PageInfo first = new BiliBiliInfo.PageInfo();
        first.setPage(1);
        first.setCid(episode.getCid());
        return first.getCid() > 0 ? List.of(first) : List.of();
    }

    private void appendSeasonEntry(StringBuilder playUrl, String title, BiliBiliInfo.UgcSeason.Section section,
            boolean multipleSections, boolean current, long aid, long cid, long duration, String client) {
        if (!playUrl.isEmpty()) {
            playUrl.append('#');
        }
        if (multipleSections) {
            title = "【" + fixTitle(section.getTitle()) + "】" + title;
        }
        if ("gui".equals(client)) {
            title += "(" + seconds2String(duration) + ")";
        }
        if (current) {
            title = "▶ " + title;
        }
        playUrl.append(title).append('$').append(aid).append('-').append(cid);
    }

    private List<BiliBiliInfo> fetchRelatedList(String bvid) {
        try {
            String url = String.format(RELATED_API, bvid);
            HttpEntity<Void> entity = buildHttpEntity(null);
            ResponseEntity<BiliBiliRelatedResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliRelatedResponse.class);
            List<BiliBiliInfo> list = response.getBody().getData();
            log.debug("related videos: {} {}", url, list);
            return list == null ? List.of() : list;
        } catch (Exception e) {
            log.warn("get related videos failed", e);
            return List.of();
        }
    }

    /** 视频TAG名单(/x/tag/archive/tags,view 接口不含 tags)。失败返 null:不缓存,下次详情再试。 */
    private List<String> getTags(String bvid) {
        try {
            HttpEntity<Void> entity = buildHttpEntity(null);
            ResponseEntity<BiliBiliTagsResponse> response =
                    restTemplate.exchange(TAG_API + bvid, HttpMethod.GET, entity, BiliBiliTagsResponse.class);
            BiliBiliTagsResponse body = response.getBody();
            if (body == null || body.getCode() != 0 || body.getData() == null) {
                return null;
            }
            return body.getData().stream()
                    .map(BiliBiliTag::getTag_name)
                    .filter(StringUtils::isNotBlank)
                    .map(String::trim)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("get video tags failed: {}", bvid, e);
            return null;
        }
    }

    private String fetchUpPlayUrl(long ownerMid, String client) {
        try {
            MovieList movieList = getUpPlaylist("up$" + ownerMid, client);
            return movieList.getList().isEmpty() ? null : movieList.getList().get(0).getVod_play_url();
        } catch (Exception e) {
            log.warn("get UP playlist failed", e);
            return null;
        }
    }

    private MovieList getBangumi(String tid) {
        MovieList result = new MovieList();

        String[] parts = tid.split("\\$");
        String sid = parts.length == 1 ? tid : parts[1];
        String url;
        if (sid.startsWith("ep")) {
            url = "https://api.bilibili.com/pgc/view/web/season?ep_id=" + sid.substring(2);
        } else {
            url = "https://api.bilibili.com/pgc/view/web/season?season_id=" + sid;
        }

        log.debug("Bangumi: {}", url);
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliSeasonResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSeasonResponse.class);
        BiliBiliSeasonInfoList info = response.getBody().getResult();
        String cover = info.getCover();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("ss" + sid);
        movieDetail.setVod_name(info.getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(cover.isEmpty() ? getListPic() : fixCover(cover));
        movieDetail.setVod_content(info.getEvaluate());
        BiliBiliSeasonInfoList.Section section = new BiliBiliSeasonInfoList.Section();
        section.setEpisodes(info.getEpisodes());
        section.setTitle("正片");
        List<BiliBiliSeasonInfoList.Section> sections = new ArrayList<>();
        sections.add(section);
        if (info.getSection() != null) {
            sections.addAll(info.getSection());
        }
        Map<String, Integer> count = new HashMap<>();
        List<String> from = new ArrayList<>();
        for (var s : sections) {
            String title = s.getTitle();
            if (count.containsKey(title)) {
                int id = count.get(title) + 1;
                count.put(title, id);
                title = title + id;
            } else {
                count.put(title, 1);
            }
            from.add(title);
        }
        movieDetail.setVod_play_from(String.join("$$$", from));
        movieDetail.setVod_play_url(sections.stream().map(e -> build(e.getEpisodes())).collect(Collectors.joining("$$$")));
        result.getList().add(movieDetail);

        result.setHeader("{\"Referer\":\"https://www.bilibili.com\"}");
        log.debug("{}: {}", tid, result);
        return result;
    }

    private String build(List<BiliBiliSeasonInfo> list) {
        return list.stream().map(e -> getTitle(e) + "$" + buildPlayUrl(e)).collect(Collectors.joining("#"));
    }

    private String getTitle(BiliBiliSeasonInfo info) {
        String title = info.getTitle();
        if (StringUtils.isNotBlank(info.getLong_title())) {
            title = info.getLong_title().contains(info.getTitle()) ? info.getLong_title() : info.getTitle() + "." + info.getLong_title();
        } else if (StringUtils.isNotBlank(info.getTitleFormat())) {
            title = info.getTitleFormat().contains(info.getTitle()) ? info.getTitleFormat() : info.getTitle() + "." + info.getTitleFormat();
        }
        if (StringUtils.isNotBlank(info.getBadge())) {
            title += " " + info.getBadge();
        }
        return title;
    }

    public MovieList getSearchPlaylist(String tid, BiliSession s) {
        String[] parts = tid.split("\\$");
        String wd = parts[1];
        int type = Integer.parseInt(parts[2]);
        int page = Integer.parseInt(parts[3]);
        MovieList result = new MovieList();

        if (s.searchPlaylist != null && page == s.searchPage && wd.equals(s.keyword)) {
            result.getList().add(s.searchPlaylist);
            return result;
        }

        HttpEntity<Void> entity = buildHttpEntity(null);

        List<BiliBiliSearchResult.Video> list = new ArrayList<>();

        s.searchPage = page;
        int size = type > 0 ? 1 : 2;
        int start = page * size;
        int end = start + size;

        for (int i = start; i < end; i++) {
            String url = String.format(SEARCH_API, "video", wd, getSort(type), "0", i + 1);
            ResponseEntity<BiliBiliSearchResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSearchResponse.class);
            List<BiliBiliSearchResult.Video> videos = response.getBody().getData().getResult();
            list.addAll(videos);
        }

        long seconds = list.stream().map(BiliBiliSearchResult.Video::getDuration).mapToLong(Utils::durationToSeconds).sum();
        s.searchPlaylist = new MovieDetail();
        s.searchPlaylist.setVod_id("search$" + wd + "$0$" + page);
        s.searchPlaylist.setVod_name(wd + "合集" + (page + 1));
        s.searchPlaylist.setVod_tag(FILE);
        s.searchPlaylist.setVod_pic(getListPic());
        s.searchPlaylist.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
        s.searchPlaylist.setVod_play_url(playUrl);
        s.searchPlaylist.setVod_content("共" + list.size() + "个视频");
        s.searchPlaylist.setVod_remarks(Utils.secondsToDuration(seconds));
        result.getList().add(s.searchPlaylist);

        return result;
    }

    private <T> HttpEntity<T> buildHttpEntity(T data, boolean urlencoded) {
        return buildHttpEntity(data, urlencoded, new HashMap<>());
    }

    private <T> HttpEntity<T> buildHttpEntity(T data, Map<String, String> customHeaders) {
        return buildHttpEntity(data, false, customHeaders);
    }

    private <T> HttpEntity<T> buildHttpEntity(T data, boolean urlencoded, Map<String, String> customHeaders) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9,zh-CN;q=0.8,zh;q=0.7,ja;q=0.6,zh-TW;q=0.5");
        headers.set(HttpHeaders.ACCEPT, "*/*");
        headers.set(HttpHeaders.USER_AGENT, Utils.getUserAgent());
        if (urlencoded) {
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        }
        for (Map.Entry<String, String> entry : customHeaders.entrySet()) {
            headers.set(entry.getKey(), entry.getValue());
        }
        String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
        boolean own = StringUtils.isNotBlank(cookie) && !BILIBILI_CODE.equals(cookie);
        if (own) {
            String refreshed = biliCookieRefreshService.refreshIfNeeded(cookie);
            cookie = refreshed == null ? cookie : refreshed;
        } else {
            cookie = getCookie(cookie);
        }
        // 点赞/投币/收藏等风控校验要求设备指纹已在服务端建档(未建档=buvid3 裸值被拒 -403),缺失时统一在此建档
        headers.set(HttpHeaders.COOKIE, ensureDeviceProfile(cookie.trim(), own));
        return new HttpEntity<>(data, headers);
    }

    private <T> HttpEntity<T> buildHttpEntity(T data) {
        return buildHttpEntity(data, false);
    }

    private BiliBiliInfo getInfo(String bvid) {
        if (bvid.startsWith("av")) {
            bvid = BiliBiliUtils.av2bv(Long.parseLong(bvid.substring(2)));
        }
        // 负缓存:Caffeine loader 返 null 不落缓存,已删视频每请求都重打 INFO_API(重试风暴) —— 短 TTL 直接抛 404
        if (infoMissCache.getIfPresent(bvid) != null) {
            throw new NotFoundException("视频不存在或已删除: " + bvid);
        }
        BiliBiliInfoResponse infoResponse = restTemplate.getForObject(INFO_API + bvid, BiliBiliInfoResponse.class);
        log.debug("get info {} : {}", INFO_API + bvid, infoResponse);
        if (infoResponse.getCode() == 0) {
            return infoResponse.getData();
        } else {
            log.warn("get BiliBili video info failed: {}", infoResponse.getMessage());
            infoMissCache.put(bvid, Boolean.TRUE);
        }
        throw new NotFoundException("视频不存在或已删除: " + bvid);
    }

    private String getToken(long aid, long cid, String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.REFERER, "https://api.bilibili.com/");
        headers.set(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9,zh-CN;q=0.8,zh;q=0.7,ja;q=0.6,zh-TW;q=0.5");
        headers.set(HttpHeaders.ACCEPT, "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7");
        headers.set(HttpHeaders.USER_AGENT, "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36");
        headers.set(HttpHeaders.COOKIE, cookie);

        HttpEntity<Void> entity = new HttpEntity<>(null, headers);
        String url = String.format(TOKEN_API, aid, cid);
        log.debug("token url: {}", url);
        ResponseEntity<BiliBiliTokenResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliTokenResponse.class);
        return response.getBody().getData().getToken();
    }

    /** 播放 id 解析:aid-cid(UGC)/ aid-cid-epId(番剧);第三段为番剧 epId */
    record PlayId(String aid, String cid, String epId) {
    }

    static PlayId parsePlayId(String bvid) {
        String[] parts = bvid.split("-");
        if (parts.length < 2) {
            return new PlayId(bvid, null, null);
        }
        return new PlayId(parts[0], parts[1], parts.length >= 3 ? parts[2] : null);
    }

    /** playurl 响应无可播内容:错误码/data 缺失,或 B站风控软拦截——命中时 code=0 但 data 只含
     *  v_voucher 无 durl/dash(不发错误码),缺失 Referer 的请求高概率命中(#1075)。 */
    static boolean isPlayUrlEmpty(Resp body) {
        if (body == null || body.getCode() != 0) {
            return true;
        }
        Data data = body.getData() == null ? body.getResult() : body.getData();
        if (data == null) {
            return true;
        }
        return data.getDash() == null && data.getVideoInfo() == null
                && (data.getDurl() == null || data.getDurl().isEmpty())
                && (data.getDurls() == null || data.getDurls().isEmpty());
    }

    /** 非 dash 消费方只读 durl,空判定按 durl 口径。 */
    static boolean isPlayUrlEmpty(BiliBiliPlayResponse body) {
        if (body == null || body.getCode() != 0) {
            return true;
        }
        BiliBiliPlay data = body.getData() == null ? body.getResult() : body.getData();
        return data == null || data.getDurl() == null || data.getDurl().isEmpty();
    }

    public Map<String, Object> getPlayUrl(String bvid, boolean dash, String client) throws IOException {
        // 「强制dash视频格式」(bilibili_dash,既有 B站设置)开启时 t4 跳过短地址短路:
        // /proxy/{token}/{playId} 契约只装一条 URL,装不下 DASH 分离的音视频两轨,
        // 须走下方完整解析出(代理化)MPD
        if ("t4".equals(client) && !appProperties.isSupportDash()) {
            // T4 短代理地址 /proxy/{token}/{id}:回源解析延后到真正拉流时——每次拉流取新鲜
            // durl(B站 url 时效、PCDN 择优都是当下的),playerContent 零 B站 API 调用
            String proxyUrl = buildT4ProxyUrl(bvid);
            if (proxyUrl != null) {
                Map<String, Object> result = new HashMap<>();
                result.put("url", proxyUrl);
                result.put("parse", 0);
                result.put("jx", 0);
                return result;
            }
            // 无请求上下文等异常场景回落:就地解析并走 live-proxy 包装(旧形态)
        }
        Map<String, Object> result = new HashMap<>();
        List<String> qns = appProperties.getQns();
        dash = dash || appProperties.isSupportDash() || DashUtils.isClientSupport(client);
        // T4 族默认强制单文件 durl(FLV/MP4):通用壳子的内核(系统播放器/ijk)不支持音视频分离的
        // DASH MPD,只有 exo 系(FongMi)能播;单文件经代理直出即可播(画质随 durl 上限,封顶 1080P)。
        // 「强制dash视频格式」(bilibili_dash,既有 B站设置)开启时 t4/t4d 跟随出 DASH(1080P+/4K/HDR):
        // t4=代理化 MPD(BaseURL 走 live-proxy,壳子零头要求不变,但要求内核支持 DASH);
        // t4d=原始两轨直链+脱敏头。t4p 恒单文件——/proxy 短代理回源契约只装一条 URL
        if (client != null && client.startsWith("t4")) {
            if ("t4p".equals(client) || !appProperties.isSupportDash()) {
                dash = false;
            } else {
                dash = true;
            }
        }
        // T4(全走服务端,X-CLIENT: t4):播放地址改写为 live-proxy 服务端地址——
        // B站 CDN 分片要求 Referer/UA,设备端由 spring.jar VideoStreamProxy 补头,T4 由代理端补,
        // 客户端对 CDN 零头要求(也天然免疫 FongMi type4 对播放响应 header 的站点头覆盖)
        java.util.function.UnaryOperator<String> urlWrapper =
                "t4".equals(client) && liveProxyService != null ? liveProxyService::buildProxyUrl : null;
        String aid;
        String cid;
        String epId = null;
        PlayId playId = bvid.contains("-") ? parsePlayId(bvid) : null;
        if (playId != null && playId.cid() != null) {
            aid = playId.aid();
            cid = playId.cid();
            epId = playId.epId();
        } else {
            BiliBiliInfo info = cache.get(bvid);
            aid = String.valueOf(info.getAid());
            cid = String.valueOf(info.getCid());
        }
        // 悬停预览雪碧图(/x/player/videoshot)与 playurl 解析并发拉取,不增起播延迟;
        // 与 actions 同属 gui 设备端增强,失败/无数据静默无预览,不影响播放
        java.util.concurrent.CompletableFuture<Map<String, Object>> previewFuture =
                "gui".equals(client)
                        ? java.util.concurrent.CompletableFuture.supplyAsync(() -> getPreviewThumbs(aid, cid))
                        : null;
        HttpEntity<Void> entity;

        if (epId != null) {
            // 番剧/影视必须走 pgc 端点并带 ep_id(无需 WBI):UGC 端点对 pgc 内容会把 dash 钉在 1080P,
            // accept 里列着 4K/HDR 也不发轨;pgc 端点按 ep 权限放行,非大会员实测可得 125/120
            String url = String.format(PLAY_API1, aid, cid, epId, dash ? FN_VAL : 0);
            entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
            log.debug("bvid: {} dash: {}  url: {}", bvid, dash, url);
            ResponseEntity<Resp> response = restTemplate.exchange(url, HttpMethod.GET, entity, Resp.class);
            Resp body = response.getBody();
            log.debug("url: {}  response: {}", url, body);
            if (isPlayUrlEmpty(body)) {
                log.warn("获取失败或风控软拦截: {} {}", body == null ? -1 : body.getCode(), body == null ? "" : body.getMessage());
                url = String.format(PLAY_API2, aid, cid);
                response = restTemplate.exchange(url, HttpMethod.GET, entity, Resp.class);
                body = response.getBody();
                log.debug("url: {}  response: {}", url, body);
                if (isPlayUrlEmpty(body)) {
                    throw new IOException("B站返回播放信息为空(疑似风控软拦截 v_voucher),请稍后重试: " + bvid);
                }
            }
            result = DashUtils.convert(body, qns, client, urlWrapper);
        } else {
            Map<String, Object> map = new HashMap<>();
            map.put("avid", aid);
            map.put("cid", cid);
            map.put("qn", 127);
            map.put("fourk", 1);
            map.put("fnval", dash ? FN_VAL : 0);

            // playurl 风控校验要求 Referer:缺失时 B站高概率软拦截,code=0 但 data 只含 v_voucher
            // 无 durl/dash(不发错误码)——dash 分支 200+空 url、非 dash 分支 durl 越界 500(#1075)
            entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
            getKeys(entity);
            String url = PLAY_API + "?" + Utils.encryptWbi(map, imgKey, subKey);

            log.debug("bvid: {} dash: {}  url: {}", bvid, dash, url);

            if (dash) {
                ResponseEntity<Resp> response = restTemplate.exchange(url, HttpMethod.GET, entity, Resp.class);
                Resp body = response.getBody();
                log.debug("url: {}  response: {}", url, body);
                if (isPlayUrlEmpty(body)) {
                    log.warn("获取失败或风控软拦截: {} {}", body == null ? -1 : body.getCode(), body == null ? "" : body.getMessage());

                    entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
                    url = String.format(PLAY_API2, aid, cid);
                    response = restTemplate.exchange(url, HttpMethod.GET, entity, Resp.class);
                    body = response.getBody();
                    log.debug("url: {}  response: {}", url, body);
                    if (isPlayUrlEmpty(body)) {
                        throw new IOException("B站返回播放信息为空(疑似风控软拦截 v_voucher),请稍后重试: " + bvid);
                    }
                }

                result = DashUtils.convert(body, qns, client, urlWrapper);
            } else {
                ResponseEntity<BiliBiliPlayResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliPlayResponse.class);
                BiliBiliPlayResponse res = response.getBody();
                log.debug("getPlayUrl url: {}  response: {}", url, res);
                if (isPlayUrlEmpty(res)) {
                    log.warn("获取失败或风控软拦截: {} {}", res == null ? -1 : res.getCode(), res == null ? "" : res.getMessage());
                    // pgc 端点对 UGC 恒 -404,非 dash 重试仍打 wbi 端点(换新 entity)
                    entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
                    response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliPlayResponse.class);
                    res = response.getBody();
                    log.debug("getPlayUrl url: {}  response: {}", url, res);
                    if (isPlayUrlEmpty(res)) {
                        throw new IOException("B站返回播放信息为空(疑似风控软拦截 v_voucher),请稍后重试: " + bvid);
                    }
                }

                BiliBiliPlay data = res.getData() == null ? res.getResult() : res.getData();
                result.put("url", urlWrapper != null ? urlWrapper.apply(data.getDurl().get(0).getUrl()) : data.getDurl().get(0).getUrl());
            }
        }
        String cookie = entity.getHeaders().getFirst("Cookie");
        Map<String, String> headers = new HashMap<>();
        headers.put(HttpHeaders.REFERER, "https://www.bilibili.com");
        headers.put(HttpHeaders.COOKIE, cookie);
        headers.put(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
        result.put("header", headers);

        // t4p(代理解析态)只消费 url:跳过 player/wbi/v2(字幕/章节)请求,回源上游调用减半
        if (!"t4p".equals(client)) {
            BiliBiliV2Info playerInfo = getPlayerInfo(aid, cid);
            result.put("subs", getSubtitles(playerInfo));
            result.put("chapters", getChapters(playerInfo));

            result.put("danmaku", List.of(Map.of("name", "哔哩哔哩弹幕", "url", "https://comment.bilibili.com/" + cid + ".xml")));
        }

        if ("gui".equals(client)) {
            // atv-player 详情动作(点赞/投币/收藏/稍后再看):状态查询并发,失败兜底默认态不影响播放
            java.util.concurrent.CompletableFuture<List<Map<String, Object>>> actionsFuture =
                    java.util.concurrent.CompletableFuture.supplyAsync(() -> getActions(aid));
            result.put("actions", actionsFuture.join());
            Map<String, Object> previewThumbs = previewFuture == null ? null : previewFuture.join();
            if (previewThumbs != null) {
                result.put("preview_thumbs", previewThumbs);
            }
        }

        if (appProperties.isHeartbeat()) {
            heartbeat(aid, cid);
        }

        if ("t4".equals(client)) {
            // T4 最小响应:只保留代理播放地址。header 里的账号 Cookie(SESSDATA/bili_jct)
            // 会整串泄给客户端,违背"凭证不出服务器"原则(代理端已补 Referer/UA,客户端零头要求);
            // 字幕/弹幕/章节为设备端增强,跨端壳子消费不了,一并裁掉。
            // durl 分支无 DashUtils 参与,补直链播放标记(缺省会被播放器当 1 走网页嗅探)
            result.remove("header");
            result.remove("subs");
            result.remove("danmaku");
            result.remove("chapters");
            result.putIfAbsent("parse", 0);
        }

        if ("t4d".equals(client)) {
            // T4 直连优先(t4_proxy_mode=direct):原始 durl 直链直出,字节流不经服务器,省带宽;
            // 但凭证不出服务器——header 剔除整串 Cookie,只留 Referer/UA 由壳子代发(带头能力
            // 参差的通用壳子可能播不出,故该模式为 opt-in 而非默认);设备端增强同 t4 裁掉,
            // 并补直链播放标记(缺省会被播放器当 1 走网页嗅探)
            Map<String, String> directHeaders = new HashMap<>();
            directHeaders.put(HttpHeaders.REFERER, "https://www.bilibili.com");
            directHeaders.put(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
            result.put("header", directHeaders);
            result.remove("subs");
            result.remove("danmaku");
            result.remove("chapters");
            result.putIfAbsent("parse", 0);
        }

        log.debug("getPlayUrl: {} {}", bvid, result);
        return result;
    }

    /**
     * /proxy/{token}/{id} 回源:t4p(T4 代理解析态)强制单文件、不包装不裁剪,取当次 durl 直链。
     * 短缓存按 playId 键(解析与 token 无关,B站账号为服务器全局):播放器断线重连/同视频重播
     * 免重复打 playurl(风控敏感端点),TTL 跟随直链自带 deadline,不越过其失效点。
     */
    public String resolvePlayUrlForProxy(String playId) throws IOException {
        String cached = t4ProxyUrlCache.getIfPresent(playId);
        if (cached != null) {
            return cached;
        }
        Map<String, Object> result = getPlayUrl(playId, false, "t4p");
        String url = result.get("url") == null ? "" : result.get("url").toString();
        if (!url.isBlank()) {
            t4ProxyUrlCache.put(playId, url);
        }
        return url;
    }

    /** T4 代理直链缓存:每条 TTL 按 URL 自身 deadline 收紧(上限 30min,余量 5min,无时效参数兜底 10min)。 */
    private final Cache<String, String> t4ProxyUrlCache = Caffeine.newBuilder()
            .maximumSize(300)
            .expireAfter(new com.github.benmanes.caffeine.cache.Expiry<String, String>() {
                @Override
                public long expireAfterCreate(String key, String url, long currentTime) {
                    return java.util.concurrent.TimeUnit.SECONDS.toNanos(t4ProxyUrlTtlSeconds(url));
                }

                @Override
                public long expireAfterUpdate(String key, String url, long currentTime, long currentDuration) {
                    return expireAfterCreate(key, url, currentTime);
                }

                @Override
                public long expireAfterRead(String key, String url, long currentTime, long currentDuration) {
                    return currentDuration;
                }
            })
            .build();

    private static final java.util.regex.Pattern URL_DEADLINE_PARAM =
            java.util.regex.Pattern.compile("[?&](?:deadline|e)=(\\d{9,13})");

    /** TTL 秒数 = min(30min, deadline 剩余 - 5min);deadline 已过/缺失/非数字兜底 10min(过期为 0=即过期重解析)。 */
    static long t4ProxyUrlTtlSeconds(String url) {
        long now = System.currentTimeMillis() / 1000;
        java.util.regex.Matcher matcher = URL_DEADLINE_PARAM.matcher(url);
        if (matcher.find()) {
            try {
                long expire = Long.parseLong(matcher.group(1));
                if (expire > 10_000_000_000L) {
                    expire /= 1000; // 毫秒级(13 位)兼容
                }
                return Math.max(0, Math.min(1800, expire - now - 300));
            } catch (NumberFormatException ignored) {
                // e=exp 之类的非数字占位值走兜底
            }
        }
        return 600;
    }

    /** T4 短代理地址 /proxy/bilibili/{token}/{playId};无请求上下文/依赖缺失(单测旧构造)返回 null 走回落形态。 */
    private String buildT4ProxyUrl(String playId) {
        if (subscriptionService == null) {
            return null;
        }
        try {
            String token = subscriptionService.getCurrentToken();
            return org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentRequest()
                    .scheme(Utils.publicScheme(appProperties.isEnableHttps())) // nginx https
                    .replacePath("/proxy/bilibili/" + (token == null || token.isBlank() ? "-" : token) + "/" + playId)
                    .replaceQuery(null)
                    .build()
                    .toUriString();
        } catch (Exception e) {
            log.debug("build t4 proxy url failed: {}", playId, e);
            return null;
        }
    }

    /** player/wbi/v2 一次返回字幕与分段章节(view_points),供 getPlayUrl 组装;失败返回 null,字幕/章节各自兜底为空。 */
    private BiliBiliV2Info getPlayerInfo(String aid, String cid) {
        try {
            Map<String, Object> map = new HashMap<>();
            map.put("aid", aid);
            map.put("cid", cid);
            map.put("isGaiaAvoided", false);
            map.put("web_location", 1315873);
            map.put("dm_img_list", "[]");
            map.put("dm_img_inter", "{\"ds\":[{\"t\":1,\"c\":\"\",\"p\":[330,110,110],\"s\":[61,61,122]}],\"wh\":[6025,5600,11],\"of\":[316,632,316]}");
            map.put("dm_img_str", BiliBiliUtils.getDmString(35));
            map.put("dm_cover_img_str", BiliBiliUtils.getDmString(110));

            HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
            getKeys(entity);
            String url = PLAYER2 + "?" + Utils.encryptWbi(map, imgKey, subKey);

            ResponseEntity<BiliBiliV2InfoResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliV2InfoResponse.class);
            log.debug("get player info: {}", url);
            return response.getBody().getData();
        } catch (Exception e) {
            log.warn("", e);
            return null;
        }
    }

    private List<Sub> getSubtitles(BiliBiliV2Info info) {
        boolean allAi = true;
        List<Sub> list = new ArrayList<>();
        if (info == null || info.getSubtitle() == null) {
            return list;
        }
        for (BiliBiliV2Info.Subtitle subtitle : info.getSubtitle().getSubtitles()) {
            if (StringUtils.isBlank(subtitle.getSubtitle_url())) {
                continue;
            }
            if (subtitle.getLan_doc().contains("中文") && (subtitle.getLan_doc().contains("自动生成") || subtitle.getLan_doc().contains("自动翻译"))) {
                continue;
            }
            if (!subtitle.getLan().startsWith("ai-")) {
                allAi = false;
            }
            Sub sub = new Sub();
            sub.setName(subtitle.getLan_doc());
            sub.setLang(subtitle.getLan());
            sub.setFormat("application/x-subrip");
            sub.setUrl(fixSubtitleUrl(subtitle.getSubtitle_url()));
            if (subtitle.getLan().startsWith("ai-")) {
                sub.setFlag(4);
            }
            list.add(sub);
        }
        log.debug("subtitles: {}", list);
        return list;
    }

    /** /x/player/videoshot:B站进度条悬停预览雪碧图(每张 cols×rows 帧,帧起始秒在 index[1:])。
     *  归一化成 atv-player 的 preview_thumbs 声明;无数据/失败返回 null,悬停回退纯文字提示。 */
    private Map<String, Object> getPreviewThumbs(String aid, String cid) {
        try {
            JsonNode node = getJsonNode(String.format(VIDEOSHOT_API, aid, cid));
            if (node == null || node.path("code").asInt(-1) != 0) {
                return null;
            }
            JsonNode data = node.path("data");
            JsonNode images = data.path("image");
            int cols = data.path("img_x_len").asInt(0);
            int rows = data.path("img_y_len").asInt(0);
            int width = data.path("img_x_size").asInt(0);
            int height = data.path("img_y_size").asInt(0);
            JsonNode index = data.path("index");
            if (!images.isArray() || images.isEmpty() || cols <= 0 || rows <= 0
                    || width <= 0 || height <= 0 || !index.isArray() || index.size() < 2) {
                return null;
            }
            List<String> urls = new ArrayList<>();
            for (JsonNode image : images) {
                String url = image.asText("");
                if (!url.isEmpty()) {
                    // B站下发协议相对地址(//i0.hdslb.com/...),补全协议
                    urls.add(url.startsWith("//") ? "https:" + url : url);
                }
            }
            if (urls.isEmpty()) {
                return null;
            }
            // index[0] 恒 0 = "无"哨兵,帧时间表在 index[1:](首帧 0 秒)
            List<Integer> times = new ArrayList<>();
            for (int i = 1; i < index.size(); i++) {
                times.add(index.get(i).asInt(0));
            }
            Map<String, Object> result = new HashMap<>();
            result.put("urls", urls);
            result.put("cols", cols);
            result.put("rows", rows);
            result.put("w", width);
            result.put("h", height);
            result.put("times", times);
            result.put("num", Math.min(times.size(), urls.size() * cols * rows));
            return result;
        } catch (Exception e) {
            log.debug("videoshot failed: aid={} cid={} {}", aid, cid, e.getMessage());
            return null;
        }
    }

    /** B站分段章节(view_points)→ {from,to,title};章节随 cid 不可变,播放时直出。 */
    List<Map<String, Object>> getChapters(BiliBiliV2Info info) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (info == null) {
            return list;
        }
        for (BiliBiliV2Info.ViewPoint point : info.getView_points()) {
            if (point == null || StringUtils.isBlank(point.getContent())) {
                continue;
            }
            Map<String, Object> chapter = new HashMap<>();
            chapter.put("from", point.getFrom());
            chapter.put("to", point.getTo());
            chapter.put("title", point.getContent().trim());
            list.add(chapter);
        }
        return list;
    }

    /** 详情动作(点赞/投币/收藏/稍后再看)按钮清单:未登录(无 csrf)禁用并提示;状态查询失败兜底默认态。 */
    List<Map<String, Object>> getActions(String aid) {
        List<Map<String, Object>> actions = new ArrayList<>();
        String cookie = resolveCookie();
        String csrf = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct");
        if (StringUtils.isBlank(csrf)) {
            actions.add(action("like", "like", "点赞", false, false, "未登录 B站,请先在设置中配置 Cookie"));
            actions.add(action("coin", "coin", "投币", false, false, "未登录 B站,请先在设置中配置 Cookie"));
            actions.add(action("favorite", "favorite", "收藏", false, false, "未登录 B站,请先在设置中配置 Cookie"));
            actions.add(action("watchlater", "watchlater", "稍后再看", false, false, "未登录 B站,请先在设置中配置 Cookie"));
            return actions;
        }
        // 探针:SESSDATA 失效(如内置共享 cookie 过期)上游回 -101,按钮禁用提示更新而非可点必败
        JsonNode likeNode = getJsonNode(String.format(HAS_LIKE_API, aid));
        if (likeNode != null && likeNode.path("code").asInt(0) == -101) {
            actions.add(action("like", "like", "点赞", false, false, "B站账号未登录或已过期,请更新 Cookie"));
            actions.add(action("coin", "coin", "投币", false, false, "B站账号未登录或已过期,请更新 Cookie"));
            actions.add(action("favorite", "favorite", "收藏", false, false, "B站账号未登录或已过期,请更新 Cookie"));
            actions.add(action("watchlater", "watchlater", "稍后再看", false, false, "B站账号未登录或已过期,请更新 Cookie"));
            return actions;
        }
        var coinFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> coinCount(aid));
        var favFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> isFavoured(aid));
        var watchLaterFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> isInWatchLater(aid));
        boolean liked = likeNode != null && likeNode.path("data").asInt(0) == 1;
        int coins = coinFuture.join();
        boolean favoured = favFuture.join();
        boolean watchLater = watchLaterFuture.join();

        actionStates.put(aid, new ActionState(liked, coins, favoured, watchLater));
        // 状态入文案 + icon 字段(客户端按 active 切换 filled/outline 图标),点击后即时可见
        return buildActions(liked, coins, favoured, watchLater);
    }

    private List<Map<String, Object>> buildActions(boolean liked, int coins, boolean favoured, boolean watchLater) {
        List<Map<String, Object>> actions = new ArrayList<>();
        actions.add(action("like", "like", liked ? "已点赞" : "点赞", liked, true, liked ? "已点赞,点击取消" : "点赞"));
        actions.add(action("coin", "coin", coins > 0 ? "已投币×" + coins : "投币", coins > 0, coins < 2,
                coins <= 0 ? "投 1 枚硬币" : "已投 " + coins + "/2 枚" + (coins < 2 ? ",点击再投 1 枚" : "")));
        actions.add(action("favorite", "favorite", favoured ? "已收藏" : "收藏", favoured, true,
                favoured ? "已收藏(默认收藏夹),点击取消" : "收藏到默认收藏夹"));
        // 「稍后再看」是列表名非动词,active 态沿用原标签(B站 web 同款),选中色/填充图标表达状态
        actions.add(action("watchlater", "watchlater", "稍后再看", watchLater, true,
                watchLater ? "已加入稍后再看,点击移出" : "加入稍后再看列表(上限 100 个)"));
        return actions;
    }

    private Map<String, Object> action(String id, String icon, String label, boolean active, boolean enabled, String tooltip) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("icon", icon);
        map.put("label", label);
        map.put("active", active);
        map.put("enabled", enabled);
        if (StringUtils.isNotBlank(tooltip)) {
            map.put("tooltip", tooltip);
        }
        return map;
    }

    /** atv-player 详情动作入口:点赞(toggle)/投币(+1,上限 2)/收藏(toggle 默认收藏夹)/稍后再看(toggle);返回刷新后的完整按钮清单。 */
    public Map<String, Object> runAction(String vodId, String action) {
        String aid = resolveAid(vodId);
        String cookie = resolveCookie();
        String csrf = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct");
        if (StringUtils.isBlank(csrf)) {
            throw new BadRequestException("未登录 B站,请先在设置中配置 Cookie");
        }
        // 翻转方向取加载时快照(客户端按钮所见):点击瞬间重查状态接口可能抖动出相反值,
        // 方向反了就表现为"要点两次";动作成功后的状态由动作本身推导并回写快照
        ActionState state = actionStates.get(aid, k -> new ActionState(hasLiked(aid), coinCount(aid), isFavoured(aid), isInWatchLater(aid)));
        boolean liked = state.liked;
        int coins = state.coins;
        boolean favoured = state.favoured;
        boolean watchLater = state.watchLater;
        switch (StringUtils.defaultString(action)) {
            case "like" -> liked = like(aid, csrf, liked);
            case "coin" -> coins = coin(aid, csrf, coins);
            case "favorite" -> favoured = favorite(aid, cookie, csrf, favoured);
            case "watchlater" -> watchLater = toggleWatchLater(aid, csrf, watchLater);
            default -> throw new BadRequestException("未知详情动作: " + action);
        }
        actionStates.put(aid, new ActionState(liked, coins, favoured, watchLater));
        Map<String, Object> result = new HashMap<>();
        result.put("actions", buildActions(liked, coins, favoured, watchLater));
        return result;
    }

    /** TVBox「操作」线路「点赞/投币/收藏/稍后再看」的 msg 回执文案:新状态由动作结果推导(runAction 成功必回写快照),不回查有延迟的状态接口。 */
    public String runActionText(String vodId, String action) {
        runAction(vodId, action);
        ActionState state = actionStates.getIfPresent(resolveAid(vodId));
        if (state == null) {
            return "操作已执行";
        }
        return switch (StringUtils.defaultString(action)) {
            case "like" -> state.liked ? "点赞成功" : "已取消点赞";
            case "coin" -> "投币成功: 已投 " + state.coins + "/2 枚";
            case "favorite" -> state.favoured ? "收藏成功(默认收藏夹)" : "已取消收藏";
            case "watchlater" -> state.watchLater ? "已加入稍后再看" : "已移出稍后再看";
            default -> "操作已执行";
        };
    }

    /** TVBox「操作」线路首条「互动状态」:零副作用,msg 回显点赞/投币/收藏/稍后再看当前状态;未登录/过期回显原因。 */
    public String getActionStatusText(String vodId) {
        String aid = resolveAid(vodId);
        List<Map<String, Object>> actions = getActions(aid);
        // 未登录/过期分支:按钮禁用且 tooltip 即原因(不落快照,不能读旧快照冒充当前状态)
        if (!Boolean.TRUE.equals(actions.get(0).get("enabled"))) {
            return String.valueOf(actions.get(0).getOrDefault("tooltip", "当前状态不可用"));
        }
        ActionState state = actionStates.getIfPresent(aid);
        if (state == null) {
            return "当前状态不可用";
        }
        return "点赞: " + (state.liked ? "已点赞" : "未点赞")
                + "  投币: " + (state.coins > 0 ? "已投 " + state.coins + "/2 枚" : "未投币")
                + "  收藏: " + (state.favoured ? "已收藏" : "未收藏")
                + "  稍后再看: " + (state.watchLater ? "已加入" : "未加入");
    }

    /**
     * atv-player 评论列表:root 空=主列表(x/v2/reply/wbi/main,mode 3=热门/2=最新,cursor 游标翻页,
     * 每条自带前几条子回复预览),root 非空=楼中楼(x/v2/reply/reply,pn/ps 翻页,免 WBI)。
     * 上游响应精简为扁平 Map 透出,不透传 member/vip 等大对象;12002 等错误码转异常文案。
     */
    public Map<String, Object> getComments(String vodId, int mode, String next, String root, int pn) {
        String aid = resolveAid(vodId);
        if (StringUtils.isNotBlank(root)) {
            if (!StringUtils.isNumeric(root.trim())) {
                throw new BadRequestException("无效的评论 ID: " + root);
            }
            // aid/root/pn 均为纯数字,无需编码;该接口不校验 WBI
            String url = String.format("%s?type=1&oid=%s&root=%s&pn=%d&ps=20",
                    REPLY_REPLY_API, aid, root.trim(), Math.max(1, pn));
            JsonNode body = fetchReplyJson(url, "楼中楼");
            JsonNode data = body.path("data");
            long upperMid = data.path("upper").path("mid").asLong(0);
            String rootRpid = data.path("root").path("rpid_str").asText(data.path("root").path("rpid").asText(""));
            List<Map<String, Object>> replies = new ArrayList<>();
            Map<String, String> names = new HashMap<>();
            for (JsonNode reply : data.path("replies")) {
                names.put(reply.path("rpid_str").asText(""), reply.path("member").path("uname").asText(""));
            }
            long selfMid = currentSelfMid();
            for (JsonNode reply : data.path("replies")) {
                Map<String, Object> map = buildComment(reply, upperMid, false, selfMid);
                // 楼中楼直答(root)不带前缀,层内互答显示「回复 @xxx」;父条不在本页则留空
                String parent = reply.path("parent_str").asText("");
                map.put("parent_uname", !parent.isEmpty() && !parent.equals(rootRpid) ? names.getOrDefault(parent, "") : "");
                replies.add(map);
            }
            Map<String, Object> result = new HashMap<>();
            result.put("count", data.path("page").path("count").asInt(0));
            result.put("page", data.path("page").path("num").asInt(Math.max(1, pn)));
            result.put("replies", replies);
            return result;
        }

        HttpEntity<Void> entity = buildHttpEntity(null);
        getKeys(entity);
        Map<String, Object> params = new HashMap<>();
        params.put("type", 1);
        params.put("oid", aid);
        params.put("mode", mode == 2 ? 2 : 3);
        if (StringUtils.isNotBlank(next)) {
            // next_offset 是「套着字符串皮的游标」,须作为紧凑 JSON 字符串值嵌进 pagination_str;
            // Spring 注入的 objectMapper 开了 INDENT_OUTPUT(多行+空格),空格经 URLEncoder 变 '+'
            // 与官方验签重编码(%20)不一致 → -403 访问权限不足,必须用无美化 mapper
            try {
                params.put("pagination_str", COMPACT_JSON.writeValueAsString(Map.of("offset", next.trim())));
            } catch (JsonProcessingException e) {
                throw new BadRequestException("无效的评论分页参数");
            }
        }
        String url = REPLY_MAIN_API + "?" + Utils.encryptWbiRfc3986(params, imgKey, subKey);
        JsonNode body = fetchReplyJson(url, "评论");
        JsonNode data = body.path("data");
        JsonNode cursor = data.path("cursor");
        long upperMid = data.path("upper").path("mid").asLong(0);
        List<Map<String, Object>> comments = new ArrayList<>();
        // UP 置顶评论置首(top.upper),后台置顶(top.admin)不并:与 B站 web 展示一致
        long selfMid = currentSelfMid();
        JsonNode top = data.path("top").path("upper");
        if (top.isObject() && !top.isNull()) {
            comments.add(buildComment(top, upperMid, true, selfMid));
        }
        for (JsonNode reply : data.path("replies")) {
            comments.add(buildComment(reply, upperMid, false, selfMid));
        }
        Map<String, Object> result = new HashMap<>();
        result.put("count", cursor.path("all_count").asInt(0));
        result.put("is_end", cursor.path("is_end").asBoolean(false));
        result.put("next_offset", cursor.path("pagination_reply").path("next_offset").asText(""));
        result.put("comments", comments);
        return result;
    }

    /**
     * atv-player 评论点赞(x/v2/reply/action,action 1=赞/0=取消,点赞同时消点踩)。
     * 返回动作后状态;未登录(无 csrf)与上游错误码转文案抛出。
     */
    public Map<String, Object> runCommentAction(String vodId, String rpid, int action) {
        String aid = resolveAid(vodId);
        String normalizedRpid = StringUtils.defaultString(rpid).trim();
        if (!StringUtils.isNumeric(normalizedRpid)) {
            throw new BadRequestException("无效的评论 ID: " + rpid);
        }
        String cookie = resolveCookie();
        String csrf = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct");
        if (StringUtils.isBlank(csrf)) {
            throw new BadRequestException("未登录 B站,请先在设置中配置 Cookie");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("type", "1");
        form.add("oid", aid);
        form.add("rpid", normalizedRpid);
        form.add("action", action == 1 ? "1" : "0");
        form.add("csrf", csrf);
        // 12011 不合法的赞或踩:重复请求同方向时上游偶发,幂等视作成功
        postForm(REPLY_ACTION_API, form, "https://www.bilibili.com/", 12011);
        Map<String, Object> result = new HashMap<>();
        result.put("liked", action == 1);
        return result;
    }

    /**
     * atv-player 发评论(x/v2/reply/add):root/parent 空=视频顶层评论(form 不带两者),
     * 回复一级评论 root=parent=该评论 rpid,楼中楼内互答 root=根 rpid/parent=被回复行。
     * 返回上游 data.reply 精简后的新评论对象(含 rpid/member/content 等),
     * 客户端据此本地插入免整页刷新;敏感词/频率等错误码转文案抛出。
     */
    public Map<String, Object> runCommentReply(String vodId, String root, String parent, String message) {
        String aid = resolveAid(vodId);
        String normalizedRoot = StringUtils.defaultString(root).trim();
        String normalizedParent = StringUtils.defaultString(parent).trim();
        if (StringUtils.isBlank(normalizedParent)) {
            normalizedParent = normalizedRoot;
        }
        if (StringUtils.isBlank(normalizedRoot)) {
            // 顶层评论不带 root/parent,孤传 parent 不成形,一并忽略
            normalizedParent = "";
        }
        String normalizedMessage = StringUtils.defaultString(message).trim();
        if (StringUtils.isNotBlank(normalizedRoot) && !StringUtils.isNumeric(normalizedRoot + normalizedParent)) {
            throw new BadRequestException("无效的评论 ID");
        }
        if (normalizedMessage.isEmpty() || normalizedMessage.length() > 1000) {
            throw new BadRequestException("评论内容须为 1-1000 字");
        }
        String cookie = resolveCookie();
        String csrf = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct");
        if (StringUtils.isBlank(csrf)) {
            throw new BadRequestException("未登录 B站,请先在设置中配置 Cookie");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("type", "1");
        form.add("oid", aid);
        if (StringUtils.isNotBlank(normalizedRoot)) {
            form.add("root", normalizedRoot);
            form.add("parent", normalizedParent);
        }
        form.add("message", normalizedMessage);
        form.add("plat", "1");
        form.add("csrf", csrf);
        JsonNode body = postForm(REPLY_ADD_API, form, "https://www.bilibili.com/");
        // 「作者」标签=视频 UP 主(曾误传登录 mid 致自己的回复全被标作者);「我」标签=当前账号
        long upMid = ownerMidOf(vodId);
        Map<String, Object> result = new HashMap<>();
        result.put("comment", buildComment(body.path("data").path("reply"), upMid, false, currentSelfMid()));
        return result;
    }

    /**
     * atv-player 发送弹幕(x/v2/dm/post,query 带 WBI 签名,form 带内容):
     * oid=cid(条目 id 无 cid 段时回落视频首个分P),rnd=微秒时间戳(免 90s 冷却降到 5s)。
     * 模式仅开放 1=滚动/4=底部/5=顶部;36701 敏感词、36703 频率等上游错误码转文案抛出。
     * 签名后的 query 均为字母数字安全字符,postForm 的 String url 模板展开无二次编码风险。
     */
    public Map<String, Object> postDanmaku(String vodId, String message, Long progress, Integer mode, Integer color, Integer fontsize) {
        String aid = resolveAid(vodId);
        String cid = resolveCid(vodId);
        String normalizedMessage = StringUtils.defaultString(message).trim();
        if (normalizedMessage.isEmpty() || normalizedMessage.length() > 100) {
            throw new BadRequestException("弹幕内容须为 1-100 字");
        }
        int normalizedMode = mode != null && (mode == 1 || mode == 4 || mode == 5) ? mode : 1;
        int normalizedColor = color != null && color > 0 ? color : 0xFFFFFF;
        int normalizedFontsize = fontsize != null && fontsize >= 12 && fontsize <= 64 ? fontsize : 25;
        long normalizedProgress = progress != null ? Math.max(0, progress) : 0;
        String cookie = resolveCookie();
        String csrf = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct");
        if (StringUtils.isBlank(csrf)) {
            throw new BadRequestException("未登录 B站,请先在设置中配置 Cookie");
        }
        HttpEntity<Void> entity = buildHttpEntity(null);
        getKeys(entity);
        Map<String, Object> query = new HashMap<>();
        query.put("web_location", 1315873);
        String url = DM_POST_API + "?" + Utils.encryptWbiRfc3986(query, imgKey, subKey);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("type", "1");
        form.add("oid", cid);
        form.add("msg", normalizedMessage);
        form.add("aid", aid);
        form.add("progress", String.valueOf(normalizedProgress));
        form.add("color", String.valueOf(normalizedColor));
        form.add("fontsize", String.valueOf(normalizedFontsize));
        form.add("pool", "0");
        form.add("mode", String.valueOf(normalizedMode));
        form.add("rnd", String.valueOf(System.currentTimeMillis() * 1000));
        form.add("csrf", csrf);
        JsonNode body = postForm(url, form, videoReferer(aid));
        Map<String, Object> result = new HashMap<>();
        JsonNode data = body.path("data");
        result.put("dmid", data.path("dmid_str").asText(data.path("dmid").asText("")));
        return result;
    }

    /** 评论正文内嵌表情(content.emote,key=[xxx])与图片评论(content.pictures)透传,供客户端渲染图片。 */
    private void appendCommentImages(JsonNode content, Map<String, Object> map) {
        List<Map<String, Object>> emotes = new ArrayList<>();
        JsonNode emoteNode = content.path("emote");
        if (emoteNode.isObject()) {
            emoteNode.fields().forEachRemaining(entry -> {
                String url = entry.getValue().path("url").asText("");
                if (!url.isEmpty()) {
                    Map<String, Object> emote = new HashMap<>();
                    emote.put("text", entry.getKey());
                    emote.put("url", url);
                    emote.put("size", entry.getValue().path("meta").path("size").asInt(1));
                    emotes.add(emote);
                }
            });
        }
        map.put("emotes", emotes);
        List<Map<String, Object>> pictures = new ArrayList<>();
        for (JsonNode picture : content.path("pictures")) {
            String url = picture.path("img_src").asText("");
            if (!url.isEmpty()) {
                Map<String, Object> item = new HashMap<>();
                item.put("url", url);
                item.put("width", picture.path("img_width").asInt(0));
                item.put("height", picture.path("img_height").asInt(0));
                pictures.add(item);
            }
        }
        map.put("pictures", pictures);
    }

    /** 当前登录账号 mid(cookie DedeUserID),用于评论 is_self 标识;未登录/缺失为 0。 */
    private long currentSelfMid() {
        try {
            return Long.parseLong(BiliCookieRefreshUtils.getCookieValue(resolveCookie(), "DedeUserID"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 视频条目 id→UP 主 mid(view 缓存),未命中为 0(新评论回传时判 is_up 用)。 */
    private long ownerMidOf(String vodId) {
        try {
            String aid = resolveAid(vodId);
            BiliBiliInfo info = cache.getIfPresent(BiliBiliUtils.av2bv(Long.parseLong(aid)));
            return info == null || info.getOwner() == null ? 0 : info.getOwner().getMid();
        } catch (Exception e) {
            return 0;
        }
    }

    private JsonNode fetchReplyJson(String url, String source) {
        HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com"));
        JsonNode body;
        try {
            // 必须传 URI 重载:exchange(String,...) 的模板处理器会把已编码 %XX 二次编码(%7B→%257B),
            // 上游解码后 pagination_str 不再是合法 JSON,验签失败回 -403 访问权限不足
            body = restTemplate.exchange(URI.create(url), HttpMethod.GET, entity, JsonNode.class).getBody();
        } catch (Exception e) {
            log.warn("bilibili comments failed: {} {}", url, e.getMessage());
            throw new BadRequestException("B站" + source + "获取失败,请稍后重试");
        }
        int code = body == null ? -1 : body.path("code").asInt(-1);
        if (code != 0) {
            String message = body == null ? "空响应" : body.path("message").asText("");
            log.warn("bilibili comments error: {} {} url: {}", code, message, url);
            throw new BadRequestException("B站" + source + "获取失败: " + message);
        }
        return body;
    }

    private Map<String, Object> buildComment(JsonNode reply, long upperMid, boolean top) {
        return buildComment(reply, upperMid, top, 0);
    }

    private Map<String, Object> buildComment(JsonNode reply, long upperMid, boolean top, long selfMid) {
        JsonNode member = reply.path("member");
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("rpid", reply.path("rpid_str").asText(reply.path("rpid").asText("0")));
        map.put("uname", member.path("uname").asText(""));
        map.put("avatar", member.path("avatar").asText(""));
        map.put("level", member.path("level_info").path("current_level").asInt(0));
        map.put("message", reply.path("content").path("message").asText(""));
        map.put("like", reply.path("like").asInt(0));
        map.put("rcount", reply.path("rcount").asInt(0));
        map.put("ctime", reply.path("ctime").asLong(0));
        // 上游已给相对时间文案与 IP 属地,直接透传免本地化
        map.put("time_desc", reply.path("reply_control").path("time_desc").asText(""));
        map.put("location", reply.path("reply_control").path("location").asText(""));
        map.put("top", top);
        long mid = member.path("mid").asLong(0);
        // is_up=视频 UP 主(评论区「作者」标签);is_self=当前登录账号自己发的(客户端标「我」),二者独立
        map.put("is_up", upperMid > 0 && mid == upperMid);
        map.put("is_self", selfMid > 0 && mid == selfMid);
        // 登录时上游 action=1 表示当前用户已赞,驱动客户端点赞按钮初始态
        map.put("liked", reply.path("action").asInt(0) == 1);
        appendCommentImages(reply.path("content"), map);
        List<Map<String, Object>> preview = new ArrayList<>();
        Map<String, String> names = new HashMap<>();
        for (JsonNode child : reply.path("replies")) {
            names.put(child.path("rpid_str").asText(""), child.path("member").path("uname").asText(""));
        }
        String rootRpid = reply.path("rpid_str").asText(reply.path("rpid").asText(""));
        for (JsonNode child : reply.path("replies")) {
            Map<String, Object> childMap = buildComment(child, upperMid, false, selfMid);
            String parent = child.path("parent_str").asText("");
            childMap.put("parent_uname", !parent.isEmpty() && !parent.equals(rootRpid) ? names.getOrDefault(parent, "") : "");
            preview.add(childMap);
        }
        map.put("preview", preview);
        return map;
    }

    /** 播放条目 id(aid-cid[-epId] / BVxxx / aid)→ 纯数字 aid。 */
    private String resolveAid(String vodId) {
        String id = StringUtils.defaultString(vodId).trim();
        if (id.isEmpty()) {
            throw new BadRequestException("缺少视频 ID");
        }
        String aid = id.contains("-") ? id.substring(0, id.indexOf('-')) : id;
        if (aid.length() > 2 && (aid.charAt(0) == 'B' || aid.charAt(0) == 'b') && (aid.charAt(1) == 'V' || aid.charAt(1) == 'v')) {
            aid = String.valueOf(BiliBiliUtils.bv2av(aid));
        }
        if (!StringUtils.isNumeric(aid)) {
            throw new BadRequestException("无法识别的视频 ID: " + vodId);
        }
        return aid;
    }

    /** 播放条目 id(aid-cid[-epId] / BVxxx / aid)→ cid;无 cid 段时取视频首个分P(view 缓存,未命中走 view API)。 */
    private String resolveCid(String vodId) {
        String id = StringUtils.defaultString(vodId).trim();
        int dash = id.indexOf('-');
        if (dash > 0) {
            String rest = id.substring(dash + 1);
            int next = rest.indexOf('-');
            String cid = (next >= 0 ? rest.substring(0, next) : rest).trim();
            if (StringUtils.isNumeric(cid)) {
                return cid;
            }
        }
        String aid = resolveAid(id);
        try {
            BiliBiliInfo info = cache.get(BiliBiliUtils.av2bv(Long.parseLong(aid)));
            if (info != null && info.getCid() != 0) {
                return String.valueOf(info.getCid());
            }
        } catch (Exception e) {
            log.warn("resolve bilibili cid failed: {} {}", vodId, e.getMessage());
        }
        throw new BadRequestException("无法解析视频 cid: " + vodId);
    }

    private String resolveCookie() {
        String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(cookie) || BILIBILI_CODE.equals(cookie)) {
            return ensureDeviceProfile(getCookie(cookie).trim(), false);
        }
        String refreshed = biliCookieRefreshService.refreshIfNeeded(cookie);
        return ensureDeviceProfile((refreshed == null ? cookie : refreshed).trim(), true);
    }

    /** 点赞/投币/收藏的风控校验要求 Cookie 携带真实 buvid3:缺失时经 getbuvid 取真值(进程内缓存),失败退随机值。 */
    private String ensureBuvid3(String cookie) {
        if (StringUtils.isBlank(cookie) || StringUtils.isNotBlank(BiliCookieRefreshUtils.getCookieValue(cookie, "buvid3"))) {
            return cookie;
        }
        if (StringUtils.isBlank(cachedBuvid3)) {
            try {
                JsonNode node = restTemplate.getForObject("https://api.bilibili.com/x/web-frontend/getbuvid", JsonNode.class);
                if (node != null && node.path("code").asInt(-1) == 0) {
                    cachedBuvid3 = node.path("data").path("buvid").asText("");
                }
            } catch (Exception e) {
                log.warn("get buvid3 failed: {}", e.getMessage());
            }
        }
        if (StringUtils.isNotBlank(cachedBuvid3)) {
            return cookie + "; buvid3=" + cachedBuvid3;
        }
        return BiliCookieRefreshUtils.ensureBuvid3(cookie);
    }

    /**
     * 扫码登录链路(generate/poll)的设备上下文头:已配置 Cookie 时沿用其设备字段(老设备信任更高),
     * 未配置时匿名建档一套纯设备指纹("buvid3=" 哨兵触发 spi+建档,persist=false 不落库,暂存内存供 poll 复用)。
     */
    private HttpHeaders loginDeviceHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, BiliGaiaFingerprintUtils.USER_AGENT);
        headers.set(HttpHeaders.REFERER, "https://www.bilibili.com/");
        headers.set("Origin", "https://www.bilibili.com");
        String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
        if (StringUtils.isNotBlank(cookie) && !BILIBILI_CODE.equals(cookie)) {
            cookie = ensureDeviceProfile(cookie.trim(), false);
        } else {
            if (StringUtils.isBlank(pendingDeviceCookie)) {
                pendingDeviceCookie = ensureDeviceProfile("buvid3=", false);
            }
            cookie = pendingDeviceCookie;
        }
        if (StringUtils.isNotBlank(cookie)) {
            headers.set(HttpHeaders.COOKIE, cookie);
        }
        return headers;
    }

    /**
     * 确保写操作(点赞/投币/收藏/分享)的风控因子齐备:①设备指纹在 B站服务端建档(ExClimbWuzhi);
     * ②bili_ticket(Web 端票据,浏览器 Cookie 常态字段,缺失显著提高 -403 概率,2026-10 起 4567 实测必需)。
     *
     * @param persist true=用户自有 Cookie(结果写回设置);false=内置共享 Cookie(只随本次请求,不落库)
     */
    private synchronized String ensureDeviceProfile(String cookie, boolean persist) {
        return ensureBiliTicket(ensureGaiaProfile(cookie, persist), persist);
    }

    private String ensureGaiaProfile(String cookie, boolean persist) {
        if (StringUtils.isBlank(cookie)) {
            return cookie;
        }
        String buvid3 = BiliCookieRefreshUtils.getCookieValue(cookie, "buvid3");
        String buvid4 = BiliCookieRefreshUtils.getCookieValue(cookie, "buvid4");
        String bNut = BiliCookieRefreshUtils.getCookieValue(cookie, "b_nut");
        String uuid = BiliCookieRefreshUtils.getCookieValue(cookie, "_uuid");
        String buvidFp = BiliCookieRefreshUtils.getCookieValue(cookie, "buvid_fp");
        String bLsid = BiliCookieRefreshUtils.getCookieValue(cookie, "b_lsid");
        if (StringUtils.isNotBlank(buvid3) && StringUtils.isNotBlank(uuid) && StringUtils.isNotBlank(buvidFp)) {
            return cookie;
        }
        if (System.currentTimeMillis() < gaiaEnrollRetryAfter) {
            return ensureBuvid3(cookie);
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.USER_AGENT, BiliGaiaFingerprintUtils.USER_AGENT);
            headers.set(HttpHeaders.REFERER, "https://www.bilibili.com/");
            headers.set("Origin", "https://www.bilibili.com");
            if (StringUtils.isBlank(buvid3)) {
                JsonNode spi = restTemplate.exchange(FINGER_SPI_API, HttpMethod.GET, new HttpEntity<>(null, headers), JsonNode.class).getBody();
                buvid3 = spi.path("data").path("b_3").asText("");
                buvid4 = spi.path("data").path("b_4").asText("");
            }
            if (StringUtils.isBlank(buvid3)) {
                throw new IllegalStateException("finger/spi 未返回 buvid3");
            }
            String deviceUuid = StringUtils.isNotBlank(uuid) ? uuid : BiliGaiaFingerprintUtils.generateDeviceUuid();
            List<String> deviceCookies = new ArrayList<>();
            deviceCookies.add("buvid3=" + buvid3);
            if (StringUtils.isNotBlank(buvid4)) {
                deviceCookies.add("buvid4=" + buvid4);
            }
            deviceCookies.add("b_nut=" + (StringUtils.isNotBlank(bNut) ? bNut : System.currentTimeMillis() / 1000));
            deviceCookies.add("_uuid=" + deviceUuid);
            if (StringUtils.isBlank(buvidFp)) {
                deviceCookies.add("buvid_fp=" + BiliGaiaFingerprintUtils.computeBuvidFp(buvid3));
            }
            if (StringUtils.isBlank(bLsid)) {
                deviceCookies.add("b_lsid=" + BiliGaiaFingerprintUtils.generateBLsid());
            }
            deviceCookies.addAll(BiliGaiaFingerprintUtils.pageBehaviorCookies().stream()
                    .filter(entry -> StringUtils.isBlank(BiliCookieRefreshUtils.getCookieValue(cookie, entry.split("=", 2)[0])))
                    .toList());
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(HttpHeaders.COOKIE, String.join("; ", deviceCookies));
            JsonNode response = restTemplate.exchange(GAIA_REPORT_API, HttpMethod.POST,
                    new HttpEntity<>(BiliGaiaFingerprintUtils.buildPayload(deviceUuid), headers), JsonNode.class).getBody();
            if (response == null || response.path("code").asInt(-1) != 0) {
                log.warn("B站设备指纹建档失败: {}", response == null ? "空响应" : response.path("code") + " " + response.path("message"));
                gaiaEnrollRetryAfter = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
                return ensureBuvid3(cookie);
            }
            String merged = BiliCookieRefreshUtils.mergeCookieHeader(cookie, deviceCookies);
            if (persist) {
                settingRepository.save(new Setting(BILIBILI_COOKIE, merged));
            }
            log.info("B站设备指纹建档成功(buvid3/buvid4/_uuid/buvid_fp/b_lsid 齐全),写操作风控 -403 应已解除");
            return merged;
        } catch (Exception e) {
            log.warn("B站设备指纹建档异常: {}", e.getMessage());
            gaiaEnrollRetryAfter = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
            return ensureBuvid3(cookie);
        }
    }

    /**
     * 补齐 bili_ticket(Web 端票据):缺指纹建档靠 ensureGaiaProfile,但能点赞的浏览器 Cookie 还常态携带
     * bili_ticket/bili_ticket_expires(用户 4567 两份 Cookie 对比实证,2026-10)。经 GenWebTicket 换取并入 Cookie,
     * 过期前 5 分钟外不再重复获取;失败静默退避(票据非读操作必需)。
     */
    private String ensureBiliTicket(String cookie, boolean persist) {
        if (StringUtils.isBlank(cookie)) {
            return cookie;
        }
        String ticket = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_ticket");
        long now = System.currentTimeMillis() / 1000;
        if (StringUtils.isNotBlank(ticket)) {
            String expires = BiliCookieRefreshUtils.getCookieValue(cookie, "bili_ticket_expires");
            try {
                if (StringUtils.isNotBlank(expires) && Long.parseLong(expires) - now > 300) {
                    return cookie;
                }
            } catch (NumberFormatException ignored) {
                // 过期值损坏按缺失处理
            }
        }
        if (System.currentTimeMillis() < biliTicketRetryAfter) {
            return cookie;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.USER_AGENT, BiliGaiaFingerprintUtils.USER_AGENT);
            headers.set(HttpHeaders.REFERER, "https://www.bilibili.com/");
            headers.set(HttpHeaders.COOKIE, cookie);
            String url = BiliGaiaFingerprintUtils.buildGenWebTicketUrl(
                    BiliCookieRefreshUtils.getCookieValue(cookie, "bili_jct"), now);
            JsonNode response = restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(null, headers), JsonNode.class).getBody();
            String newTicket = response == null ? "" : response.path("data").path("ticket").asText("");
            if (StringUtils.isNotBlank(newTicket)) {
                long expires = response.path("data").path("created_at").asLong(now)
                        + response.path("data").path("ttl").asLong(259200);
                String merged = BiliCookieRefreshUtils.mergeCookieHeader(cookie,
                        List.of("bili_ticket=" + newTicket, "bili_ticket_expires=" + expires));
                if (persist) {
                    settingRepository.save(new Setting(BILIBILI_COOKIE, merged));
                }
                log.info("B站 bili_ticket 已获取并入 Cookie(写操作风控因子)");
                return merged;
            }
            log.warn("B站 bili_ticket 获取失败: {}", response == null ? "空响应" : response.path("code") + " " + response.path("message"));
            biliTicketRetryAfter = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
        } catch (Exception e) {
            log.warn("B站 bili_ticket 获取异常: {}", e.getMessage());
            biliTicketRetryAfter = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
        }
        return cookie;
    }

    /** @return 动作成功后的新点赞状态(由方向推导,不回查延迟接口) */
    private boolean like(String aid, String csrf, boolean currentLiked) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("aid", aid);
        form.add("like", currentLiked ? "2" : "1");
        form.add("csrf", csrf);
        // 65006 重复点赞 / 65004 取消失败:has/like 只能判断近期状态,幂等码视作成功
        postForm(LIKE_API, form, videoReferer(aid), 65006, 65004);
        return !currentLiked;
    }

    /** @return 动作成功后的新投币数 */
    private int coin(String aid, String csrf, int currentCoins) {
        if (currentCoins >= 2) {
            throw new BadRequestException("已达投币上限(2 枚)");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("aid", aid);
        form.add("multiply", "1");
        form.add("select_like", "0");
        form.add("csrf", csrf);
        postForm(COIN_ADD_API, form, videoReferer(aid));
        return currentCoins + 1;
    }

    /** @return 动作成功后的新收藏状态(方向取快照,list-all 仅用于定位默认收藏夹) */
    private boolean favorite(String aid, String cookie, String csrf, boolean currentFavoured) {
        String mid = BiliCookieRefreshUtils.getCookieValue(cookie, "DedeUserID");
        if (StringUtils.isBlank(mid)) {
            throw new BadRequestException("Cookie 缺少 DedeUserID,无法定位收藏夹");
        }
        JsonNode folders = getJsonNode(String.format(FAV_FOLDER_API, mid, aid));
        JsonNode list = folders == null ? null : folders.path("data").path("list");
        String folderId = null;
        if (list != null && list.isArray()) {
            for (JsonNode folder : list) {
                if ("默认收藏夹".equals(folder.path("title").asText(""))) {
                    folderId = folder.path("id").asText();
                    break;
                }
            }
            if (folderId == null && !list.isEmpty()) {
                folderId = list.get(0).path("id").asText();
            }
        }
        if (StringUtils.isBlank(folderId)) {
            throw new BadRequestException("未找到可用收藏夹");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("rid", aid);
        form.add("type", "2");
        form.add(currentFavoured ? "del_media_ids" : "add_media_ids", folderId);
        form.add("csrf", csrf);
        // 11201 已收藏 / 11202 已取消:状态查询与提交间的并发幂等码视作成功
        postForm(FAV_DEAL_API, form, videoReferer(aid), 11201, 11202);
        return !currentFavoured;
    }

    /** @return 动作成功后的新稍后再看状态(方向取快照;90001 列表已满等上游错误码转文案抛出)。 */
    private boolean toggleWatchLater(String aid, String csrf, boolean currentWatchLater) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("aid", aid);
        form.add("csrf", csrf);
        postForm(currentWatchLater ? WATCHLATER_DEL_API : WATCHLATER_ADD_API, form, videoReferer(aid));
        return !currentWatchLater;
    }

    /** 浏览器从视频页发起这些操作,Referer 对齐视频页(av2bv 失败退站点根)。 */
    private String videoReferer(String aid) {
        try {
            return "https://www.bilibili.com/video/" + BiliBiliUtils.av2bv(Long.parseLong(aid));
        } catch (Exception e) {
            return "https://www.bilibili.com";
        }
    }

    /** 表单 POST 到 B站(自动携带 Cookie + urlencoded + 视频页 Referer/Origin,贴近浏览器以过风控),toleratedCodes 之外的错误抛 BadRequestException 携带上游 message。
     *  UA 钉死建档模板 UA:写操作的设备档案(ExClimbWuzhi payload b8ce)与请求 UA 必须一致,随机池 UA 波动是新档案被拒 -403 的因子。 */
    private JsonNode postForm(String url, MultiValueMap<String, String> form, String referer, int... toleratedCodes) {
        HttpEntity<MultiValueMap<String, String>> entity = buildHttpEntity(form, true, new HashMap<>(Map.of(
                HttpHeaders.REFERER, referer,
                "Origin", "https://www.bilibili.com",
                HttpHeaders.USER_AGENT, BiliGaiaFingerprintUtils.USER_AGENT)));
        ResponseEntity<JsonNode> response = restTemplate.exchange(url, HttpMethod.POST, entity, JsonNode.class);
        JsonNode body = response.getBody();
        int code = body == null ? -1 : body.path("code").asInt(-1);
        if (code != 0) {
            for (int tolerated : toleratedCodes) {
                if (code == tolerated) {
                    return body;
                }
            }
            throw new BadRequestException("B站返回 " + code + ": " + (body == null ? "空响应" : body.path("message").asText("")));
        }
        return body;
    }

    private JsonNode getJsonNode(String url) {
        try {
            return restTemplate.exchange(url, HttpMethod.GET,
                    buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com")), JsonNode.class).getBody();
        } catch (Exception e) {
            log.warn("bilibili get failed: {} {}", url, e.getMessage());
            return null;
        }
    }

    private boolean hasLiked(String aid) {
        JsonNode node = getJsonNode(String.format(HAS_LIKE_API, aid));
        return node != null && node.path("data").asInt(0) == 1;
    }

    private int coinCount(String aid) {
        JsonNode node = getJsonNode(String.format(COINS_API, aid));
        return node == null ? 0 : node.path("data").path("multiply").asInt(0);
    }

    private boolean isFavoured(String aid) {
        JsonNode node = getJsonNode(String.format(FAVOURED_API, aid));
        return node != null && node.path("data").path("favoured").asBoolean(false);
    }

    /** 稍后再看列表是否已含该稿(toview/web 单接口全量≤100 条,与 getWatchLater 同源);未登录/失败兜底未加入。 */
    private boolean isInWatchLater(String aid) {
        JsonNode node = getJsonNode(WATCHLATER_API);
        if (node == null || node.path("code").asInt(-1) != 0) {
            return false;
        }
        for (JsonNode video : node.path("data").path("list")) {
            if (aid.equals(video.path("aid").asText())) {
                return true;
            }
        }
        return false;
    }

    public String getSubtitle(String url) {
        if (StringUtils.isBlank(url)) {
            return "";
        }
        if (!Utils.isSafeExternalUrl(url)) {
            throw new BadRequestException("Invalid subtitle URL");
        }
        StringBuilder text = new StringBuilder();
        try {
            HttpEntity<Void> entity = buildHttpEntity(null);
            ResponseEntity<SubtitleDataResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, SubtitleDataResponse.class);
            log.trace("subtitle: {}", response.getBody());
            if (response.getBody().getBody() == null) {
                log.warn("no data for subtitle: {}", url);
                return "";
            }
            int index = 1;
            for (SubtitleData subtitle : response.getBody().getBody()) {
                text
                        .append(index++)
                        .append("\n")
                        .append(secondsToTime(subtitle.getFrom()))
                        .append(" --> ")
                        .append(secondsToTime(subtitle.getTo()))
                        .append("\n")
                        .append(subtitle.getContent())
                        .append("\n\n");
            }
        } catch (Exception e) {
            log.warn("", e);
        }
        log.trace("subtitle result: {}", text);
        return text.toString();
    }

    private static String secondsToTime(String text) {
        int milliseconds = (int) (Double.parseDouble(text) * 1000);
        int hour = milliseconds / 3600000;
        int minute = (milliseconds - hour * 3600000) / 60000;
        int second = milliseconds / 1000 % 60;
        int milis = milliseconds % 1000;
        return String.format("%02d:%02d:%02d,%03d", hour, minute, second, milis);
    }

    private String getCookie(String token) {
        if (BILIBILI_CODE.equals(token)) {
            return BiliBiliUtils.getCookie();
        }
        return "";
    }

    private void heartbeat(String aid, String cid) {
        try {
            String csrf = "";
            String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
            if (StringUtils.isBlank(cookie) || BILIBILI_CODE.equals(cookie)) {
                cookie = getCookie(cookie);
            }
            String[] parts = cookie.split(";");
            for (String text : parts) {
                if (text.contains("bili_jct")) {
                    csrf = text.split("=")[1].trim();
                }
            }
            MultiValueMap<String, String> map = new LinkedMultiValueMap<>();
            map.add("aid", aid);
            map.add("cid", cid);
            map.add("dt", "2");
            map.add("play_type", "1");
            map.add("played_time", "0");
            map.add("realtime", "0");
            map.add("refer_url", "https://www.bilibili.com/");
            map.add("csrf", csrf);
            map.add("start_ts", String.valueOf(Instant.now().getEpochSecond()));
            HttpEntity<MultiValueMap<String, String>> entity = buildHttpEntity(map, true);
            log.debug("request: {}", entity);
            String url = HEARTBEAT_API;
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
            log.debug("heartbeat {}: {}", url, response.getBody());
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private String buildPlayUrl(BiliBiliSeasonInfo info) {
        if (info.getCid() == 0 && info.getLink() != null) {
            String[] parts = info.getLink().split("/");
            return parts[parts.length - 1];
        }
        return info.getAid() + "-" + info.getCid() + "-" + info.getId();
    }

    private String buildPlayUrl(BiliBiliInfo info) {
        return info.getAid() + "-" + info.getCid();
    }

    private String buildPlayUrl(String bvid) {
        return bvid;
    }

    public MovieList getMovieList(String tid, FilterDto filter, int page, String client) throws IOException {
        BiliSession s = sessionOf(client);
        if (tid.equals("ups")) {
            String id = filter.getType();
            if (StringUtils.isBlank(id)) {
                List<String> ups = new ArrayList<>();
                for (var item : navigationService.list()) {
                    if (item.getType() == 5) {
                        ups.add(item.getValue());
                    }
                }
                if (!ups.isEmpty()) {
                    page--;
                    id = ups.get(page % ups.size());
                    page = page / ups.size() + 1;
                }
            }
            return getUpMedia(id, filter.getSort(), page);
        }

        if (tid.startsWith("search:")) {
            // limit=2:关键词本身可含冒号(详情「标签」点击即拼 search:<tag>),全切会把词截断
            String[] parts = tid.split(":", 2);
            return search(parts[1], filter.getSort(), filter.getDuration(), page, false, client);
        } else if (tid.startsWith("channel:")) {
            String[] parts = tid.split(":");
            return getChannel(parts[1], filter.getSort(), page, s);
        } else if (tid.startsWith("up:")) {
            String[] parts = tid.split(":");
            return getUpMedia(parts[1], filter.getSort(), page);
        } else if (tid.startsWith("follow:")) {
            String[] parts = tid.split(":");
            return getBangumiFollowings(parts[1], page);
        }

        if (StringUtils.isNotBlank(filter.getCategory())) {
            return getMovieListByType(filter.getCategory(), filter.getType(), page);
        }

        String[] parts = tid.split("\\$");
        MovieList result = new MovieList();
        List<BiliBiliInfo> list;
        if (parts.length == 1) {
            int rid = Integer.parseInt(tid);
            if (rid > 0 && "".equals(filter.getType())) {
                return getRegion(tid, page);
            }
            list = getHotRank("all", rid, page);
        } else if ("season".equals(parts[0])) {
            return getSeasonRank(Integer.parseInt(parts[1]), page);
        } else if ("index".equals(parts[0])) {
            return getSeasonResult(parts[1], filter, page);
        } else if ("pop".equals(parts[0])) {
            return getPopular(page);
        } else if ("history".equals(parts[0])) {
            return getHistory(page, s);
        } else if ("watchlater".equals(parts[0])) {
            return getWatchLater(page);
        } else if ("fav".equals(parts[0])) {
            return getFavList(tid, filter.getType(), filter.getSort(), page, s);
        } else if ("channel".equals(parts[0])) {
            return getChannels(filter.getType(), page, s);
        } else if ("feed".equals(parts[0])) {
            return getFeeds(page, s);
        } else if ("recommend".equals(parts[0])) {
            return recommend(page, true);
        } else if ("follow".equals(parts[0])) {
            return getFollowings(page);
        } else if ("coin".equals(parts[0])) {
            return getCoinList();
        } else if ("like".equals(parts[0])) {
            return getLikeList();
        } else if ("collect".equals(parts[0])) {
            return getCollections(page);
        } else if ("fav-season".equals(parts[0])) {
            return getFavCollection(parts[1], page);
        } else {
            int rid = Integer.parseInt(parts[1]);
            list = getHotRank(parts[0], rid, page);
        }

        for (BiliBiliInfo info : list) {
            MovieDetail movieDetail = getMovieDetail(info);
            result.getList().add(movieDetail);
        }

        result.setTotal(1000);
        if ("pop".equals(parts[0])) {
            result.setPage(page);
            result.setPagecount(20);
        } else {
            result.setPagecount(2);
            result.setTotal(result.getList().size());
        }

        result.setLimit(result.getList().size());
        return result;
    }

    private MovieList getFavList(String tid, String type, String sort, int page, BiliSession s) {
        MovieList result = new MovieList();
        if (StringUtils.isBlank(sort)) {
            sort = "mtime";
        }

        if (StringUtils.isBlank(type)) {
            type = s.favId;
        }

        if (StringUtils.isBlank(type)) {
            String[] parts = tid.split("\\$");
            if (parts.length == 3) {
                type = parts[2];
            }
        }

        String url = String.format(FAV_API, type, sort, page);
        log.debug("getFavList: {}", url);
        HttpEntity<Void> entity = buildHttpEntity(null);
        ResponseEntity<BiliBiliFavItemsResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliFavItemsResponse.class);
        log.debug("{}", response.getBody());
        List<FavItem> items = response.getBody().getData().getMedias();
        if (items == null) {
            return result;
        }
        List<MovieDetail> list = new ArrayList<>();

        for (FavItem video : items) {
            MovieDetail movieDetail = getMovieDetail(video);
            list.add(movieDetail);
        }

        result.getList().addAll(list);

        int pages = page;
        if (response.getBody().getData().isHas_more()) {
            pages++;
        }

        int total = pages * 20;
        result.setTotal(total);
        result.setPage(page);
        result.setPagecount(pages);
        result.setLimit(result.getList().size());

        log.debug("{}", result);
        return result;
    }

    private MovieList getChannels(String tid, int page, BiliSession s) {
        if (page == 1) {
            s.chanOffsets = new ArrayList<>();
            s.chanOffsets.add("");
        }
        if (page - 1 < 0 || page - 1 >= s.chanOffsets.size()) {
            page = 1;
            s.chanOffsets = new ArrayList<>();
            s.chanOffsets.add("");
        }
        MovieList result = new MovieList();
        if (s.chanOffsets.get(page - 1) == null) {
            return result;
        }
        String url = String.format(CHAN_API, tid, s.chanOffsets.get(page - 1));
        HttpEntity<Void> entity = buildHttpEntity(null);
        log.debug("getChannels: {}", url);
        ResponseEntity<BiliBiliChannelListResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliChannelListResponse.class);
        ChannelList channelList = response.getBody().getData();
        for (ChannelArchives archives : channelList.getArchive_channels()) {
            for (ChannelArchive archive : archives.getArchives()) {
                MovieDetail movieDetail = new MovieDetail();
                movieDetail.setVod_id(archive.getBvid());
                movieDetail.setVod_director(archive.getAuthor_name());
                movieDetail.setVod_pic(archive.getCover());
                movieDetail.setVod_name(archive.getName());
                movieDetail.setVod_remarks(archive.getViewCount() + "播放 " + archive.getDuration());
                result.getList().add(movieDetail);
            }
        }
        if (channelList.isHas_more()) {
            s.chanOffsets.add(channelList.getOffset());
        } else {
            s.chanOffsets.add(null);
        }
        result.setPage(page);
        result.setLimit(result.getList().size());
        result.setTotal(channelList.getTotal());
        log.debug("{}", result);
        return result;
    }

    private MovieList getFeeds(int page, BiliSession s) {
        if (page == 1) {
            s.feedOffsets = new ArrayList<>();
            s.feedOffsets.add("");
        }
        if (page - 1 < 0 || page - 1 >= s.feedOffsets.size()) {
            page = 1;
            s.feedOffsets = new ArrayList<>();
            s.feedOffsets.add("");
        }
        MovieList result = new MovieList();
        if (s.feedOffsets.get(page - 1) == null) {
            return result;
        }
        String url = String.format(FEED_API, s.feedOffsets.get(page - 1), page);
        HttpEntity<Void> entity = buildHttpEntity(null);
        log.debug("getFeeds: {}", url);
        ResponseEntity<JsonNode> response = restTemplate.exchange(url, HttpMethod.GET, entity, JsonNode.class);
        JsonNode node = response.getBody();
        log.trace("{}", node);
        ObjectNode data = (ObjectNode) node.get("data");
        if (data.get("has_more").asBoolean()) {
            s.feedOffsets.add(data.get("offset").asText());
        } else {
            s.feedOffsets.add(null);
        }
        ArrayNode items = (ArrayNode) data.get("items");
        for (int i = 0; i < items.size(); ++i) {
            JsonNode item = items.get(i);
            ObjectNode archive = (ObjectNode) getNodeByPath(item, "modules.module_dynamic.major.archive");
            MovieDetail movieDetail = new MovieDetail();
            movieDetail.setVod_id(archive.get("bvid").asText());
            movieDetail.setVod_pic(archive.get("cover").asText());
            movieDetail.setVod_name(archive.get("title").asText());
            String play = "";
            try {
                play = archive.get("stat").get("play").asText() + "播放 ";
            } catch (Exception e) {
                // ignore
            }
            movieDetail.setVod_remarks(play + archive.get("duration_text").asText());
            result.getList().add(movieDetail);
        }
        result.setTotal(1000);
        result.setLimit(result.getList().size());
        result.setPage(page);
        log.debug("{}", result);
        return result;
    }

    private JsonNode getNodeByPath(JsonNode root, String path) {
        JsonNode node = root;
        for (String key : path.split("\\.")) {
            node = node.get(key);
        }
        return node;
    }

    /** B 站分区改版下线子分区全部列表接口(dynamic/region -404 / newlist_rank -400),且 newlist 是 IP 频率风控重灾区:
     *  子分区统一改走父分区热榜 + 本地 tid 过滤,单请求无扇出;「热门」按榜位序,「最新」按发布时间倒序,仅第 1 页。 */
    private List<BiliBiliInfo> getSubRegionVideos(String tid, String type, int page) {
        List<BiliBiliInfo> result = new ArrayList<>();
        if (page > 1) {
            return result;
        }
        int subTid = Integer.parseInt(tid);
        String parentTid = navigationService.getParentValue(tid);
        if (parentTid == null) {
            log.warn("no parent category for tid {}", tid);
            return result;
        }
        List<BiliBiliInfo> rank = getHotRank("all", Integer.parseInt(parentTid), 1);
        for (BiliBiliInfo info : rank) {
            if (info.getTid() == subTid) {
                result.add(info);
            }
        }
        if (!"hot".equals(type)) {
            result.sort(Comparator.comparing(BiliBiliInfo::getPubdate, Comparator.reverseOrder()));
        }
        return result;
    }

    private List<BiliBiliInfo> getRegionArchives(String tid, int page) {
        if (System.currentTimeMillis() < newlistBlockedUntil) {
            return new ArrayList<>();
        }
        String cacheKey = tid + ":" + page;
        List<BiliBiliInfo> cached = regionPageCache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }
        String url = String.format(REGION_API, 30, tid, page);
        HttpEntity<Void> entity = buildHttpEntity(null, Map.of(HttpHeaders.REFERER, "https://www.bilibili.com/"));
        try {
            ResponseEntity<BiliBiliListResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliListResponse.class);
            BiliBiliListResponse body = response.getBody();
            if (body == null || body.getData() == null || body.getData().getArchives() == null) {
                return new ArrayList<>();
            }
            List<BiliBiliInfo> archives = body.getData().getArchives();
            regionPageCache.put(cacheKey, archives);
            return archives;
        } catch (HttpClientErrorException e) {
            // newlist 为 IP 频率风控(412 回 HTML 挑战页):熔断 5 分钟并降级空列表,客户端仅见合集占位
            log.warn("newlist rejected {} , cooling down 5 minutes: {}", e.getStatusCode(), url);
            newlistBlockedUntil = System.currentTimeMillis() + 300_000;
            return new ArrayList<>();
        }
    }

    private MovieList getMovieListByType(String tid, String type, int page) {
        List<BiliBiliInfo> videos = getSubRegionVideos(tid, type, page);
        if (videos.isEmpty()) {
            // 412 风控降级/无命中/翻页越界:空页,不出「共0个视频」合集占位,客户端停止翻页
            MovieList empty = new MovieList();
            empty.setLimit(0);
            empty.setTotal(0);
            empty.setPagecount(1);
            empty.setPage(page);
            return empty;
        }
        List<MovieDetail> list = new ArrayList<>();
        for (BiliBiliInfo info : videos) {
            list.add(getMovieDetail(info));
        }

        long seconds = videos.stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("type$" + tid + "$" + type + "$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        result.getList().addAll(list);

        // 子分区以父分区热榜过滤兜底,仅第 1 页
        result.setTotal(list.size());
        result.setPage(page);
        result.setPagecount(1);
        result.setLimit(result.getList().size());
        return result;
    }

    public MovieList getTypePlaylist(String tid) {
        String[] parts = tid.split("\\$");
        String id = parts[1];
        String type = parts.length > 2 ? parts[2] : "";
        int page = Integer.parseInt(parts[3]);
        List<BiliBiliInfo> list = getSubRegionVideos(id, type, page);

        long seconds = list.stream().mapToLong(BiliBiliInfo::getDuration).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("type$" + id + "$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e)).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        return result;
    }

    public MovieList getFavCollectPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        String id = parts[1];
        int page = Integer.parseInt(parts[3]);
        var list = getFavList(id, page);

        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("collect$" + id + "$0$" + page);
        movieDetail.setVod_name(list.getInfo().getTitle());
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_director(list.getInfo().getUpper().getName());
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.getMedias().stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        //movieDetail.setVod_remarks("共" + list.getMedias().size() + "个视频" );
        movieDetail.setVod_content(list.getInfo().getIntro());
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        return result;
    }

    public MovieList getRecommendPlaylist(String tid) {
        String[] parts = tid.split("\\$");
        int page = Integer.parseInt(parts[3]);
        List<BiliBiliInfo> list = getTopFeed(page);

        log.debug("{}", list);
        int seconds = list.stream().mapToInt(e -> Math.toIntExact(e.getDuration())).sum();
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("recommend$0$0$" + page);
        movieDetail.setVod_name("推荐合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        return result;
    }

    public MovieList getChannel(String id, String sort, int page, BiliSession s) {
        if (page == 1) {
            s.channelOffsets = new ArrayList<>();
            s.channelOffsets.add("");
        }
        if (StringUtils.isBlank(sort)) {
            sort = "new";
        }
        if (page - 1 < 0 || page - 1 >= s.channelOffsets.size()) {
            page = 1;
            s.channelOffsets = new ArrayList<>();
            s.channelOffsets.add("");
        }
        MovieList result = new MovieList();
        if (s.channelOffsets.get(page - 1) == null) {
            return result;
        }
        HttpEntity<Void> entity = buildHttpEntity(null);
        String url = String.format(CHANNEL_API, id, sort, s.channelOffsets.get(page - 1));
        ResponseEntity<BiliBiliChannelResponse> response = restTemplate1.exchange(url, HttpMethod.GET, entity, BiliBiliChannelResponse.class);
        log.debug("getChannel {} {}", url, response.getBody());

        List<MovieDetail> list = new ArrayList<>();
        for (BiliBiliChannelItem item : response.getBody().getData().getList()) {
            if (item.getItems().isEmpty()) {
                list.add(getMovieDetail(item));
            } else {
                for (BiliBiliChannelItem v : item.getItems()) {
                    list.add(getMovieDetail(v));
                }
            }
        }

        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("channel$" + id + "$" + sort + "$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());  // TODO: cover
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getVod_name()) + "$" + buildPlayUrl(e.getVod_id())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        result.getList().add(movieDetail);

        if (list.size() < 30) {
            s.channelOffsets.add(null);
        } else {
            s.channelOffsets.add(response.getBody().getData().getOffset());
        }
        result.getList().addAll(list);
        result.setTotal(1020);
        result.setLimit(result.getList().size());
        result.setHeader("{\"Referer\":\"https://www.bilibili.com\"}");
        log.debug("{}", result);
        return result;
    }

    public MovieList getChannelPlaylist(String tid, BiliSession s) {
        String[] parts = tid.split("\\$");
        String id = parts[1];
        String sort = "new";
        if (parts.length > 2) {
            sort = parts[2];
        }
        int page = 1;
        if (parts.length > 3) {
            page = Integer.parseInt(parts[3]);
        }

        if (page - 1 < 0 || page - 1 >= s.channelOffsets.size()) {
            // 会话里列表为空(只在 getChannel 初始化):历史记录直达高页码会越界,回退第 1 页
            log.debug("channel offsets missing for page {}, fallback to page 1", page);
            page = 1;
            if (s.channelOffsets.isEmpty()) {
                s.channelOffsets.add("");
            }
        }
        HttpEntity<Void> entity = buildHttpEntity(null);
        String url = String.format(CHANNEL_API, id, sort, s.channelOffsets.get(page - 1));
        ResponseEntity<BiliBiliChannelResponse> response = restTemplate1.exchange(url, HttpMethod.GET, entity, BiliBiliChannelResponse.class);
        log.debug("getChannelPlaylist: url {}", url, response.getBody());
        List<BiliBiliChannelItem> list = new ArrayList<>();
        List<BiliBiliChannelItem> videos = response.getBody().getData().getList();
        list.addAll(videos);

        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("channel$" + id + "$0$" + page);
        movieDetail.setVod_name("合集" + page);
        movieDetail.setVod_tag(FILE);
        movieDetail.setVod_pic(getListPic());
        movieDetail.setVod_play_from(BILI_BILI);
        String playUrl = list.stream().map(e -> fixTitle(e.getName()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
        movieDetail.setVod_play_url(playUrl);
        movieDetail.setVod_content("共" + list.size() + "个视频");
        MovieList result = new MovieList();
        result.getList().add(movieDetail);

        log.debug("getChannelPlaylist: {}", result);
        return result;
    }

    public MovieList search(String wd, String sort, String duration, int pg, boolean quick, String client) {
        BiliSession s = sessionOf(client);
        MovieList result = new MovieList();
        if (!appProperties.isSearchable()) {
            return result;
        }
        HttpEntity<Void> entity = buildHttpEntity(null);

        List<BiliBiliSearchResult.Video> list = new ArrayList<>();

        int pages = 1;
        if (pg > 0) {
            String url = String.format(SEARCH_API, "video", wd, sort, duration, pg);
            log.debug("search: {}", url);
            ResponseEntity<BiliBiliSearchResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSearchResponse.class);
            List<BiliBiliSearchResult.Video> videos = response.getBody().getData().getResult();

            long seconds = videos.stream().map(BiliBiliSearchResult.Video::getDuration).mapToLong(Utils::durationToSeconds).sum();
            s.keyword = wd;
            s.searchPage = pg - 1;
            MovieDetail movieDetail = new MovieDetail();
            movieDetail.setVod_id("search$" + wd + "$" + getType(sort) + "$" + (pg - 1));
            movieDetail.setVod_name(wd + "合集" + pg);
            movieDetail.setVod_tag(FILE);
            movieDetail.setVod_pic(getListPic());
            movieDetail.setVod_play_from(BILI_BILI);
            String playUrl = videos.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
            movieDetail.setVod_play_url(playUrl);
            movieDetail.setVod_content("共" + videos.size() + "个视频");
            movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
            s.searchPlaylist = movieDetail;
            result.getList().add(movieDetail);

            list.addAll(videos);
            result.setPagecount(response.getBody().getData().getNumPages());
        } else {
            result.getList().addAll(searchPGC(entity, wd, sort));
            result.getList().addAll(searchBangumi(entity, wd, sort));
            for (int i = 1; i <= 2; i++) {
                String url = String.format(SEARCH_API, "video", wd, sort, duration, i);
                log.debug("{}", url);
                ResponseEntity<BiliBiliSearchResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSearchResponse.class);
                List<BiliBiliSearchResult.Video> videos = response.getBody().getData().getResult();
                list.addAll(videos);
                pages = response.getBody().getData().getNumPages();
            }

            if (quick) {
                list = list.subList(0, Math.min(10, list.size()));
            }

            long seconds = list.stream().map(BiliBiliSearchResult.Video::getDuration).mapToLong(Utils::durationToSeconds).sum();
            s.keyword = wd;
            s.searchPage = 0;
            pages = (pages + 1) / 2;
            for (int i = 0; i < pages && !quick; i++) {
                MovieDetail movieDetail = new MovieDetail();
                movieDetail.setVod_id("search$" + wd + "$0$" + i);
                movieDetail.setVod_name(wd + "合集" + (i + 1));
                movieDetail.setVod_tag(FILE);
                movieDetail.setVod_pic(getListPic());
                movieDetail.setVod_play_from(BILI_BILI);
                if (i == 0) {
                    String playUrl = list.stream().map(e -> fixTitle(e.getTitle()) + "$" + buildPlayUrl(e.getBvid())).collect(Collectors.joining("#"));
                    movieDetail.setVod_play_url(playUrl);
                    movieDetail.setVod_content("共" + list.size() + "个视频");
                    movieDetail.setVod_remarks(Utils.secondsToDuration(seconds));
                    s.searchPlaylist = movieDetail;
                }
                result.getList().add(movieDetail);
            }

            log.info("search \"{}\" result: {}", wd, list.size());
        }

        for (BiliBiliSearchResult.Video info : list) {
            MovieDetail movieDetail = getSearchMovieDetail(info);
            result.getList().add(movieDetail);
        }

        if (quick) {
            result.setList(result.getList().subList(0, Math.min(10, result.getList().size())));
        }

        result.setTotal(1020);
        result.setLimit(result.getList().size());
        log.debug("result: {}", result);
        return result;
    }

    private List<MovieDetail> searchPGC(HttpEntity<Void> entity, String wd, String sort) {
        String url = String.format(SEARCH_API, "media_ft", wd, sort, "", 1);
        log.debug("searchPGC: {}", url);
        ResponseEntity<BiliBiliSearchPgcResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSearchPgcResponse.class);
        return response.getBody().getData().getResult().stream().map(this::getSearchMovieDetail).collect(Collectors.toList());
    }

    private List<MovieDetail> searchBangumi(HttpEntity<Void> entity, String wd, String sort) {
        try {
            String url = String.format(SEARCH_API, "media_bangumi", wd, sort, "", 1);
            log.debug("searchBangumi: {}", url);
            ResponseEntity<BiliBiliSearchPgcResponse> response = restTemplate.exchange(url, HttpMethod.GET, entity, BiliBiliSearchPgcResponse.class);
            return response.getBody().getData().getResult().stream().map(this::getSearchMovieDetail).collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("", e);
        }
        return List.of();
    }

    @Scheduled(cron = "0 30 9 * * *")
    public void checkin() {
        String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse(null);
        if (cookie == null || cookie.equals(BILIBILI_CODE) || cookie.contains(String.valueOf(BiliBiliUtils.getMid())) || cookie.contains("3493271303096985")) {
            return;
        }

        String url = "https://api.bilibili.com/pgc/activity/score/task/sign";
        Map<String, String> headers = new HashMap<>();
        headers.put(HttpHeaders.REFERER, "https://www.bilibili.com");
        headers.put(HttpHeaders.USER_AGENT, "Mozilla/5.0 (iPhone; CPU iPhone OS 16_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.5 Mobile/15E148 Safari/604.1");
        HttpEntity<Void> entity = buildHttpEntity(null, headers);
        ResponseEntity<BiliBiliInfoResponse> response = restTemplate.exchange(url, HttpMethod.POST, entity, BiliBiliInfoResponse.class);
        if (response.getBody() != null && response.getBody().getCode() == 0) {
            log.info("B站用户签到成功");
        } else {
            log.warn("B站用户签到失败：{} {}", response.getBody().getCode(), response.getBody().getMessage());
        }
    }

    private static int getType(String sort) {
        if (sort == null) {
            return 1;
        }
        return switch (sort) {
            case "click" -> 2;
            case "pubdate" -> 3;
            case "dm" -> 4;
            case "stow" -> 5;
            case "scores" -> 6;
            default -> 1;
        };
    }

    private static String getSort(Integer type) {
        if (type == null) {
            return "";
        }
        return switch (type) {
            case 2 -> "click";
            case 3 -> "pubdate";
            case 4 -> "dm";
            case 5 -> "stow";
            case 6 -> "scores";
            default -> "";
        };
    }

    private MovieDetail getSearchMovieDetail(BiliBiliSearchPgcResult.Video info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id("ss" + info.getSeason_id());
        movieDetail.setVod_name(fixTitle(info.getTitle()));
        movieDetail.setVod_tag(FILE);
        movieDetail.setType_name(info.getStyles());
        movieDetail.setVod_pic(fixCover(info.getCover()));
        movieDetail.setVod_remarks(info.getIndex_show());
        return movieDetail;
    }

    private MovieDetail getSearchMovieDetail(BiliBiliSearchResult.Video info) {
        MovieDetail movieDetail = new MovieDetail();
        movieDetail.setVod_id(info.getBvid());
        movieDetail.setVod_name(fixTitle(info.getTitle()));
        movieDetail.setVod_tag(FILE);
        movieDetail.setType_name(info.getTypename());
        movieDetail.setVod_pic(fixCover(info.getPic()));
        movieDetail.setVod_remarks(playCount(info.getPlay()) + info.getDuration());
        return movieDetail;
    }

    private static String fixTitle(String title) {
        return title
                .replace("#", " ")
                .replace("$", "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("<em class=\"keyword\">", "")
                .replace("</em>", "");
    }

    private static String fixCover(String cover) {
        String url = fixUrl(cover);
        if (url != null && url.endsWith(".jpg")) {
            url += "@150h";
        }
        return url;
    }

    private String fixSubtitleUrl(String url) {
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .scheme(Utils.publicScheme(appProperties.isEnableHttps())) // nginx https
                .replacePath("/subtitles")
                .query("url=" + fixUrl(url))
                .build()
                .toUriString();
    }

    private String getListPic() {
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .scheme(Utils.publicScheme(appProperties.isEnableHttps())) // nginx https
                .replacePath("/list.png")
                .replaceQuery(null)
                .build()
                .toUriString();
    }

    private static String fixUrl(String url) {
        if (url != null && url.startsWith("//")) {
            return "https:" + url;
        }
        return url;
    }
}
