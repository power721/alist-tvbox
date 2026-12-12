package cn.har01d.alist_tvbox.live.service;

import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.live.model.HuyaCategoryList;
import cn.har01d.alist_tvbox.live.model.HuyaLiveRoom;
import cn.har01d.alist_tvbox.live.model.HuyaLiveRoomInfoListResponse;
import cn.har01d.alist_tvbox.service.ProxyService;
import cn.har01d.alist_tvbox.service.SubscriptionService;
import cn.har01d.alist_tvbox.tvbox.Category;
import cn.har01d.alist_tvbox.tvbox.CategoryList;
import cn.har01d.alist_tvbox.tvbox.MovieDetail;
import cn.har01d.alist_tvbox.tvbox.MovieList;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

@Slf4j
@Service
public class HuyaService implements LivePlatform {
    private static final Pattern OwnerName = Pattern.compile("\"sNick\":\"([\\s\\S]*?)\",");
    private static final Pattern RoomName = Pattern.compile("\"sIntroduction\":\"([\\s\\S]*?)\",");
    private static final Pattern RoomPic = Pattern.compile("\"sScreenshot\":\"([\\s\\S]*?)\",");
    private static final Pattern OwnerPic = Pattern.compile("\"sAvatar180\":\"([\\s\\S]*?)\",");
    private static final Pattern AREA = Pattern.compile("\"sGameFullName\":\"([\\s\\S]*?)\",");
    private static final Pattern Num = Pattern.compile("\"lTotalCount\":([\\s\\S]*?),");
    private static final Pattern ISLIVE = Pattern.compile("\"eLiveStatus\":([\\s\\S]*?),");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;
    private final ProxyService proxyService;
    private final SubscriptionService subscriptionService;

    public HuyaService(RestTemplateBuilder builder, ObjectMapper objectMapper, AppProperties appProperties, ProxyService proxyService, SubscriptionService subscriptionService) {
        this.restTemplate = builder
                .defaultHeader("User-Agent", Constants.MOBILE_USER_AGENT)
                .build();
        this.objectMapper = objectMapper;
        this.appProperties = appProperties;
        this.proxyService = proxyService;
        this.subscriptionService = subscriptionService;
    }

    @Override
    public String getType() {
        return "huya";
    }
    /** 流地址经 /p 通用代理中转。 */
    @Override
    public boolean isProxied() {
        return true;
    }

    @Override
    public String getName() {
        return "虎牙";
    }

    @Override
    public MovieList home() throws IOException {
        MovieList result = new MovieList();
        List<MovieDetail> list = new ArrayList<>();
        String url = "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0";
        var json = httpGet(url);
        log.trace("home json: {}", json);
        var response = objectMapper.readValue(json, HuyaLiveRoomInfoListResponse.class);
        for (var room : response.getData().getDatas()) {
            MovieDetail detail = new MovieDetail();
            detail.setVod_id(getType() + "$" + room.getProfileRoom());
            detail.setVod_name(room.getIntroduction());
            detail.setVod_pic(room.getScreenshot());
            detail.setVod_remarks(room.getNick());
            list.add(detail);
        }

        result.setList(list);
        result.setTotal(list.size());
        result.setLimit(list.size());

        log.debug("home result: {}", result);
        return result;
    }

    @Override
    public CategoryList category() throws IOException {
        CategoryList result = new CategoryList();
        List<Category> list = new ArrayList<>();

        var json = httpGet("https://m.huya.com/cache.php?m=Game&do=ajaxGameList&bussType=");
        log.trace("category json: {}", json);
        var huyaCategoryList = objectMapper.readValue(json, HuyaCategoryList.class);
        for (var item : huyaCategoryList.getGameList()) {
            Category category = new Category();
            category.setType_id(getType() + "-" + item.getGid());
            category.setType_name(item.getGameFullName());
            category.setType_flag(0);
            category.setCover("https://huyaimg.msstatic.com/cdnimage/game/" + item.getGid() + "-MS.jpg");
            list.add(category);
        }

        result.setCategories(list);
        result.setTotal(result.getCategories().size());
        result.setLimit(result.getCategories().size());

        log.debug("category result: {}", result);
        return result;
    }

