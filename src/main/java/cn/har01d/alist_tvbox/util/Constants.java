package cn.har01d.alist_tvbox.util;

public final class Constants {

    public static final int BLACK = 0xFF000000;
    public static final int WHITE = 0xFFFFFFFF;

    public static final String ACCEPT = "application/json, text/plain, */*";
    public static final String OK_USER_AGENT = "okhttp/3.15";
    public static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36";
    public static final String EMBY_USER_AGENT = "Yamby/1.5.7.18(Android";
    public static final String JELLYFIN_USER_AGENT = "Jellyfin/2.6.2 (Linux;Android 13) AndroidXMedia3/1.5.1";
    public static final String USER_AGENT1 = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppelWebKit/537.36 (KHTML, like Gecko) Chrome/87.0.4280.88 Safari/537.36";
    public static final String MOBILE_USER_AGENT = "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1";
    public static final String QUARK_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
    public static final String UC_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
    public static final String AndroidXMedia3 = "com.android.chrome/131.0.6778.200 (Linux;Android 15) AndroidXMedia3/1.5.1";
    public static final String ALIPAN = "https://www.alipan.com/";
    public static final String STORAGE_ID_FRAGMENT = "#storageId=";

    public static final String ALIST_PIC = "https://avatars.githubusercontent.com/u/97389433?s=120&v=4";
    public static final String TMDB_API_KEY = "77f111cda6c6fb55322f3d7f2b6ef71f";
    public static final String PLAYLIST = "/~playlist"; // auto generated playlist
    public static final String FILE = "file";
    public static final String FOLDER = "folder";
    public static final String COLLECTION = "collection";
    public static final String LIST = "list";
    public static final String INDEX_115_NAME = "/115分享索引";
    /** 追剧订阅固定挂载根路径:此路径下的 share 由订阅服务管理生命周期,失效不删除(自动换源),ShareService 清理豁免 */
    public static final String SUBSCRIPTION_MOUNT_ROOT = "/追剧/";

    public static final String TG_DRIVERS = "9,10,5,7,8,3,2,0,6,1,12,magnet,ed2k";

    public static final String ACCESS_TOKEN = "access_token";
    public static final String REFRESH_TOKEN = "refresh_token";
    public static final String OPEN_TOKEN = "open_token";
    public static final String FOLDER_ID = "folder_id";
    public static final String REFRESH_TOKEN_TIME = "refresh_token_time";
    public static final String OPEN_TOKEN_TIME = "open_token_time";
    public static final String CHECKIN_TIME = "checkin_time";
    public static final String CHECKIN_DAYS = "checkin_days";
    public static final String AUTO_CHECKIN = "auto_checkin";
    public static final String SHOW_MY_ALI = "show_my_ali";
    public static final String ATV_PASSWORD = "atv_password";
    public static final String ALIST_PASSWORD = "alist_password";
    public static final String ALIST_USERNAME = "alist_username";
    public static final String ALIST_LOGIN = "alist_login";
    public static final String BASIC_AUTH_USERNAME = "basic_auth_username";
    public static final String BASIC_AUTH_PASSWORD = "basic_auth_password";
    public static final String SCHEDULE_TIME = "schedule_time";
    public static final String ZONE_ID = "Asia/Shanghai";
    public static final String ALIST_START_TIME = "alist_start_time";
    public static final String ALIST_RESTART_REQUIRED = "alist_restart_required";
    public static final String MOVIE_VERSION = "movie_version";
    public static final String OPEN_TOKEN_URL = "open_token_url";
    public static final String TOKEN = "token";
    /** 用户级 vod token 前缀(u-{username}):该前缀保留给用户 token,全局 tokens 禁用,两个空间永不撞车。 */
    public static final String USER_TOKEN_PREFIX = "u-";
    public static final String ENABLED_TOKEN = "enabled_token";
    /** 亲友共享模式:开启后无 token 的旧订阅地址在安全订阅开启时仍可访问,且配置 ext 注入首个安全 token。 */
    public static final String ANONYMOUS_ACCESS = "anonymous_access";
    public static final String INDEX_VERSION = "index_version";
    public static final String DOCKER_VERSION = "docker_version";
    public static final String APP_VERSION = "app_version";
    public static final String ALIST_VERSION = "alist_version";
    public static final String BILIBILI_COOKIE = "bilibili_cookie";
    public static final String BILIBILI_TOKEN = "bilibili_token";
    public static final String BILIBILI_CODE = "6666";
    public static final String BILI_BILI = "BiliBili";
    public static final String ALI_SECRET = "ali_secret";
    /** T4 专用接口 token:独立于 vod token 体系,只授权 /t4 配置与五动作端点(可轮换,泄露只废 T4 一个面)。 */
    public static final String T4_TOKEN = "t4_token";
    /** T4 接口总开关:关闭后 /t4、/t4cenc 全部 404。 */
    public static final String T4_ENABLED = "t4_enabled";
    /** T4 播放代理策略:all=全代理(默认,兼容优先)/direct=直连优先(B站直链+脱敏头、直播 dual 双线路)。 */
    public static final String T4_PROXY_MODE = "t4_proxy_mode";
    /** T4 仅独立地址:开启后旧订阅形态(/t4/{vod token}/{订阅号}、/t4/{订阅号} 及其五动作/CENC 面)
     *  一律 404,只有 /t4/{t4_token} 可用——T4 token 发给谁谁能用,其余用户只能 /sub。 */
    public static final String T4_STANDALONE_ONLY = "t4_standalone_only";
    /** T4 第三方插件源详情增强总开关(默认关):detail 响应经豆瓣/TMDB 元数据增强(海报/简介/演职员+选集名清洗)。 */
    public static final String T4_DETAIL_ENHANCE = "t4_detail_enhance";
    /** 猫影视 node 接口的 T4 桥总开关(默认开):开启后 T4 站点(插件源/YouTube)自动并入
     *  /node 猫影视配置的 custom/spiders.json 清单,猫影视 App 刷新配置即见。 */
    public static final String CAT_T4_ENABLED = "cat_t4_enabled";
    /** 详情增强数据源优先级:douban=豆瓣优先(默认,本地库零网络)/tmdb=TMDB 优先;首选 miss 自动回退另一源。 */
    public static final String T4_ENHANCE_PRIORITY = "t4_enhance_priority";
    public static final String TACIT_0924_ID = "tacit0924_id";
    public static final String TACIT_FOLDER_ID = "tacit0924_folder_id";
    public static final String GLOBAL_SUBSCRIPTION_OVERRIDE = "global_subscription_override";
}