    @Override
    public MovieList list(String id, String ac, String sort, Integer pg) throws IOException {
        String[] parts = id.split("-");
        String gid = parts[1];

        MovieList result = new MovieList();
        List<MovieDetail> list = new ArrayList<>();

        String url = "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&gameId=" + gid + "&tagAll=0&page=" + pg;
        var json = httpGet(url);
        log.trace("list json: {}", json);
        var response = objectMapper.readValue(json.replaceAll("\\p{Cntrl}", ""), HuyaLiveRoomInfoListResponse.class);
        for (var room : response.getData().getDatas()) {
            MovieDetail detail = new MovieDetail();
            detail.setVod_id(getType() + "$" + room.getProfileRoom());
            detail.setVod_name(room.getIntroduction());
            detail.setVod_pic(room.getScreenshot());
            detail.setVod_remarks(room.getNick());
            list.add(detail);
        }

        result.setList(list);
        result.setPage(pg);
        result.setTotal(result.getList().size());
        result.setLimit(result.getList().size());
        result.setPagecount(response.getData().getTotalPage());

        log.debug("list result: {}", result);
        return result;
    }

    @Override
    public MovieList search(String wd) {
        MovieList result = new MovieList();
        List<MovieDetail> list = new ArrayList<>();

        String url = "https://search.cdn.huya.com/?m=Search&do=getSearchContent&q=" + wd + "&uid=0&v=4&typ=-5&livestate=0&rows=30&start=0";
        ObjectNode json = restTemplate.getForObject(url, ObjectNode.class);
        log.trace("search json: {}", json);
        ObjectNode response = (ObjectNode) json.get("response");
        response = (ObjectNode) response.get("1");
        ArrayNode arrayNode = (ArrayNode) response.get("docs");
        for (int i = 0; i < arrayNode.size(); i++) {
            MovieDetail detail = new MovieDetail();
            ObjectNode item = (ObjectNode) arrayNode.get(i);
            detail.setVod_id(getType() + "$" + item.get("room_id").asText());
            detail.setVod_name(item.get("live_intro").asText());
            detail.setVod_pic(item.get("game_avatarUrl52").asText());
            detail.setVod_remarks(playCount(item.get("game_activityCount").asInt()));
            list.add(detail);
        }

        result.setList(list);
        result.setTotal(result.getList().size());
        result.setLimit(result.getList().size());

        log.debug("search result: {}", result);
        return result;
    }

    /**
     * 获取主播 yyuid(弹幕进房参数),来自 mp.huya.com 的 profileRoom 接口 data.profileInfo.uid。
     */
    public long getAyyuid(String roomId) {
        try {
            String url = "https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=" + roomId + "&showSecret=1";
            JsonNode root = objectMapper.readTree(httpGet(url));
            return root.path("data").path("profileInfo").path("uid").asLong(0);
        } catch (Exception e) {
            log.warn("虎牙获取yyuid失败,roomId:[{}]", roomId, e);
            return 0;
        }
    }

    @Override
    public MovieList detail(String tid, String client) throws IOException {
        String[] parts = tid.split("\\$");
        if (parts.length < 2) {
            throw new BadRequestException("无效的直播间ID: " + tid);
        }
        String id = parts[1];
        MovieList result = new MovieList();
        String url = "https://m.huya.com/" + id;
        var response = httpGet(url);
        Matcher matcherOwnerName = OwnerName.matcher(response);
        Matcher matcherRoomName = RoomName.matcher(response);
        Matcher matcherRoomPic = RoomPic.matcher(response);
        Matcher matcherOwnerPic = OwnerPic.matcher(response);
        Matcher matcherAREA = AREA.matcher(response);
        Matcher matcherNum = Num.matcher(response);
        Matcher matcherISLIVE = ISLIVE.matcher(response);
        if (!(matcherOwnerName.find() && matcherRoomName.find() && matcherRoomPic.find()
                && matcherOwnerPic.find() && matcherAREA.find() && matcherNum.find()
                && matcherISLIVE.find())) {
            log.info("虎牙获取房间信息异常,roomId:[{}]", tid);
            return result;
        }
        String resultOwnerName = matcherOwnerName.group();
        String resultRoomName = matcherRoomName.group();
        String resultRoomPic = matcherRoomPic.group();
        String resultAREA = matcherAREA.group();
        String resultNum = matcherNum.group();

        MovieDetail detail = new MovieDetail();
        detail.setVod_id(tid);
        detail.setVod_actor(getMatchResult(resultOwnerName, "\":\"", "\""));
        detail.setVod_name(getMatchResult(resultRoomName, "\":\"", "\""));
        detail.setVod_pic(getMatchResult(resultRoomPic, "\":\"", "\""));
        detail.setType_name(getMatchResult(resultAREA, "\":\"", "\""));
        String count = getMatchResult(resultNum, "\":", ",");
        if (!count.isEmpty()) {
            detail.setVod_remarks(playCount(count));
        }
        parseUrls(detail, response, client);
        result.getList().add(detail);

        result.setTotal(result.getList().size());
        result.setLimit(result.getList().size());
        log.debug("detail: {}", result);
        return result;
    }

    // AList-TvBox proxy
    private String buildProxyUrl(String url) {
        String p = "/p/" + subscriptionService.getCurrentToken() + "/0@" + proxyService.generateProxyUrl(url);
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .scheme(Utils.publicScheme(appProperties.isEnableHttps())) // nginx https
                .replacePath(p)
                .replaceQuery("")
                .build()
                .toUriString();
    }

    private void parseUrls(MovieDetail movieDetail, String html, String client) throws IOException {
        int marker = html.indexOf("window.HNF_GLOBAL_INIT = ");
        if (marker < 0) {
            // indexOf==-1 时 +25 得 24,start>0 恒真,垃圾子串进 Jackson 直接抛 —— 标记缺失按无流处理
            log.debug("HNF_GLOBAL_INIT marker missing, no stream info");
            return;
        }
        int start = marker + 25;
        int end = html.indexOf("</script>", start);
        List<String> playFrom = new ArrayList<>();
        List<String> playUrl = new ArrayList<>();
        if (end > start) {
            String uid = getUid(13, 10);
            String json = html.substring(start, end);
            start = json.indexOf("vBitRateInfo");
            start = json.indexOf("\"value\":", start);
            end = json.indexOf("],", start) + 1;
            log.trace("vBitRateInfo: {}", "{" + json.substring(start, end) + "}");
            HuyaLiveRoom.BitRateInfoList vBitRateInfo = objectMapper.readValue("{" + json.substring(start, end) + "}", HuyaLiveRoom.BitRateInfoList.class);

            JsonNode streams = objectMapper.readTree(json).path("roomInfo").path("tLiveInfo").path("tLiveStreamInfo").path("vStreamInfo").path("value");
            int i = 1;
            for (JsonNode stream : streams) {
                String cdn = stream.get("sCdnType").asText();
                long puid = stream.get("lPresenterUid").asLong();
                playFrom.add("线路" + i++);
                String streamName = stream.get("sStreamName").asText();
                String streamUrl = stream.get("sFlvUrl").asText().replace("\\u002F", "/") + "/" + streamName + "." + stream.get("sFlvUrlSuffix").asText();
                streamUrl = streamUrl.replace("http://", "https://");
                List<String> urls = new ArrayList<>();
                for (var bitRateInfo : vBitRateInfo.getValue()) {
                    String url = streamUrl;
                    int bitRate = bitRateInfo.getIBitRate();
                    if (bitRate > 0) {
                        url += "?ratio=" + bitRate;
                    } else {
                        url += "?ratio=";
                    }
                    url += "&cdn=" + cdn + "&name=" + streamName + "&uid=" + puid;
                    String qualityName = qualityLabel(bitRateInfo.getSDisplayName(), bitRate);
                    // 4K 是 VIP 房间专属档位且播放需要虎牙 VIP 会员身份,普通用户选中只会 403;"4K HDR" 形态已被 HDR 过滤覆盖
                    if (!qualityName.contains("HDR") && !qualityName.equals("4K")) {
                        urls.add(qualityName + "$" + buildProxyUrl(url));
                    }
                }
                playUrl.add(String.join("#", urls));
            }
        }
        movieDetail.setVod_play_from(String.join("$$$", playFrom));
        movieDetail.setVod_play_url(String.join("$$$", playUrl));
    }

    /** 档位展示名:虎牙偶发下发空 sDisplayName 档位(pure_live 5e699a378 同款),按码率兜底命名,不产出空名线路。 */
    static String qualityLabel(String displayName, int bitRate) {
        if (displayName != null && !displayName.isBlank()) {
            return displayName;
        }
        return bitRate >= 1000 ? bitRate / 1000 + " Mbps" : (bitRate > 0 ? bitRate + " Kbps" : "原画");
    }

    // 虎牙部分 CDN 边缘节点会无视 Accept-Encoding 直接返回 gzip 响应，HttpURLConnection 不会自动解压
    private String httpGet(String url) throws IOException {
        byte[] body = restTemplate.getForObject(url, byte[].class);
        if (body == null || body.length == 0) {
            return "";
        }
        if (body.length > 2 && body[0] == 0x1f && body[1] == (byte) 0x8b) {
            try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = gis.readAllBytes();
            }
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private List<String> findAll(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        List<String> list = new ArrayList<>();
        while (matcher.find()) {
            String value = matcher.group(1);
            if (!value.isBlank()) {
                list.add(value);
            }
        }
        return list;
    }

    private String processAnticode(String anticode, String uid, String streamname) {
        Map<String, String> q = new HashMap<>();
        try {
            for (String param : anticode.split("&")) {
                String[] pair = param.split("=");
                String key = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
                String value = "";
                if (pair.length > 1) {
                    value = URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
                }
                q.put(key, value);
            }
        } catch (Exception e) {
            log.warn("", e);
        }

        long seqid = System.currentTimeMillis() + Long.parseLong(uid);

        // wsTime
        String wsTime = q.get("wsTime");

        // wsSecret
        String fm = new String(Base64.getDecoder().decode(URLDecoder.decode(q.get("fm"), StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        String wsSecretPrefix = fm.split("_")[0];

        String wsSecretHash = Utils.md5(String.format("%s|%s|%s", seqid, q.get("ctype"), q.get("t")));
        String wsSecret = Utils.md5(String.format("%s_%s_%s_%s_%s", wsSecretPrefix, uid, streamname, wsSecretHash, wsTime));

        /*
        # &codec=av1
        # &codec=264
        # &codec=265
        # dMod: wcs-25 / mesh-0 DecodeMod-SupportMod
        # chrome > 104 or safari = mseh, chrome = mses
        # sdkPcdn: 1_1 第一个1连接次数 第二个1是因为什么连接
        # t: 平台信息 100 web(ctype=huya_live/huya_webh5) 102 小程序(ctype=tars_mp) 103 tars_mobile
        # PLATFORM_TYPE = {'adr': 2, 'huya_liveshareh5': 104, 'ios': 3, 'mini_app': 102, 'wap': 103, 'web': 100}
        # sv: 2401090219 版本
        # sdk_sid:  _sessionId sdkInRoomTs 当前毫秒时间
        # return f"wsSecret={ws_secret}&wsTime={ws_time}&seqid={seq_id}&ctype={url_query['ctype'][0]}&ver=1&fs={url_query['fs'][0]}&u={convert_uid}&t={platform_id}&sv=2401090219&sdk_sid={int(time.time() * 1000)}&codec=264"
         */
        LinkedHashMap<String, String> resultParamMap = new LinkedHashMap<>();
        resultParamMap.put("wsSecret", wsSecret);
        resultParamMap.put("wsTime", wsTime);
        resultParamMap.put("seqid", String.valueOf(seqid));
        resultParamMap.put("ctype", q.get("ctype"));
        resultParamMap.put("ver", "1");
        resultParamMap.put("fs", q.get("fs"));
        resultParamMap.put("uid", uid);
        resultParamMap.put("uuid", getUUid());
        resultParamMap.put("t", q.get("t"));
        resultParamMap.put("sv", "2401090219");
        resultParamMap.put("dMod", "mseh-0");
        resultParamMap.put("sdkPcdn", "2_1");
        resultParamMap.put("sdk_sid", String.valueOf(System.currentTimeMillis()));
        resultParamMap.put("a_block", "0");
        resultParamMap.put("codec", "264");
        return buildQueryString(resultParamMap);
    }

    private String getMatchResult(String str, String indexStartStr, String indexEndStr) {
        String result;
        result = str.substring(str.indexOf(indexStartStr) + indexStartStr.length(), str.lastIndexOf(indexEndStr));
        return result;
    }

    public static String getUUid() {
        long currentTime = System.currentTimeMillis();
        SecureRandom random = new SecureRandom();
        int randomValue = random.nextInt(Integer.MAX_VALUE);
        long result = (currentTime % 10000000000L * 1000L + randomValue) % 4294967295L;
        return Long.toString(result);
    }

    private String buildQueryString(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        params.forEach((key, value) -> {
            sb.append(key).append("=").append(value).append("&");
        });
        if (!sb.isEmpty()) {
            sb.setLength(sb.length() - 1); // 移除最后一个"&"字符
        }
        return sb.toString();
    }

    public String getUid(Integer length, Integer bound) {
        Random random = new Random();
        char[] characters = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".toCharArray();
        StringBuilder uid = new StringBuilder();

        if (length != null) {
            for (int i = 0; i < length; i++) {
                uid.append(characters[random.nextInt(bound != null ? bound : characters.length)]);
            }
        }

        return uid.toString();
    }
}
