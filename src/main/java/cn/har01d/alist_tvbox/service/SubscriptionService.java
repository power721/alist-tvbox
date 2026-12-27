package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.domain.DriverType;
import cn.har01d.alist_tvbox.domain.Role;
import cn.har01d.alist_tvbox.dto.SourceKeyUsageCount;
import cn.har01d.alist_tvbox.dto.TokenDto;
import cn.har01d.alist_tvbox.entity.Account;
import cn.har01d.alist_tvbox.entity.AccountRepository;
import cn.har01d.alist_tvbox.entity.DriverAccount;
import cn.har01d.alist_tvbox.entity.PlaybackToken;
import cn.har01d.alist_tvbox.entity.PlaybackTokenRepository;
import cn.har01d.alist_tvbox.entity.DriverAccountRepository;
import cn.har01d.alist_tvbox.entity.EmbyRepository;
import cn.har01d.alist_tvbox.entity.FeiniuRepository;
import cn.har01d.alist_tvbox.entity.HistoryRepository;
import cn.har01d.alist_tvbox.entity.JellyfinRepository;
import cn.har01d.alist_tvbox.entity.Plugin;
import cn.har01d.alist_tvbox.entity.PluginFilter;
import cn.har01d.alist_tvbox.entity.PluginFilterRepository;
import cn.har01d.alist_tvbox.entity.PluginRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.entity.ShareRepository;
import cn.har01d.alist_tvbox.entity.Site;
import cn.har01d.alist_tvbox.entity.SiteRepository;
import cn.har01d.alist_tvbox.entity.Subscription;
import cn.har01d.alist_tvbox.entity.SubscriptionRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.exception.NotFoundException;
import cn.har01d.alist_tvbox.service.metadata.MetadataHttp;
import cn.har01d.alist_tvbox.util.ConfigPayloadExtractor;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.IdUtils;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponents;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.spec.AlgorithmParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.har01d.alist_tvbox.util.Constants.ALI_SECRET;
import static cn.har01d.alist_tvbox.util.Constants.BILIBILI_COOKIE;
import static cn.har01d.alist_tvbox.util.Constants.ANONYMOUS_ACCESS;
import static cn.har01d.alist_tvbox.util.Constants.ENABLED_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.T4_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.USER_TOKEN_PREFIX;

@Slf4j
@Service
@SuppressWarnings("unchecked")
public class SubscriptionService {
    private static final String PLUGIN_RUN_MODE = "plugin_run_mode";
    private static final String PLUGIN_RUN_MODE_PYTHON = "python";
    public static final String ATVP_RUNTIME_REVISION = "host-compat-v1";
    private static final String AUTO_UPDATE_PG = "auto_update_pg";
    private static final String AUTO_UPDATE_ZX = "auto_update_zx";
    private static final String AUTO_UPDATE_XS = "auto_update_xs";
    // 订阅上游拉取出站代理(区别于 GitHub 加速站的 URL 前缀替换):http/socks5 真 proxy,留空直连
    private static final String SUBSCRIPTION_PROXY_KEY = "subscription_proxy";
    private static final String SYSTEM_PLAYBACK_TOKEN_NAME = "系统订阅同步";
    /** WebHome 网页首页站点 key(内置源之一,订阅源管理可禁用/调序/改名)。 */
    private static final String WEB_HOME_KEY = "atv_home";
    /** spring.jar 内容指纹(md5 前 8 位):重打 jar 后 URL 随之变化,播放器按 URL 缓存才会强制重新下载。 */
    private static final String SPIDER_JAR_VERSION = computeSpiderJarVersion();

    private static String computeSpiderJarVersion() {
        try (InputStream in = SubscriptionService.class.getResourceAsStream("/static/spring.jar")) {
            if (in == null) {
                return "0";
            }
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                digest.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 8);
        } catch (Exception e) {
            return "0";
        }
    }

    private final Environment environment;
    private final AppProperties appProperties;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final SettingRepository settingRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final AccountRepository accountRepository;
    private final SiteRepository siteRepository;
    private final ShareRepository shareRepository;
    private final DriverAccountRepository panAccountRepository;
    private final EmbyRepository embyRepository;
    private final FeiniuRepository feiniuRepository;
    private final JellyfinRepository jellyfinRepository;
    private final PluginRepository pluginRepository;
    private final PluginFilterRepository pluginFilterRepository;
    private final AListLocalService aListLocalService;
    private final ConfigFileService configFileService;
    private final TenantService tenantService;
    private final UserService userService;
    private final FileDownloader fileDownloader;
    private final SubscriptionSourceService subscriptionSourceService;
    private final PlaybackTokenRepository playbackTokenRepository;
    private final WebHomeService webHomeService;
    private final HistoryRepository historyRepository;

    private final OkHttpClient okHttpClient = new OkHttpClient();
    // 订阅上游拉取出站代理(全局 Setting subscription_proxy)的客户端缓存与热切换快照,
    // 结构同 TelegramHttp:配置变化清缓存整组换新实例,设置源抖动按上次快照兜底
    private final Map<String, OkHttpClient> subscriptionProxyClients = new ConcurrentHashMap<>();
    private volatile String subscriptionProxySnapshot;
    private final ThreadLocal<String> currentToken = new ThreadLocal<>();
    // 本请求的用户 token 已通过密钥验真(u-{username}-{secret} 形态,checkToken 归一化后记录裸形态)
    private final ThreadLocal<String> verifiedUserToken = new ThreadLocal<>();

    private String tokens = "";
    // 亲友共享模式:安全订阅开启时仍放行无 token 请求,并为其注入首个安全 token(老订阅地址零改动)
    private boolean anonymousAccess;
    // T4 专用接口 token 缓存(Setting T4_TOKEN):/t4/{t4token} 独立地址的钥匙,与 vod token 体系隔离
    private String t4Token;

    public SubscriptionService(Environment environment,
                               AppProperties appProperties,
                               RestTemplateBuilder builder,
                               ObjectMapper objectMapper,
                               JdbcTemplate jdbcTemplate,
                               SettingRepository settingRepository,
                               SubscriptionRepository subscriptionRepository,
                               AccountRepository accountRepository,
                               SiteRepository siteRepository,
                               ShareRepository shareRepository,
                               DriverAccountRepository panAccountRepository,
                               EmbyRepository embyRepository,
                               FeiniuRepository feiniuRepository,
                               JellyfinRepository jellyfinRepository,
                               PluginRepository pluginRepository,
                               PluginFilterRepository pluginFilterRepository,
                               AListLocalService aListLocalService,
                               ConfigFileService configFileService,
                               TenantService tenantService,
                               UserService userService,
                               FileDownloader fileDownloader,
                               SubscriptionSourceService subscriptionSourceService,
                               PlaybackTokenRepository playbackTokenRepository,
                               WebHomeService webHomeService,
                               HistoryRepository historyRepository) {
        this.environment = environment;
        this.appProperties = appProperties;
        this.restTemplate = builder
                .defaultHeader(HttpHeaders.ACCEPT, Constants.ACCEPT)
                .defaultHeader(HttpHeaders.USER_AGENT, Constants.OK_USER_AGENT)
                .build();
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.settingRepository = settingRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.accountRepository = accountRepository;
        this.siteRepository = siteRepository;
        this.shareRepository = shareRepository;
        this.panAccountRepository = panAccountRepository;
        this.embyRepository = embyRepository;
        this.feiniuRepository = feiniuRepository;
        this.jellyfinRepository = jellyfinRepository;
        this.pluginRepository = pluginRepository;
        this.pluginFilterRepository = pluginFilterRepository;
        this.aListLocalService = aListLocalService;
        this.configFileService = configFileService;
        this.tenantService = tenantService;
        this.userService = userService;
        this.fileDownloader = fileDownloader;
        this.subscriptionSourceService = subscriptionSourceService;
        this.playbackTokenRepository = playbackTokenRepository;
        this.webHomeService = webHomeService;
        this.historyRepository = historyRepository;
    }

    @PostConstruct
    public void init() {
        List<Subscription> list = subscriptionRepository.findAll();
        if (list.isEmpty()) {
            tokens = Utils.generateUsername();
            settingRepository.save(new Setting(TOKEN, tokens));
        } else {
            tokens = settingRepository.findById(TOKEN)
                    .map(Setting::getValue)
                    .orElse("");
        }
        // 兜底:TOKEN 缺失或显式空串都生成,保证启动后 tokens 永远非空
        if (StringUtils.isBlank(tokens)) {
            tokens = Utils.generateUsername();
            settingRepository.save(new Setting(TOKEN, tokens));
        }

        if (!settingRepository.existsByName(ENABLED_TOKEN)) {
            settingRepository.save(new Setting(ENABLED_TOKEN, String.valueOf(!tokens.isEmpty())));
        }
        anonymousAccess = Boolean.parseBoolean(settingRepository.findById(ANONYMOUS_ACCESS)
                .map(Setting::getValue)
                .orElse("false"));

        // T4 专用 token:启动缺失即生成(短随机串,与共享 token 同款);重新生成走 regenerateT4Token()
        t4Token = settingRepository.findById(T4_TOKEN).map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(t4Token)) {
            t4Token = Utils.generateUsername();
            settingRepository.save(new Setting(T4_TOKEN, t4Token));
        }

        if (list.isEmpty()) {
            Subscription sub = new Subscription();
            sub.setSid("0");
            sub.setName("默认");
            subscriptionRepository.save(sub);
            sub = new Subscription();
            sub.setSid("1");
            sub.setName("饭太硬");
            sub.setUrl("http://www.饭太硬.com/tv");
            subscriptionRepository.save(sub);
            sub = new Subscription();
            sub.setSid("2");
            sub.setName("菜妮丝");
            sub.setUrl("https://tv.菜妮丝.top");
            subscriptionRepository.save(sub);
            settingRepository.save(new Setting("fix_sid", "true"));
            settingRepository.save(new Setting("fix_sub_id", "true"));

            sub = new Subscription();
            sub.setSid("pg");
            sub.setName("PG");
            sub.setUrl("/pg/jsm.json");
            subscriptionRepository.save(sub);

            sub = new Subscription();
            sub.setSid("ok");
            sub.setName("OK");
            sub.setUrl("http://ok321.top/ok");
            subscriptionRepository.save(sub);

            sub = new Subscription();
            sub.setSid("zx");
            sub.setName("真心");
            sub.setUrl("/zx/FongMi.json");
            subscriptionRepository.save(sub);

            sub = new Subscription();
            sub.setSid("xs");
            sub.setName("潇洒");
            sub.setUrl("/static/xs/TVBoxOSC/tvbox/api.json");
            subscriptionRepository.save(sub);
        } else {
            fixUrl(list);
            fixSid(list);
            fixId(list);
            fixXsSubscription(list);
        }
        List<Subscription> duplicated = new ArrayList<>();
        Map<String, Subscription> map = new HashMap<>();
        for (Subscription sub : list) {
            if (map.containsKey(sub.getSid())) {
                duplicated.add(map.get(sub.getSid()));
            }
            map.put(sub.getSid(), sub);
        }
        subscriptionRepository.deleteAll(duplicated);
    }

    private void fixUrl(List<Subscription> list) {
        for (Subscription sub : list) {
            if ("https://tvbox.cainisi.cf".equals(sub.getUrl())) {
                sub.setUrl("https://tv.菜妮丝.top");
                subscriptionRepository.save(sub);
            } else if ("http://饭太硬.com/tv".equals(sub.getUrl())) {
                sub.setUrl("http://www.饭太硬.com/tv");
                subscriptionRepository.save(sub);
            }
        }
    }

    private void fixSid(List<Subscription> list) {
        String fixed = settingRepository.findById("fix_sid").map(Setting::getValue).orElse(null);
        if (fixed == null) {
            Subscription sub = new Subscription();
            sub.setSid("0");
            sub.setName("默认");
            sub.setUrl("");
            list.add(0, sub);

            for (Subscription subscription : list) {
                if (StringUtils.isBlank(subscription.getSid())) {
                    subscription.setSid(String.valueOf(subscription.getId()));
                }
            }
            subscriptionRepository.saveAll(list);

            settingRepository.save(new Setting("fix_sid", "true"));
        }
    }

    private void fixId(List<Subscription> list) {
        String fixed = settingRepository.findById("fix_sub_id").map(Setting::getValue).orElse(null);
        if (fixed == null) {
            log.warn("fix subscription id");
            int id = 1;
            int max = 1;

            for (var item : list) {
                max = Math.max(max, item.getId());
                item.setId(id++);
            }

            if (max > list.size()) {
                subscriptionRepository.deleteAll();
                jdbcTemplate.execute("update id_generator set next_id=0 where entity_name = 'subscription';");
                subscriptionRepository.saveAll(list);
            }
            jdbcTemplate.execute("update id_generator set next_id=" + list.size() + " where entity_name = 'subscription';");
            settingRepository.save(new Setting("fix_sub_id", "true"));
        }
    }

    private void fixXsSubscription(List<Subscription> list) {
        if (!settingRepository.existsByName("fix_sub_xs")) {
            boolean hasXs = list.stream().anyMatch(s -> "xs".equals(s.getSid()));
            if (!hasXs) {
                Subscription sub = new Subscription();
                sub.setSid("xs");
                sub.setName("潇洒");
                sub.setUrl("/static/xs/TVBoxOSC/tvbox/api.json");
                subscriptionRepository.save(sub);
                list.add(sub);
            }
            settingRepository.save(new Setting("fix_sub_xs", "true"));
        }
    }

    public void checkToken(String rawToken) {
        // u-{username}-{vodSecret} 凭证形态:验真通过则归一化为裸 u-{username}(内容/租户口径不变),
        // 并打上验真标记 —— 凭证注入(tokenm/open/play 直链)只认该标记,裸 u- 无熵不得作为凭证权威
        var credentialUser = userService.findUserByCredentialToken(rawToken);
        if (credentialUser != null) {
            rawToken = UserService.userVodToken(credentialUser.getUsername());
            verifiedUserToken.set(rawToken);
        } else {
            verifiedUserToken.remove();
        }
        currentToken.set(rawToken);
        tenantService.setTenant(rawToken);
        if (!appProperties.isEnabledToken()) {
            return;
        }

        // 亲友共享模式:无 token 请求放行(仍以匿名身份下发配置,个人订阅/凭证端点照旧校验)
        if (anonymousAccess && rawToken.isBlank()) {
            return;
        }

        // 全局 tokens 优先匹配:与用户名撞车时按共享 token 处理,避免被用户名分支抢走
        for (String t : tokens.split(",")) {
            if (t.equals(rawToken)) {
                return;
            }
        }

        // USER 角色的 vod token 为 u-{username}(/api/token 对非 ADMIN 返回该值),内容接口需放行。
        // 裸用户名不再是合法 token;全局 tokens 保存时已过滤 u- 前缀,两个空间不撞车。
        if (userService.usernameOfUserVodToken(rawToken) != null
                && userService.isUsernameExist(userService.usernameOfUserVodToken(rawToken))) {
            return;
        }

        throw new BadRequestException();
    }

    /**
     * 校验订阅 token 是否合法(命中已配置的 token 列表)。不依赖 enabledToken,不做"用户名当 token"旁路。
     */
    public boolean isValidSubscriptionToken(String rawToken) {
        if (StringUtils.isBlank(rawToken) || tokens == null || tokens.isBlank()) {
            return false;
        }
        for (String t : tokens.split(",")) {
            if (!t.isBlank() && t.equals(rawToken)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 凭证类端点(如 /pg/lib/tokenm)专用:始终要求合法订阅 token,不受全局 enabledToken 影响。
     * 兼容性:loadLocalConfigJson 生成的配置已注入 getFirstSubscriptionToken(),合法消费端自带有效 token。
     */
    public void requireSubscriptionToken(String rawToken) {
        currentToken.set(rawToken);
        tenantService.setTenant(rawToken);
        if (!isValidSubscriptionToken(rawToken)) {
            throw new BadRequestException();
        }
    }

    /** 返回首个真实订阅 token(不受 enabledToken/"-" 占位影响);无配置则返回空串。 */
    public String getFirstSubscriptionToken() {
        return tokens.split(",")[0];
    }

    /** vod token → 凭证视角 uid:u-{username}-{secret} 验真 → 该用户;共享 token → 0;其它(含裸 u-)→ -1。 */
    public int credentialAuthorityUidFor(String token) {
        var user = userService.findUserByCredentialToken(token);
        if (user != null) {
            return user.getId() == null ? -1 : user.getId();
        }
        return isValidSubscriptionToken(token) ? 0 : -1;
    }

    /**
     * vod token → 凭证视角 uid:u-{username} → 该用户 id;共享 token → 0(管理级);其它/空 → -1(无 token 上下文)。
     * 播放直连/凭证下发的归属判定统一入口。
     */
    public int credentialUidFor(String token) {
        var user = userService.findByUserVodToken(token);
        if (user != null) {
            return user.getId() == null ? -1 : user.getId();
        }
        if (isValidSubscriptionToken(token)) {
            return 0;
        }
        return -1;
    }

    /**
     * 带"验真"要求的凭证 uid(tokenm/play 直连等无会话凭证下发用):
     * 裸 u-{username} 无熵(用户名可猜测)不得作为凭证权威,返回 -1;
     * 共享 token/全局上下文不受影响;u- 形态须由 checkToken 验真(带密钥)后才认。
     */
    public int verifiedCredentialUidFor(String token) {
        if (token != null && token.startsWith(USER_TOKEN_PREFIX)) {
            return token.equals(verifiedUserToken.get()) ? credentialUidFor(token) : -1;
        }
        return credentialUidFor(token);
    }

    /** 配置生成时的凭证账号:u- token 须验真(带密钥)才注入本人账号;裸 u- 不给本人凭证、也不回落全局 master。 */
    private Optional<Account> credentialAliAccount() {
        int uid = verifiedCredentialUidFor(getCurrentToken());
        if (uid > 0) {
            return accountRepository.findFirstByOwnerUidOrderByIdAsc(uid);
        }
        if (uid == 0) {
            return accountRepository.getFirstByMasterTrue();
        }
        return getCurrentToken().startsWith(USER_TOKEN_PREFIX) ? Optional.empty() : accountRepository.getFirstByMasterTrue();
    }

    private Optional<DriverAccount> credentialQuarkAccount() {
        int uid = verifiedCredentialUidFor(getCurrentToken());
        if (uid > 0) {
            return panAccountRepository.findFirstByOwnerUidAndTypeOrderByIdAsc(uid, DriverType.QUARK);
        }
        if (uid == 0) {
            return panAccountRepository.findByTypeAndMasterTrue(DriverType.QUARK);
        }
        return getCurrentToken().startsWith(USER_TOKEN_PREFIX) ? Optional.empty() : panAccountRepository.findByTypeAndMasterTrue(DriverType.QUARK);
    }

    /** token 模式是否开启(运行时可经 /api/token 切换):TokenFilter 据此收紧无 token 的 /open。 */
    public boolean isTokenEnabled() {
        return appProperties.isEnabledToken();
    }

    public TokenDto getTokens() {
        TokenDto tokenDto = new TokenDto();
        tokenDto.setEnabledToken(appProperties.isEnabledToken());
        tokenDto.setAnonymousAccess(anonymousAccess);

        String role = Optional.of(SecurityContextHolder.getContext())
                .map(SecurityContext::getAuthentication)
                .map(Authentication::getAuthorities)
                .map(e -> e.iterator().next().getAuthority())
                .orElse(Role.USER.name());
        tokenDto.setRole(role);
        // ADMIN 与服务端互访的 CLIENT(X-API-KEY)都返回共享 token;CLIENT principal 是 "client" 而非用户名,
        // u-client 不是合法 vod token,按用户名分支拼会把 API-key 客户端的 VOD 地址弄成永远 400
        if (role.equals(Role.ADMIN.name()) || role.equals(Role.CLIENT.name())) {
            tokenDto.setToken(tokens);
        } else {
            String username = Optional.of(SecurityContextHolder.getContext())
                    .map(SecurityContext::getAuthentication)
                    .map(Authentication::getPrincipal)
                    .map(Object::toString)
                    .orElse("");
            tokenDto.setToken(UserService.userVodToken(username));
        }

        return tokenDto;
    }

    public String getFirstToken() {
        return appProperties.isEnabledToken() ? tokens.split(",")[0] : "-";
    }

    public String getCurrentToken() {
        String token = currentToken.get();
        if (StringUtils.isBlank(token)) {
            return "-";
        }
        return token;
    }

    public String getCurrentOrFirstToken() {
        String value = currentToken.get();
        if (StringUtils.isBlank(value)) {
            return getFirstToken();
        }
        return value;
    }

    public void clearRequestContext() {
        currentToken.remove();
        verifiedUserToken.remove();
        tenantService.clear();
    }

    public TokenDto updateToken(TokenDto dto) {
        if (dto.isEnabledToken() && StringUtils.isBlank(dto.getToken())) {
            tokens = Utils.generateUsername();
        } else {
            // u- 前缀保留给用户级 token(u-{username}),全局 tokens 一律过滤,防止两个空间撞车
        tokens = Arrays.stream(dto.getToken().split(","))
                .filter(StringUtils::isNotBlank)
                .filter(t -> !t.startsWith(USER_TOKEN_PREFIX))
                .collect(Collectors.joining(","));
        }
        // 兜底:任何路径都不得把 tokens 置空(否则 /pg/lib/tokenm 无有效 token 可校验)
        if (tokens.isBlank()) {
            tokens = Utils.generateUsername();
        }
        dto.setToken(tokens);
        aListLocalService.updateSetting("sign_all", String.valueOf(dto.isEnabledToken()), "bool");
        settingRepository.save(new Setting(ENABLED_TOKEN, String.valueOf(dto.isEnabledToken())));
        settingRepository.save(new Setting(TOKEN, tokens));
        appProperties.setEnabledToken(dto.isEnabledToken());
        anonymousAccess = dto.isAnonymousAccess();
        settingRepository.save(new Setting(ANONYMOUS_ACCESS, String.valueOf(anonymousAccess)));
        dto.setAnonymousAccess(anonymousAccess);
        return dto;
    }

    public List<String> getProfiles() {
        return Arrays.asList(environment.getActiveProfiles());
    }

    public List<Subscription> findAll() {
        return subscriptionRepository.findAll();
    }

    public String node(String file) throws IOException {
        log.debug("load file {}", file);
        // 深路径端点(/node/{token}/**)开放了子目录分发,统一拒绝穿越路径
        if (!CatPackageService.isSafePath(file)) {
            throw new NotFoundException("非法路径");
        }
        // bundle 装载器的心跳信标(?stage=xxx):落到文件会 404 并打 ERROR 栈,特判为合法端点
        if ("custom/heartbeat".equals(file)) {
            return "ok";
        }
        if (file.contains("index.config.js")) {
            Path config = Utils.getWebPath("cat", "index.config.js");
            String json = Files.readString(config);
            json = replaceLegacyConfig(json);

            if ("index.config.js".equals(file)) {
                return json;
            } else if ("index.config.js.md5".equals(file)) {
                return Utils.md5(json);
            }
        }
        if ("index.js".equals(file) || "index.js.md5".equals(file)) {
            // 部分宿主(原版猫影视等)拉三件套但不把 index.config.js 传给 start(),
            // bundle 内嵌默认配置里的 ATV_* 占位符必须由服务端注入真实地址,
            // 否则自定义爬虫加载器拿不到后端地址(装载静默失败)。md5 同步动态计算。
            var cached = indexJsCache.get();
            long mtime = Files.getLastModifiedTime(Utils.getWebPath("cat", "index.js")).toMillis();
            String host = readHostAddress();
            // 注入内容含 per-token 成分(ATV_TOKEN/端点 path secret/B站会话键),缓存键必须含 token,
            // 否则第二个用户拿到第一个用户烤好 token 的注入产物
            String token = getCurrentOrFirstToken();
            if (cached == null || cached.mtime != mtime || !cached.host.equals(host) || !cached.token.equals(token)) {
                String replaced = replaceLegacyConfig(Files.readString(Utils.getWebPath("cat", "index.js")));
                cached = new IndexJsCache(mtime, host, token, replaced, Utils.md5(replaced));
                indexJsCache.set(cached);
            }
            return "index.js".equals(file) ? cached.content : cached.md5;
        }
        return Files.readString(Utils.getWebPath("cat", file));
    }

    private record IndexJsCache(long mtime, String host, String token, String content, String md5) {
    }

    private final java.util.concurrent.atomic.AtomicReference<IndexJsCache> indexJsCache = new java.util.concurrent.atomic.AtomicReference<>();

    private String replaceLegacyConfig(String json) {
        String secret = appProperties.isEnabledToken() ? ("/" + getCurrentOrFirstToken()) : "";
        // ATV_* 占位符必须先于 EMBY_URL 等短占位符替换,否则 ATV_EMBY_URL 会被腰斩成 ATV_http://...
        Map<String, String> atvPaths = new LinkedHashMap<>();
        atvPaths.put("ATV_MEDIA_URL", "/media");
        atvPaths.put("ATV_MEDIA_PLAY_URL", "/play");
        atvPaths.put("ATV_PANSOU_URL", "/pansou");
        atvPaths.put("ATV_PANSOU_PLAY_URL", "/play");
        atvPaths.put("ATV_PANSOU_GROUP_URL", "/pansou-group");
        atvPaths.put("ATV_PANSOU_GROUP_PLAY_URL", "/play");
        atvPaths.put("ATV_FEINIU_URL", "/feiniu");
        atvPaths.put("ATV_FEINIU_PLAY_URL", "/feiniu-play");
        atvPaths.put("ATV_EMBY_URL", "/emby");
        atvPaths.put("ATV_EMBY_PLAY_URL", "/emby-play");
        atvPaths.put("ATV_JELLYFIN_URL", "/jellyfin");
        atvPaths.put("ATV_JELLYFIN_PLAY_URL", "/jellyfin-play");
        atvPaths.put("ATV_TGSC_URL", "/tgsc");
        atvPaths.put("ATV_TGSC_PLAY_URL", "/play");
        atvPaths.put("ATV_TG_DB_URL", "/tg-db");
        atvPaths.put("ATV_TG_DB_PLAY_URL", "/play");
        atvPaths.put("ATV_TG_SEARCH_URL", "/tg-search");
        atvPaths.put("ATV_TG_SEARCH_PLAY_URL", "/play");
        atvPaths.put("ATV_TG_WEB_URL", "/tg-search");
        atvPaths.put("ATV_TG_WEB_PLAY_URL", "/play");
        atvPaths.put("ATV_PIAN_DAN_URL", "/pian-dan");
        atvPaths.put("ATV_LIVE_URL", "/live");
        // 网盘解析后端(atv_pan 段),盘搜爬虫文件夹化的关键配置
        String backendAddress = readHostAddress();
        json = json.replace("ATV_API_URL", backendAddress);
        json = json.replace("ATV_TOKEN", appProperties.isEnabledToken() ? getCurrentOrFirstToken() : "-");
        for (Map.Entry<String, String> entry : atvPaths.entrySet()) {
            json = json.replace(entry.getKey(), readHostAddress(entry.getValue() + secret));
        }
        json = json.replace("VOD_URL", readHostAddress("/vod" + secret));
        json = json.replace("VOD1_URL", readHostAddress("/vod1" + secret));
        // B站 api URL 烤入设备标识:token 是共享的(亲友同链),翻页会话按客户端隔离;
        // query 参数形态 —— 个别客户端若拼接丢参,只是回落共享桶(软失败),协议无破坏。
        // 键必须 token 级稳定派生而非每次请求随机:index.config.js 的注入内容含此键,
        // 随机键会令其 md5 逐请求变化,原版 App 这类 md5 驱动的配置更新器永远无法收敛
        // (反复重拉 config、引擎不启动、站点全空,2026-12-26 原版实测)。
        String biliDeviceKey = Utils.md5("bili-client-" + getCurrentOrFirstToken()).substring(0, 8);
        json = json.replace("BILIBILI_URL", readHostAddress("/bilibili" + secret) + "?client=" + biliDeviceKey);
        json = json.replace("YOUTUBE_URL", readHostAddress("/youtube" + secret));
        json = json.replace("EMBY_URL", readHostAddress("/emby" + secret));
        // 凭证注入按 token 归属:u- token 只注入本人账号凭证,全局 master 凭证不下发给普通用户;
        // 猫源占位符受矩阵 cat 行控制(#1084,行关/总开关关时替换为空值,模板结构不动)
        String ali = appProperties.allowPluginDrive("cat", "ali") ? credentialAliAccount().map(Account::getRefreshToken).orElse("") : "";
        json = json.replace("ALI_TOKEN", ali);
        ali = appProperties.allowPluginDrive("cat", "ali") ? credentialAliAccount().map(Account::getOpenToken).orElse("") : "";
        json = json.replace("ALI_OPEN_TOKEN", ali);

        String quarkCookie = appProperties.allowPluginDrive("cat", "quark") ? credentialQuarkAccount().map(DriverAccount::getCookie).orElse("") : "";
        json = json.replace("QUARK_COOKIE", quarkCookie);

        String address = readHostAddress();
        json = json.replace("DOCKER_ADDRESS", address);
        json = json.replace("ATV_ADDRESS", address);
        return json;
    }


    public int syncCat() {
        return syncCat(false);
    }

    public int syncCat(boolean auto) {
        if (!auto || isAutoUpdateEnabled(AUTO_UPDATE_PG)) {
            fileDownloader.runTask("pg");
        }
        if (!auto || isAutoUpdateEnabled(AUTO_UPDATE_ZX)) {
            fileDownloader.runTask("zx");
        }
        if (!auto || isAutoUpdateEnabled(AUTO_UPDATE_XS)) {
            fileDownloader.runTask("xs");
        }

        var files = configFileService.list();
        for (var file : files) {
            if (file.getPath().startsWith("/www/")) {
                try {
                    configFileService.writeFileContent(file);
                } catch (IOException e) {
                    log.warn("Write file failed.", e);
                }
            }
        }

        return 0;
    }

    private boolean isAutoUpdateEnabled(String name) {
        return settingRepository.findById(name)
            .map(Setting::getValue)
            .map("true"::equalsIgnoreCase)
            .orElse(true);
    }

    public Map<String, Object> subscription(String token, String id) {
        // u-{username}-{secret} 凭证形态归一化为裸 u-{username}:归属判定与 configUrl 均按裸口径
        var credentialUser = userService.findUserByCredentialToken(token);
        if (credentialUser != null) {
            token = UserService.userVodToken(credentialUser.getUsername());
        }
        Subscription subscription = subscriptionRepository.findBySid(id).orElseThrow(NotFoundException::new);
        // 归属隔离:个人订阅(ownerUid>0)仅归属人本人的 u- token(或管理级共享 token)可取;
        // 个人订阅默认 sid=数字 id,可枚举,不做校验等于向任意用户泄漏其私有上游 URL 与 override 配置
        if (subscription.getOwnerUid() > 0 && credentialUidFor(token) != subscription.getOwnerUid()) {
            throw new NotFoundException();
        }
        String apiUrl = subscription.getUrl();
        String override = subscription.getOverride();
        String sort = subscription.getSort();
        String configUrl = readHostAddress("/sub" + (StringUtils.isNotBlank(token) ? "/" + token : "") + "/" + id);

        return subscription(token, id, apiUrl, override, sort, configUrl);
    }

    /**
     * T4 模式订阅配置(/t4/{token}/{id}):与 /sub 同一份配置多做一次站点变换 ——
     * 内置 csp_* 站点改为 type 4 + api 指回本服务 /t4 适配层(T4Controller 逐参数复刻
     * spring.jar 各 spider 的回源调用),客户端零设备端代码,跨平台壳子可直接接。
     * type 3 站点(插件源/WebHome/上游 spider)整体移除:无 jar 能力的壳子用不了,
     * 留着是死重;type 0/1/2 的普通 HTTP 站点保留。全局 spider 字段(spring.jar)一并移除,
     * T4 壳子完全不下载 jar。归属隔离与 /sub 同口径。
     */
    public Map<String, Object> subscriptionT4(String token, String id) {
        return subscriptionT4(token, id, false);
    }

    /**
     * @param pluginRuntime 服务端 Python 插件运行时是否就绪(PluginWorkerService.isAvailable()):
     *                      就绪时插件源(spider 插件)同样 T4 化,否则维持移除口径
     */
    public Map<String, Object> subscriptionT4(String token, String id, boolean pluginRuntime) {
        if (!appProperties.isT4Enabled()) {
            throw new NotFoundException();
        }
        // 仅独立地址模式(t4_standalone_only):旧订阅形态不再生成配置(T4Controller 层守卫的双保险),
        // T4 只经 /t4/{t4_token} 独立地址开放(standaloneT4 不受影响)
        if (appProperties.isT4StandaloneOnly()) {
            throw new NotFoundException();
        }
        var credentialUser = userService.findUserByCredentialToken(token);
        if (credentialUser != null) {
            token = UserService.userVodToken(credentialUser.getUsername());
        }
        Subscription subscription = subscriptionRepository.findBySid(id).orElseThrow(NotFoundException::new);
        if (subscription.getOwnerUid() > 0 && credentialUidFor(token) != subscription.getOwnerUid()) {
            throw new NotFoundException();
        }
        Map<String, Object> config = subscription(token, id);
        applyT4(token, config, pluginRuntime);
        return config;
    }

    /**
     * T4 专用 token 是否命中(独立于 vod token 体系,不与共享/u- token 撞车)。
     */
    public boolean isT4Token(String rawToken) {
        return t4Token != null && t4Token.equals(rawToken);
    }

    /**
     * T4 端点入口统一换算:命中 T4 专用 token → 背后 vod token(安全订阅开启时取首个共享
     * token,否则空串=无 token 口径);未命中原样返回(旧 vod token 形态继续走 checkToken)。
     * T4 token 只保护配置地址/五动作这个面;play 响应内嵌的 /p/{vodToken} 与 T3 spring.jar 同口径。
     */
    public String resolveT4Token(String rawToken) {
        if (isT4Token(rawToken)) {
            if (isTokenEnabled() && StringUtils.isNotBlank(tokens)) {
                return tokens.split(",")[0].trim();
            }
            return "";
        }
        return rawToken;
    }

    /**
     * 重新生成 T4 专用 token:存量壳子的 /t4 地址立即失效,须改用新地址重新拉取配置。
     */
    public String regenerateT4Token() {
        t4Token = Utils.generateUsername();
        settingRepository.save(new Setting(T4_TOKEN, t4Token));
        return t4Token;
    }

    /**
     * 自定义 T4 专用 token:4-64 位字母/数字/中划线/下划线(字母或数字开头)。
     * 纯数字拒绝——单段路径 /t4/{x} 先比对 T4 token 再回落旧裸订阅号,纯数字会遮蔽
     * 旧 /t4/{订阅号} 形态;u- 前缀拒绝(用户 vod token 保留空间,两个命名空间永不撞车)。
     */
    public String updateT4Token(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_-]{3,63}") || value.matches("\\d+")
                || value.startsWith(USER_TOKEN_PREFIX)) {
            throw new BadRequestException("T4 Token 须为 4-64 位字母/数字/中划线/下划线(字母或数字开头),且不能是纯数字或 u- 前缀");
        }
        t4Token = value;
        settingRepository.save(new Setting(T4_TOKEN, t4Token));
        return t4Token;
    }

    public String getT4Token() {
        return t4Token;
    }

    /**
     * 独立 T4 配置(/t4/{t4token}):与订阅无关 —— 上游站点全是 type 3,applyT4 一律删除,
     * 任何订阅号取出的 T4 配置等价,故不再挂订阅号。空上游生成自配置后做同一变换;
     * applyT4 对非 u- token 原样透传,站点 api 路径段自然是 /t4/{t4token}/v/...。
     */
    public Map<String, Object> standaloneT4(String pathToken, boolean pluginRuntime) {
        if (!appProperties.isT4Enabled()) {
            throw new NotFoundException();
        }
        String token = resolveT4Token(pathToken);
        Map<String, Object> config = subscription(token, "", "", "", "", "");
        applyT4(pathToken, config, pluginRuntime);
        return config;
    }

    /**
     * 猫影视 node 接口的 T4 桥(CatT4BridgeService):当前 vod token 口径的 T4 站点表(type 4 生成态)。
     * 与 standaloneT4 同构(空上游自配置 + applyT4),差异仅 token 不经 resolveT4Token——/node 路径上
     * 的本来就是 vod token;安全 Token(凭证形态)归一为用户 vod token,与 subscriptionT4 同口径。
     * 硬边界:T4 关闭或仅独立地址开启时返回空表(per-token URL /t4/{vodtoken}/... 会被 404,生成即死链)。
     */
    public List<Map<String, Object>> t4SitesForCat(String rawToken, boolean pluginRuntime) {
        if (!appProperties.isT4Enabled() || appProperties.isT4StandaloneOnly()) {
            return List.of();
        }
        String token = rawToken;
        var credentialUser = userService.findUserByCredentialToken(token);
        if (credentialUser != null) {
            token = UserService.userVodToken(credentialUser.getUsername());
        }
        Map<String, Object> config = subscription(token, "", "", "", "", "");
        applyT4(token, config, pluginRuntime);
        return config.get("sites") instanceof List<?> sites ? asSiteMaps(sites) : List.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asSiteMaps(List<?> sites) {
        return sites.stream()
                .filter(Map.class::isInstance)
                .map(s -> (Map<String, Object>) s)
                .toList();
    }

    /** T4 可适配的内置站点(= spring.jar 内纯管道 spider,业务全在本服务端控制器)。 */
    public static final Set<String> T4_SITE_KEYS = Set.of(
            "csp_AList", "csp_XiaoYa", "csp_PianDan", "csp_Media", "csp_BiliBili", "csp_YouTube",
            "csp_Emby", "csp_Jellyfin", "csp_FeiNiu", "csp_Live", "csp_TgDouBan",
            "csp_TgChannel", "csp_TgWeb", "csp_FishPanSou", "csp_FishPanSouGroup",
            "csp_Push");

    private void applyT4(String token, Map<String, Object> config, boolean pluginRuntime) {
        if (!(config.get("sites") instanceof List<?> sites)) {
            return;
        }
        // api 嵌入凭证形态 token(同 buildSite ext 口径):裸订阅为 "-"
        String embedToken = token.startsWith(USER_TOKEN_PREFIX)
                ? token + "-" + userService.vodSecretOf(userService.findByUserVodToken(token))
                : token;
        String base = readHostAddress("");
        // T4 不可见源(订阅源管理「T4」开关):站点从 T4 配置删除;T3 订阅不受影响
        Set<String> t4Hidden = subscriptionSourceService.t4HiddenSiteKeys();
        Iterator<?> it = sites.iterator();
        while (it.hasNext()) {
            // api 可能缺失(上游配置的无 api 条目);SetN.contains(null) 会 NPE,先判空
            if (!(it.next() instanceof Map<?, ?> raw)) {
                continue;
            }
            String api = raw.get("api") instanceof String value ? value : null;
            Object siteKey = raw.get("key");
            if (api != null && T4_SITE_KEYS.contains(api)) {
                // T4 不可见内置源(订阅源管理「T4」开关):api=siteKey=内置源 key,直接删除
                if (t4Hidden.contains(api)) {
                    log.debug("t4 hidden builtin site: {}", siteKey);
                    it.remove();
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> site = (Map<String, Object>) raw;
                site.put("type", 4);
                // URL 路径段去 csp_ 前缀(csp_ 是 type3 的 jar 类寻址约定,T4 的 api 是纯 URL 用不上);
                // 站点 key 保留 csp_ 原值——T3/T4 两份配置同 key,客户端观看历史按 key 关联对齐
                site.put("api", base + "/t4/" + (embedToken.isBlank() ? "-" : embedToken) + "/v/" + api.substring(4));
                site.remove("jar");
                site.remove("ext");
                log.debug("t4 site: {} -> {}", site.get("key"), site.get("api"));
                continue;
            }
            // 插件源(spider 插件):服务端 Python 运行时就绪时同样 T4 化——api 指回
            // /t4/{token}/v/{插件站点 key},T4Controller 转投 PluginWorkerService 执行;
            // T4 不可见者(站点 key=pluginSiteKey 同源)不 T4 化,落到下方 type 3 移除分支删除
            if (pluginRuntime && api != null
                    && (api.equals("csp_PyProxy") || api.startsWith(base + "/Atvp.py"))
                    && !(siteKey instanceof String key && t4Hidden.contains(key))) {
                @SuppressWarnings("unchecked")
                Map<String, Object> site = (Map<String, Object>) raw;
                site.put("type", 4);
                site.put("api", base + "/t4/" + (embedToken.isBlank() ? "-" : embedToken) + "/v/" + site.get("key"));
                site.remove("jar");
                site.remove("ext");
                log.debug("t4 plugin site: {} -> {}", site.get("key"), site.get("api"));
                continue;
            }
            // 其余 type 3 站点移除:上游 spider/网页源等要 jar 或设备端运行时,
            // T4 壳子(无 jar 加载器)点开即废;type 0/1/2 的普通 HTTP 站点不受影响
            if (Integer.valueOf(3).equals(raw.get("type"))) {
                log.debug("t4 remove type 3 site: {}", raw.get("key"));
                it.remove();
            }
        }
        // 全局 spider 字段随移除:type 3 已清空,jar 无人消费,客户端不再下载 spring.jar
        config.remove("spider");
    }

    public Map<String, Object> subscription(String token, String apiUrl, String override, String sort) {
        return subscription(token, "", apiUrl, override, sort, "");
    }

    private Map<String, Object> subscription(String token, String subscriptionId, String apiUrl, String override, String sort,
                                             String configUrl) {
        if (apiUrl == null) {
            apiUrl = "";
        }
        Map<String, Object> config = new HashMap<>();
        // 空上游(独立 T4 配置等):跳过合并循环,零网络零副作用
        if (StringUtils.isNotBlank(apiUrl)) {
            for (String url : apiUrl.split(",")) {
                String[] parts = url.split("@", 2);
                String prefix = "";
                if (parts.length == 2) {
                    prefix = parts[0].trim() + "@";
                    url = parts[1].trim();
                }
                overrideConfig(config, fixUrl(url.trim()), prefix, getConfigData(url.trim()));
            }
        }

        // 上游订阅的 spider 会在 overrideConfig 中直接写入全局字段,抢占 TVBox 唯一的主 spider 位,
        // 导致本项目 spring.jar 不随订阅加载,其代理/播放同步等常驻服务不启动。
        // 全局主 spider 固定为本项目 spring.jar;上游 spider 已在合并 sites 时降级为上游站点的 jar 属性。
        // 用户在全局或订阅覆盖配置中显式指定 spider 时以用户为准(两处均在此后应用)。
        config.put("spider", spiderJarUrl());

//        injectCookies(config);

        sortSites(config, sort);

        // 应用全局配置
        applyGlobalConfig(config);

        if (StringUtils.isNotBlank(override)) {
            config = overrideConfig(config, override);
        }

        int order = addSite(token, subscriptionId, config, configUrl);

        if (StringUtils.isNotBlank(override)) {
            fixSiteOrder(config, order);
        }

        // should after overrideConfig
        resolveAndApplyFilters(config, getGlobalConfig(), parseOverride(override));

        if (StringUtils.isBlank(sort)) {
            sortSitesByOrder(config);
        }

        try {
            replaceAliToken(config);
        } catch (Exception e) {
            log.warn("", e);
        }

        if (config.containsKey("headers")) {
            List<Map<String, Object>> headers = new ArrayList<>((List<Map<String, Object>>) config.get("headers"));
            headers.add(buildHeader("img\\d+.doubanio.com"));
            config.put("headers", headers);
        } else {
            config.put("headers", List.of(buildHeader("img\\d+.doubanio.com")));
        }

        if (config.containsKey("parses")) {
            List<Map<String, Object>> parses = new ArrayList<>((List<Map<String, Object>>) config.get("parses"));
            parses.addFirst(addXiaMi());
            config.put("parses", parses);
        } else {
            config.put("parses", List.of(addXiaMi()));
        }

//        addRules(config);

        log.debug("{} {}", apiUrl, config);
        return config;
    }

    private Map<String, Object> buildHeader(String host) {
        return Map.of("host", host, "header", Map.of("Referer", "https://movie.douban.com"));
    }

    private Map<String, Object> addXiaMi() {
        return buildParse("虾米", "https://jx.xmflv.com/?url=", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/110.0.0.0 Safari/537.36 Edg/110.0.1587.57");
    }

    private Map<String, Object> buildParse(String name, String url, String userAgent) {
        return Map.of("name", name, "url", url, "type", 0, "ext", Map.of("header", Map.of("User-Agent", userAgent)));
    }

    private void replaceAliToken(Map<String, Object> config) {
        // u- 用户 token 不注入 secret URL:该 secret 解锁 /cookies/{secret} 全量凭证端点,不得进 USER 配置。
        // 占位符原样保留,spider 按"无 token"降级(阿里可扫码登录)
        if (credentialUidFor(getCurrentToken()) > 0) {
            return;
        }
        // 凭证同步关闭(#1084):不再向第三方站点 ext 注入凭证直链(/ali/token、/quark/cookie)
        // 与 B站 cookie 原文,占位符原样保留,第三方插件按未配置降级(扫码/手贴登录)
        if (!appProperties.isClientCookieSync()) {
            return;
        }
        List<Map<String, Object>> list = (List<Map<String, Object>>) config.get("sites");
        String secret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElseThrow();
        String tokenUrl = shareRepository.countByType(0) > 0 ? readHostAddress("/ali/token/" + secret) : null;
        String cookieUrl = panAccountRepository.findByTypeAndMasterTrue(DriverType.QUARK).isPresent() ? readHostAddress("/quark/cookie/" + secret) : null;
        for (Map<String, Object> site : list) {
            Object obj = site.get("ext");
            String api = (String) site.get("api");
            if (obj instanceof String) {
                String ext = (String) obj;
                String text = ext;
                if (tokenUrl != null) {
                    text = text.replace("http://127.0.0.1:9978/file/tvfan/token.txt", tokenUrl)
                            .replace("http://127.0.0.1:9978/file/tvfan/tokengo.txt", tokenUrl)
                            .replace("http://127.0.0.1:9978/file/tvbox/token.txt", tokenUrl)
                            .replace("http://127.0.0.1:9978/file/cainisi/token.txt", tokenUrl)
                            .replace("http://127.0.0.1:9978/file/fatcat/token.txt", tokenUrl);
                }
                if (!ext.equals(text)) {
                    log.info("replace token url in ext: {}", ext);
                    site.put("ext", text);
                }
            } else if (obj instanceof Map) {
                Map map = (Map) obj;
                if (tokenUrl != null && "file://TV/ali_token.txt".equals(map.get("token"))) {
                    map.put("token", tokenUrl);
                }
                if (cookieUrl != null && "file://TV/quark_cookie.txt".equals(map.get("cookie"))) {
                    map.put("cookie", cookieUrl);
                }
                if (tokenUrl != null && map.containsKey("aliToken")) {
                    map.put("aliToken", tokenUrl); // tvfan/token.txt
                }
                if (cookieUrl != null && map.containsKey("quarkCookie")) {
                    map.put("quarkCookie", cookieUrl); // tvfan/cookie.txt
                }
                if ("csp_Bili".equals(api) && map.containsKey("cookie")) {
                    map.put("cookie", settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse(""));
                }
            }
        }
    }

    private void injectCookies(Map<String, Object> config) {
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        List<Map<String, Object>> list = new ArrayList<>();
        boolean tvFan = false;
        for (Map<String, Object> site : sites) {
            Object ext = site.get("ext");
            if (ext instanceof String str) {
                if (str.contains("Cloud-drive")) {
                    tvFan = true;
                }
            } else if (ext instanceof Map map) {
                if (map.containsKey("Cloud-drive")) {
                    tvFan = true;
                }
            }
            Object api = site.get("api");
            if (api instanceof String str) {
                if ("csp_BiliGuard".equals(str)) {
                    list.add(site);
                }
            }
        }

        if (tvFan) {
            String cookie = settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("");
            for (Map<String, Object> site : list) {
                Object ext = site.get("ext");
                if (ext instanceof String json) {
                    log.debug(json);
                } else if (ext instanceof Map map) {
                    map.put("cookie", cookie);
                }
            }
        }
    }

    private void sortSites(Map<String, Object> config, String sort) {
        List<Map<String, String>> list = (List<Map<String, String>>) config.get("sites");
        if (StringUtils.isNotBlank(sort)) {
            if (list == null) {
                return;
            }
            log.info("sort by filed {}", sort);
            list.sort(Comparator.comparing(a -> String.valueOf(a.get(sort)), Comparator.nullsFirst(Comparator.naturalOrder())));
        } else {
            List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
            if (sites == null) {
                return;
            }
            int order = 5000;
            for (Map<String, Object> site : sites) {
                if (!site.containsKey("order")) {
                    site.put("order", order);
                    order += 10;
                }
            }
        }
    }

    private void sortSitesByOrder(Map<String, Object> config) {
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        sites.sort(Comparator.comparing(a -> {
            Object order = a.get("order");
            if (order == null) {
                return 9000;
            } else if (order instanceof Integer) {
                return (Integer) order;
            } else {
                try {
                    return Integer.parseInt(order.toString());
                } catch (NumberFormatException e) {
                    return 9000;
                }
            }
        }));
    }

    private void fixSiteOrder(Map<String, Object> config, int order) {
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        for (Map<String, Object> site : sites) {
            if (!site.containsKey("order")) {
                site.put("order", order);
                order += 10;
            }
        }
    }

    private Map<String, Object> getConfigData(String apiUrl) {
        String configKey = null;
        String configUrl = apiUrl;
        String pk = ";pk;";
        if (apiUrl != null && apiUrl.contains(pk)) {
            String[] a = apiUrl.split(pk);
            configUrl = a[0];
            configKey = a[1];
        }
//        if (StringUtils.isNotBlank(configUrl) && !configUrl.startsWith("http")) {
//            configUrl = "http://" + configUrl;
//        }

        String json = loadConfigJson(configUrl);
        URL api = fixUrl(apiUrl);
        if (json != null && api != null) {
            String url = resolveUrl(api, "../");
            if (url != null) {
                json = json.replace("../", url);
            }

            url = resolveUrl(api, "./");
            if (url != null) {
                json = json.replace("./", url);
            }
        }

        Map<String, Object> config = convertResult(json, configKey);
        if (configUrl == null || configUrl.isEmpty()) {
            return handleIptv(config);
        }
        return config;
    }

    private Map<String, Object> handleIptv(Map<String, Object> config) {
        if (Files.exists(Utils.getWebPath("tvbox", "iptv.m3u"))) {
            return config;
        }

        Object obj = config.get("lives");
        if (obj instanceof List) {
            List<Map<String, Object>> list = (List<Map<String, Object>>) obj;
            list = list.stream().filter(e -> !"我的私用".equals(e.get("name"))).collect(Collectors.toList());
            config.put("lives", list);
        }
        return config;
    }

    static List<String> normalizeWhitelist(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        Object obj = source.get("sites-whitelist");
        if (obj instanceof List<?> list && !list.isEmpty()) {
            List<String> result = new ArrayList<>();
            for (Object o : list) {
                result.add(String.valueOf(o));
            }
            return result;
        }
        return null;
    }

    static Map<String, Object> normalizeBlacklist(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        Map<String, Object> result = new HashMap<>();
        Object blacklist = source.get("blacklist");
        if (blacklist instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getValue() instanceof List<?> list && !list.isEmpty()) {
                    result.put(String.valueOf(e.getKey()), new ArrayList<>(list));
                }
            }
        }
        Object sitesBlacklist = source.get("sites-blacklist");
        if (sitesBlacklist instanceof List<?> list && !list.isEmpty()) {
            List<Object> sites = (List<Object>) result.computeIfAbsent("sites", k -> new ArrayList<>());
            for (Object o : list) {
                if (!sites.contains(o)) {
                    sites.add(o);
                }
            }
        }
        return result.isEmpty() ? null : result;
    }

    static void resolveAndApplyFilters(Map<String, Object> config, Map<String, Object> globalConfig, Map<String, Object> override) {
        List<String> globalWhitelist = normalizeWhitelist(globalConfig);
        Map<String, Object> globalBlacklist = normalizeBlacklist(globalConfig);
        List<String> subWhitelist = normalizeWhitelist(override);
        Map<String, Object> subBlacklist = normalizeBlacklist(override);

        // 清除合并残留,避免外泄/重复应用
        config.remove("sites-whitelist");
        config.remove("sites-blacklist");
        config.remove("blacklist");

        List<String> finalWhitelist;
        Map<String, Object> finalBlacklist;
        if (subWhitelist != null) {
            finalWhitelist = subWhitelist;
            finalBlacklist = null;
        } else if (subBlacklist != null) {
            finalWhitelist = null;
            finalBlacklist = subBlacklist;
        } else if (globalWhitelist != null) {
            finalWhitelist = globalWhitelist;
            finalBlacklist = null;
        } else {
            finalWhitelist = null;
            finalBlacklist = globalBlacklist;
        }

        if (finalWhitelist != null) {
            config.put("sites-whitelist", finalWhitelist);
            handleWhitelist(config); // 白名单模式忽略黑名单
        } else {
            if (finalBlacklist != null) {
                config.put("blacklist", finalBlacklist);
            }
            removeBlacklist(config); // 应用黑名单对象 + 始终移除 Alist1
        }
    }

    private Map<String, Object> parseOverride(String override) {
        if (StringUtils.isBlank(override)) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(override, Map.class);
        } catch (Exception e) {
            log.warn("parse override for filters failed", e);
            return new HashMap<>();
        }
    }

    private static void handleWhitelist(Map<String, Object> config) {
        try {
            Object obj1 = config.get("sites-whitelist");
            Object obj2 = config.get("sites");
            if (obj1 instanceof List && obj2 instanceof List) {
                List<Map<String, Object>> list = (List<Map<String, Object>>) obj2;
                Set<String> set = new HashSet<>((List<String>) obj1);
                list = list.stream().filter(e -> set.contains(e.get("key"))).collect(Collectors.toList());
                config.put("sites", list);
            }
            config.remove("sites-whitelist");
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private static void removeBlacklist(Map<String, Object> config) {
        try {
            Object obj1 = config.get("sites-blacklist");
            if (obj1 == null) {
                obj1 = new ArrayList<String>();
            }
            Object obj2 = config.get("sites");
            if (obj1 instanceof List && obj2 instanceof List) {
                List<Map<String, Object>> list = (List<Map<String, Object>>) obj2;
                Set<String> set = new HashSet<>((List<String>) obj1);
                set.add("Alist1");
                list = list.stream().filter(e -> !set.contains(e.get("key"))).collect(Collectors.toList());
                config.put("sites", list);
                log.info("remove sites: {}", set);
            }
            config.remove("sites-blacklist");
        } catch (Exception e) {
            log.warn("", e);
        }

        try {
            Object obj = config.get("blacklist");
            if (obj instanceof Map) {
                Map<String, Object> blacklist = (Map<String, Object>) obj;
                removeBlacklist(config, blacklist, "sites");
                removeBlacklist(config, blacklist, "lives");
                removeBlacklist(config, blacklist, "rules");
                removeBlacklist(config, blacklist, "parses");
            }
            config.remove("blacklist");
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private static void removeBlacklist(Map<String, Object> config, Map<String, Object> blacklist, String type) {
        Object obj1 = blacklist.get(type);
        if (obj1 == null) {
            obj1 = new ArrayList<String>(); // to remove Alist1 site
        }
        Object obj2 = config.get(type);
        if (obj1 instanceof List && obj2 instanceof List) {
            Set<String> set = new HashSet<>((List<String>) obj1);
            if (!set.isEmpty()) {
                String key;
                if ("sites".equals(type)) {
                    key = "key";
                    set.add("Alist1");
                } else {
                    key = "name";
                }
                List<Map<String, Object>> list = (List<Map<String, Object>>) obj2;
                list = list.stream().filter(e -> !set.contains(e.get(key))).collect(Collectors.toList());
                config.put(type, list);
                log.info("remove {}: {}", type, set);
            }
        }
    }

    private Map<String, Object> overrideConfig(Map<String, Object> config, String json) {
        try {
            json = Pattern.compile("^\\s*#.*\n?", Pattern.MULTILINE).matcher(json).replaceAll("");
            json = Pattern.compile("^\\s*//.*\n?", Pattern.MULTILINE).matcher(json).replaceAll("");
            String address = readHostAddress();
            json = json.replace("DOCKER_ADDRESS", address);
            json = json.replace("ATV_ADDRESS", address);
            json = json.replace("BILI_COOKIE", settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse(""));
            json = json.replace("TOKEN", getCurrentOrFirstToken());
            json = json.replace("WALLPAPER_API", address + "/wallpaper/" + getCurrentOrFirstToken());
            Map<String, Object> override = objectMapper.readValue(json, Map.class);
            overrideConfig(config, null, "", override);
            return replaceString(config, override);
        } catch (Exception e) {
            log.warn("", e);
        }
        return config;
    }

    private Map<String, Object> replaceString(Map<String, Object> config, Map<String, Object> override) {
        try {
            Object obj = override.get("replace");
            if (obj instanceof Map) {
                config.remove("replace");
                Map<Object, Object> replace = (Map<Object, Object>) obj;
                String configJson = objectMapper.writeValueAsString(config);
                for (Map.Entry<Object, Object> entry : replace.entrySet()) {
                    if (entry.getKey() instanceof String && entry.getValue() instanceof String) {
                        String key = (String) entry.getKey();
                        String value = (String) entry.getValue();
                        String address = readHostAddress();
                        value = value.replace("DOCKER_ADDRESS", address);
                        value = value.replace("ATV_ADDRESS", address);
                        value = value.replace("TOKEN", getCurrentOrFirstToken());
                        log.info("replace text '{}' by '{}'", key, value);
                        configJson = configJson.replace(key, value);
                    }
                }
                return objectMapper.readValue(configJson, Map.class);
            }
        } catch (Exception e) {
            log.warn("", e);
        }
        return config;
    }

    private static void overrideConfig(Map<String, Object> config, URL url, String prefix, Map<String, Object> override) {
        for (Map.Entry<String, Object> entry : override.entrySet()) {
            try {
                String key = entry.getKey();
                Object value = entry.getValue();
                if (value instanceof Collection) {
                    String keyName = "name";
                    String spider = null;
                    if ("sites".equals(key)) {
                        keyName = "key";
                        spider = (String) override.get("spider");
                        if (StringUtils.isBlank(spider)) {
                            spider = (String) config.get("spider");
                        }
                        if (StringUtils.isNotBlank(spider) && url != null) {
                            spider = resolveUrl(url, spider);
                        }
                    } else if ("headers".equals(key)) {
                        keyName = "host";
                    }
                    log.debug("overrideConfig: {} {} {}", key, keyName, value);
                    overrideList(config, override, prefix, spider, key, keyName);
                } else {
                    config.put(key, value);
                }
            } catch (Exception e) {
                log.warn("", e);
            }
        }

        if (url != null) {
            fixApiUrl(config, url);
            fixExtUrl(config, url);
        }
    }

    public static String resolveUrl(URL url, String relativePath) {
        try {
            return new URL(url, relativePath).toString();
        } catch (MalformedURLException e) {
            log.warn("", e);
            return null;
        }
    }

    private static void fixApiUrl(Map<String, Object> config, URL url) {
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        if (sites == null) {
            return;
        }
        for (Map<String, Object> site : sites) {
            Object api = site.get("api");
            if (api instanceof String apiUrl) {
                if (apiUrl.startsWith("./")) {
                    api = resolveUrl(url, apiUrl);
                    site.put("api", api);
                    log.debug("api {} -> {}", apiUrl, api);
                } else if (apiUrl.startsWith("/")) {
                    api = resolveUrl(url, apiUrl);
                    site.put("api", api);
                    log.debug("api {} -> {}", apiUrl, api);
                }
            }
        }
    }

    private static void fixExtUrl(Map<String, Object> config, URL url) {
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        if (sites == null) {
            return;
        }
        for (Map<String, Object> site : sites) {
            Object ext = site.get("ext");
            if (ext instanceof String extUrl) {
                if (extUrl.startsWith("./")) {
                    ext = resolveUrl(url, extUrl);
                    site.put("ext", ext);
                    log.debug("ext {} -> {}", extUrl, ext);
                } else if (extUrl.startsWith("/")) {
                    ext = resolveUrl(url, extUrl);
                    site.put("ext", ext);
                    log.debug("ext {} -> {}", extUrl, ext);
                }
            }
        }
    }

    private static URL fixUrl(String url) {
        if (StringUtils.isBlank(url) || !url.startsWith("http")) {
            return null;
        }

        try {
            return new URL(url);
        } catch (MalformedURLException e) {
            log.warn("", e);
            return null;
        }
    }

    private static void overrideList(Map<String, Object> config, Map<String, Object> override, String prefix, String spider, String name, String keyName) {
        try {
            List<Object> overrideList = (List<Object>) override.get(name);
            Object obj = config.get(name);
            if (obj == null) {
                if (name.equals("sites")) {
                    List<Map<String, Object>> sites = (List<Map<String, Object>>) override.get(name);
                    for (Map<String, Object> site : sites) {
                        site.put("name", prefix + site.get("name"));
                        if (StringUtils.isNotBlank(spider) && site.get("jar") == null && Objects.equals(site.get("type"), 3)) {
                            String api = (String) site.get("api");
                            if (api != null && !api.startsWith("http")) {
                                site.put("jar", spider);
                            }
                        }
                    }
                }
                config.put(name, overrideList);
            } else if (obj instanceof List) {
                List<Object> list = (List<Object>) config.get(name);
                if ((list.isEmpty() || list.get(0) instanceof String) || (overrideList.isEmpty() || overrideList.get(0) instanceof String)) {
                    list.addAll(overrideList);
                } else {
                    List<Map<String, Object>> configList = (List<Map<String, Object>>) config.get(name);
                    overrideCollection(configList, (List<Map<String, Object>>) override.get(name), prefix, spider, name, keyName);
                }
            } else {
                log.warn("type not match: {} {}", name, obj);
            }
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private static void overrideCollection(List<Map<String, Object>> configList, List<Map<String, Object>> overrideList, String prefix, String spider, String name, String keyName) {
        Map<Object, Map<String, Object>> map = new HashMap<>();
        for (Map<String, Object> site : configList) {
            Object key = site.get(keyName);
            if (key != null) {
                map.put(key, site);
            }
        }

        int index = 0;
        for (Map<String, Object> site : overrideList) {
            Object key = site.get(keyName);
            if (key != null) {
                Map<String, Object> original = map.get(key);
                if (name.equals("sites")) {
                    String siteName = (String) site.get("name");
                    if (StringUtils.isNotBlank(siteName)) {
                        site.put("name", prefix + siteName);
                    }
                }

                if (original != null) {
                    Object ext1 = original.get("ext");
                    if (ext1 instanceof Map extMap1) {
                        Object ext2 = site.get("ext");
                        if (ext2 instanceof Map extMap2) {
                            extMap1.putAll(extMap2);
                            site.put("ext", extMap1);
                        }
                    }

                    original.putAll(site);
                    log.debug("override {}: {}", name, key);
                } else {
                    configList.add(index++, site);
                    log.debug("add {}: {}", name, key);
                }

                if (StringUtils.isNotBlank(spider) && site.get("jar") == null
                        && site.get("type") != null && site.get("type").equals(3)) {
                    String api = (String) site.get("api");
                    if (api != null && !api.startsWith("http")) {
                        site.put("jar", spider);
                        log.debug("replace jar {}", spider);
                    }
                }
            }
        }
    }

    private String generateUid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private int addSite(String token, String subscriptionId, Map<String, Object> config, String configUrl) {
        int id = 0;
        int order = 1000;
        List<Map<String, Object>> sites = (List<Map<String, Object>>) config.get("sites");
        if (sites == null) {
            sites = new ArrayList<>();
            config.put("sites", sites);
        }
        String uid = generateUid();
        String playbackToken = playbackTokenForSubscription(token, subscriptionId);
        // 共享 token → ali_secret(管理员设备,全量凭证);u- 用户 token → u-{username}-{vod_secret}
        //(凭证下载密钥:u-{username} 无熵不能当授权,熵来自随机 vodSecret),
        // spider 调 /cookies/{secret} 时服务端校验密钥后按归属只回本人账号凭证
        String secret = token.startsWith(USER_TOKEN_PREFIX)
                ? token + "-" + userService.vodSecretOf(userService.findByUserVodToken(token))
                : settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElseThrow();
        // 配置里嵌入的 token 一律升级为凭证形态:spider 拿它调 /vod、tokenm 等,
        // 裸 u-{username} 可猜测,凭证明文下发只认带密钥形态
        String embedToken = token.startsWith(USER_TOKEN_PREFIX) ? secret : token;
        // 启用的过滤器循环外取一次:逐插件调 buildPluginFilters 会 N 个插件 N 次同一全表查询
        List<PluginFilter> enabledFilters = null;
        for (SubscriptionSourceService.SubscriptionSourceRef source : subscriptionSourceService.findEnabledSources()) {
            try {
                if (source.builtin()) {
                    if (WEB_HOME_KEY.equals(source.siteKey())) {
                        // WebHome 网页首页站:单形态通吃(webhtv/fish 按 homePage 字段原生渲染,
                        // 字段驱动与 api 名无关;普通端由 spring.jar csp_WebHome spider 弹窗加载);
                        // 启用/顺序/名称来自订阅源管理
                        Map<String, Object> site = buildWebHomeSite(token, source.name(), playbackToken);
                        site.put("order", order);
                        applySiteOverride(WEB_HOME_KEY, site, sites);
                        addSiteOrdered(sites, id++, site);
                        log.debug("add builtin source {}: {}", source.siteKey(), site);
                    } else {
                        Map<String, Object> site = buildSite(embedToken, secret, uid, source.siteKey(), source.name(),
                                playbackToken, configUrl);
                        site.put("order", order);
                        // key transformation for csp_Push (needed before override lookup)
                        if ("csp_Push".equals(source.siteKey())) {
                            site.put("key", "push_agent");
                        }
                        if ("csp_AList".equals(source.siteKey())) {
                            sites.removeIf(item -> "Alist".equals(item.get("key")));
                        } else if ("csp_Push".equals(source.siteKey())) {
                            sites.removeIf(item -> "push_agent".equals(item.get("key")));
                        }
                        // apply user override from config.sites (partial entry added by overrideConfig)
                        String overrideKey = (String) site.get("key");
                        boolean overridden = applySiteOverride(overrideKey, site, sites);
                        // special defaults when no user override
                        applyBuiltinSiteCapabilities(source.siteKey(), overridden, site);
                        addSiteOrdered(sites, id++, site);
                        log.debug("add builtin source {}: {}", source.siteKey(), site);
                    }
                } else if (source.plugin() != null) {
                    Map<String, Object> site;
                    if (PluginService.isWebPagePlugin(source.plugin())) {
                        // 自定义网页源(webhome/pages/*.html):csp_WebHome 形态,非 spider 插件站点
                        site = buildWebPageSite(source.plugin(), token, playbackToken);
                    } else {
                        if (enabledFilters == null) {
                            enabledFilters = pluginFilterRepository.findByEnabledTrueOrderBySortOrderAscIdAsc();
                        }
                        site = buildPluginSite(source.plugin(), embedToken, secret,
                                playbackToken, configUrl, enabledFilters);
                    }
                    site.put("order", order);
                    String overrideKey = (String) site.get("key");
                    applySiteOverride(overrideKey, site, sites);
                    addSiteOrdered(sites, id++, site);
                }
                order += 10;
            } catch (Exception e) {
                log.warn("add source failed: {}", source.id(), e);
            }
        }
        return order;
    }

    /**
     * WebHome 自定义网页首页站点:单形态通吃所有客户端 —— homePage 字段(webhtv/fish 按
     * site.hasHomePage() 字段驱动原生渲染,与 api 名无关,已核 fish_webhtv HomeWebController)
     * + api=csp_WebHome(原版 FongMi/OK影视 无 homePage 概念,由 spring.jar spider 全屏
     * WebView 加载 ext 里的同一 URL,注入最小 fm SDK)。同一 URL 同一 token,页面零改动;
     * 能力探测记忆(WebHomeService)不再参与形态选择 —— 同 token 多设备混用(一台 webhtv
     * 把 token 标成能力端,同 token 的原版端曾因此拿到解析不了的原生形态)无法在配置拉取时
     * 区分客户端,双形态必错一边。ext 为明文 JSON 字符串(spider 端兼容 base64/裸 URL)。
     * 随订阅源管理(可禁用/调序/改名)下发。
     */
    private Map<String, Object> buildWebHomeSite(String token, String name, String playbackToken) {
        String homeToken = token.isBlank() ? "-" : token;
        // 绝对地址:多接口(@)拼接/反代场景下相对路径会解析错;token 供页面调 /media 数据
        // v= 页面版本:WebView 对 homePage URL 有缓存,页面改动必须 bump 强制重载
        String pageUrl = readHostAddress("") + "/webhome/app.html?token=" + homeToken + "&v=23";
        // pt 内嵌页面 URL:页面可直接 fetch /api/playback/changes(同源+请求头),继续观看
        // 不再依赖 spider 桥/SDK 注入 —— 桥全挂也能出数据(桥兜底仍保留,双保险)
        if (StringUtils.isNotBlank(playbackToken)) {
            pageUrl += "&pt=" + playbackToken;
        }
        Map<String, Object> site = buildWebHomeLikeSite(WEB_HOME_KEY, name, pageUrl, token, playbackToken);
        log.debug("add WebHome site: token={}", homeToken);
        return site;
    }

    /**
     * 自定义网页源站点(static/webhome/pages/*.html 自动注册,名称可在订阅源管理改):
     * 与内置影视首页同款 csp_WebHome 单形态;页面地址经 /webhome/** no-cache,无需版本号。
     */
    private Map<String, Object> buildWebPageSite(Plugin plugin, String token, String playbackToken) {
        String pageUrl = readHostAddress("") + PluginService.webPageUrl(plugin);
        if (StringUtils.isNotBlank(playbackToken)) {
            pageUrl += "?pt=" + playbackToken;
        }
        Map<String, Object> site = buildWebHomeLikeSite(
                PluginService.webPageSiteKey(plugin),
                StringUtils.defaultIfBlank(plugin.getName(), "网页"),
                pageUrl, token, playbackToken);
        log.debug("add web page site: {} -> {}", site.get("key"), pageUrl);
        return site;
    }

    /** csp_WebHome 站点公共字段(内置影视首页与自定义网页源共用)。 */
    private Map<String, Object> buildWebHomeLikeSite(String key, String name, String pageUrl,
                                                     String token, String playbackToken) {
        Map<String, Object> site = new HashMap<>();
        site.put("key", key);
        site.put("name", StringUtils.defaultIfBlank(name, "影视首页"));
        site.put("type", 3);
        site.put("api", "csp_WebHome");
        site.put("homePage", pageUrl);
        site.put("searchable", 0);
        site.put("quickSearch", 0);
        site.put("filterable", 0);
        site.put("changeable", 0);
        // 显式 jar(与其他内置源一致):防宿主不回落全局 spider 或全局位被覆盖
        site.put("jar", spiderJarUrl());
        Map<String, Object> ext = new HashMap<>();
        ext.put("url", pageUrl);
        // vod token(与页面 URL 同源同值):spider 桥经 /check-links/{token} 做网页盘检、
        // /pan-search/{token} 做网页盘搜后端 —— 空白(裸订阅)不下发,两端能力随之关闭
        ext.put("token", StringUtils.defaultString(token));
        // 盘搜后端能力开关:服务端已配 pansou 上游才开(否则 /pan-search 是死基址,
        // 不拦公开站流量也不注入基址,页面继续用自己的内置地址)
        ext.put("panSearch", StringUtils.isNotBlank(appProperties.getPanSouUrl()));
        // 播放同步专用令牌(订阅 token 过不了 /api/playback 的 X-PlaySync-Token 鉴权):
        // spider fm.history 桥的兜底数据源 —— 服务端播放记录(跨设备继续观看)
        ext.put("pt", StringUtils.defaultString(playbackToken));
        try {
            // base64(JSON),与 csp_Media 等其它源一致(spider 端 parseExt 先试 base64,兼容明文)
            site.put("ext", Base64.getEncoder().encodeToString(
                    objectMapper.writeValueAsString(ext).replaceAll("\\s", "").getBytes()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("encode WebHome ext failed", e);
        }
        return site;
    }

    static void applyBuiltinSiteCapabilities(String key, boolean overridden, Map<String, Object> site) {
        if (("csp_TgDouBan".equals(key) || "csp_Push".equals(key)) && !overridden) {
            site.put("searchable", 0);
            site.put("quickSearch", 0);
        }
        if ("csp_PianDan".equals(key)) {
            site.put("indexs", 1);
            site.put("searchable", 0);
            site.put("quickSearch", 0);
            site.put("filterable", 1);
        }
    }

    /**
     * Find a partial site entry in config.sites (added by overrideConfig for builtin/plugin keys)
     * and merge its override fields into the fully-built site, then remove the partial entry.
     *
     * @return true if an override was found and applied
     */
    private boolean applySiteOverride(String key, Map<String, Object> site, List<Map<String, Object>> sites) {
        Iterator<Map<String, Object>> it = sites.iterator();
        while (it.hasNext()) {
            Map<String, Object> existing = it.next();
            if (key.equals(existing.get("key"))) {
                // merge ext maps if both are maps
                Object ext1 = site.get("ext");
                Object ext2 = existing.get("ext");
                if (ext1 instanceof Map extMap1 && ext2 instanceof Map extMap2) {
                    extMap1.putAll(extMap2);
                    existing.put("ext", extMap1);
                }
                site.putAll(existing);
                it.remove();
                log.debug("apply site override for builtin/plugin: {}", key);
                return true;
            }
        }
        return false;
    }

    /**
     * 按生成序插入站点(生成区末尾、全局配置站点之前)。索引必须钳制到列表末尾:
     * applySiteOverride 同 key 去重与 csp_AList/csp_Push 去重都会收缩列表而 id 不回退,
     * 一旦 id 越界抛 IndexOutOfBoundsException 且失败后 id 不再增长——断裂点之后的
     * 所有源被逐个静默丢弃(文件型插件与仓库插件撞 externalId 时整段插件区失踪)。
     */
    private static void addSiteOrdered(List<Map<String, Object>> sites, int index, Map<String, Object> site) {
        sites.add(Math.min(index, sites.size()), site);
    }

    public Map<String, Boolean> getCapabilities() {
        Map<String, Boolean> map = new HashMap<>();
        map.put("emby", embyRepository.count() > 0);
        map.put("jellyfin", jellyfinRepository.count() > 0);
        map.put("feiniu", feiniuRepository.count() > 0);
        map.put("pansou", StringUtils.isNotBlank(appProperties.getPanSouUrl()));
        map.put("telegram_channel", StringUtils.isNotBlank(appProperties.getTgSearch()));
        map.put("bilibili", StringUtils.isNotBlank(settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse("")));
        Site site = siteRepository.findById(1).orElse(null);
        map.put("xiaoya", site != null);
        return map;
    }

    private Map<String, Object> readLocalProxyConfig() {
        Map<String, Map<String, Object>> config = appProperties.getLocalProxyConfig();
        if (config == null || config.isEmpty()) {
            return new HashMap<>(AppProperties.defaultLocalProxyConfig());
        }
        return new HashMap<>(AppProperties.copyLocalProxyConfig(config));
    }

    private boolean isNativePythonPluginRunMode() {
        return settingRepository.findById(PLUGIN_RUN_MODE)
                .map(Setting::getValue)
                .map(StringUtils::trimToEmpty)
                .map(PLUGIN_RUN_MODE_PYTHON::equalsIgnoreCase)
                .orElse(false);
    }

    /** 用户名订阅归属该用户；普通共享订阅归属管理员。syncScope 按订阅分区模式算定。 */
    private String playbackTokenForSubscription(String subscriptionToken, String subscriptionId) {
        if (!appProperties.isPlaybackSyncEnabled()) {
            log.debug("playback sync subscription disabled");
            return "";
        }
        var user = StringUtils.isBlank(subscriptionToken) ? null : userService.findUserByCredentialToken(subscriptionToken);
        if (user == null) {
            user = StringUtils.isBlank(subscriptionToken) ? null : userService.findByUserVodToken(subscriptionToken);
        }
        if (user == null) {
            user = userService.list().stream()
                    .filter(candidate -> candidate.getRole() == Role.ADMIN)
                    .min(Comparator.comparingInt(candidate -> candidate.getId() == null ? Integer.MAX_VALUE : candidate.getId()))
                    .orElse(null);
        }
        if (user == null || user.getId() == null) {
            return "";
        }
        String syncScope = computeSyncScope(subscriptionToken, subscriptionId);
        String playbackToken = playbackTokenForUid(user.getId(), syncScope);
        log.debug("playback sync subscription: ownerUid={}, syncScope={}, tokenConfigured={}",
                user.getId(), syncScope, StringUtils.isNotBlank(playbackToken));
        return playbackToken;
    }

    /**
     * 按 playback_sync_scope 模式算订阅分区。vod token 机制关闭(token 空/"-")或 uid 模式 → null(uid 级,
     * 所有订阅互通);token 模式 → vod token;subscription 模式 → vod token/id。
     */
    private String computeSyncScope(String subscriptionToken, String subscriptionId) {
        if (subscriptionToken == null || subscriptionToken.isBlank() || "-".equals(subscriptionToken)) {
            return null;
        }
        String mode = appProperties.getPlaybackSyncScope();
        return switch (mode) {
            case "subscription" -> subscriptionId != null && !subscriptionId.isBlank()
                    ? subscriptionToken + "/" + subscriptionId
                    : subscriptionToken;
            case "uid" -> null;
            default -> subscriptionToken;
        };
    }

    /** 该用户(uid)在指定分区的播放同步令牌；首次生成订阅时按 (uid, syncScope) 创建，后续复用。 */
    private synchronized String playbackTokenForUid(Integer uid, String syncScope) {
        if (uid == null) {
            return "";
        }
        PlaybackToken existing = syncScope == null
                ? playbackTokenRepository.findByUidAndSyncScopeIsNull(uid).stream().findFirst().orElse(null)
                : playbackTokenRepository.findByUidAndSyncScope(uid, syncScope).orElse(null);
        if (existing != null) {
            return existing.getToken();
        }
        PlaybackToken created = new PlaybackToken();
        created.setUid(uid);
        created.setSyncScope(syncScope);
        created.setName(SYSTEM_PLAYBACK_TOKEN_NAME);
        created.setToken(UUID.randomUUID().toString().replace("-", ""));
        long now = System.currentTimeMillis();
        created.setCreatedTime(now);
        created.setLastUsedAt(now);
        playbackTokenRepository.save(created);
        log.info("created system playback sync token for uid={}, syncScope={}", uid, syncScope);
        return created.getToken();
    }

    private Map<String, Object> buildSite(String token, String secret, String uid, String key, String name,
                                          String playbackToken, String configUrl) throws IOException {
        String url = readHostAddress("");
        Map<String, Object> site = new HashMap<>();
        site.put("key", key);
        site.put("api", key);
        site.put("name", name);
        site.put("type", 3);
        Map<String, Object> map = new HashMap<>();
        map.put("api", url);
        map.put("token", token.isBlank() ? "-" : token);
        map.put("secret", secret);
        map.put("uid", uid);
        map.put("playbackToken", playbackToken);
        map.put("playbackConfigUrl", configUrl);
        map.put("local_proxy_config", readLocalProxyConfig());
        String ext = objectMapper.writeValueAsString(map).replaceAll("\\s", "");
        ext = Base64.getEncoder().encodeToString(ext.getBytes());
        site.put("ext", ext);
        String jar = url + "/spring.jar?v=" + SPIDER_JAR_VERSION;
        site.put("jar", jar);
        site.put("changeable", 0);
        site.put("searchable", 1);
        site.put("quickSearch", 1);
        site.put("filterable", 1);
        if ("csp_BiliBili".equals(key)) {
            Map<String, Object> style = new HashMap<>();
            style.put("type", "rect");
            style.put("ratio", 1.597);
            site.put("style", style);
        } else if ("csp_YouTube".equals(key)) {
            Map<String, Object> style = new HashMap<>();
            style.put("type", "rect");
            style.put("ratio", 1.78);
            site.put("style", style);
        }
        return site;
    }

    static String selectPluginApi(Plugin plugin, boolean nativePython, String baseUrl) {
        if (PluginService.isPythonPluginUrl(plugin.getUrl())) {
            return "csp_PyProxy";
        }
        return nativePython ? atvpUrl(baseUrl) : "csp_PyProxy";
    }

    private static String atvpUrl(String baseUrl) {
        return baseUrl + "/Atvp.py?v=" + ATVP_RUNTIME_REVISION;
    }

    static String preheatManifestUrl(String baseUrl, String token) {
        return baseUrl + "/plugin-preheat/" + token;
    }

    /**
     * 插件预热清单:全部启用插件的密文地址(带版本参数),常用插件排前。
     * 客户端(spring.jar 与 Atvp.py)冷启动后台按清单预下载密文到本地缓存,
     * 首次切换站点与全局搜索时免逐个网络下载。必须先经 checkToken 建立请求上下文,
     * 与 ext 里的 source 地址保持同一 contentToken、同一拼法,客户端缓存才能命中。
     */
    public Map<String, Object> buildPreheatManifest() {
        String baseUrl = readHostAddress("");
        String contentToken = getCurrentOrFirstToken();
        List<Plugin> plugins = new ArrayList<>(pluginRepository.findByEnabledTrueOrderBySortOrderAscIdAsc());

        Map<String, Long> usage = new HashMap<>();
        for (SourceKeyUsageCount count : historyRepository.countBySourceKey("spider_plugin")) {
            if (count.getSourceKey() != null) {
                usage.put(count.getSourceKey(), count.getTotal());
            }
        }
        plugins.sort(Comparator
                .comparingLong((Plugin plugin) -> usage.getOrDefault(pluginSiteKey(plugin), 0L)).reversed()
                .thenComparing(Plugin::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Plugin::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        List<Map<String, Object>> items = new ArrayList<>();
        for (Plugin plugin : plugins) {
            Map<String, Object> item = new HashMap<>();
            item.put("url", pluginContentUrl(baseUrl, contentToken, plugin));
            item.put("key", pluginSiteKey(plugin));
            item.put("name", plugin.getName());
            items.add(item);
        }
        Map<String, Object> manifest = new HashMap<>();
        manifest.put("plugins", items);
        log.info("built plugin preheat manifest: {} plugins, top={}", items.size(),
                items.isEmpty() ? "-" : items.get(0).get("key"));
        return manifest;
    }

    /**
     * 插件密文内容地址。version 参数让地址兼作客户端预下载缓存的 key:
     * 插件更新后版本变化,订阅配置刷新即换地址,旧缓存自然失效。
     */
    static String pluginContentUrl(String baseUrl, String token, Plugin plugin) {
        boolean rawPython = PluginService.isPythonPluginUrl(plugin.getUrl());
        String extension = rawPython ? ".py" : ".txt";
        String url = baseUrl + "/plugins/" + token + "/" + plugin.getId() + extension;
        if (plugin.getVersion() != null) {
            url += "?v=" + plugin.getVersion();
        }
        return url;
    }

    public static Map<String, Object> buildPluginExtPayload(Plugin plugin,
                                                     String baseUrl,
                                                     String contentToken,
                                                     String token,
                                                     String secret,
                                                     boolean nativePython,
                                                     Map<String, Object> localProxyConfig) {
        Map<String, Object> map = new HashMap<>();
        map.put("api", baseUrl);
        String contentUrl = pluginContentUrl(baseUrl, contentToken, plugin);
        if (PluginService.isPythonPluginUrl(plugin.getUrl())) {
            map.put("loader", atvpUrl(baseUrl));
            map.put("source", contentUrl);
            map.put("raw", true);
        } else {
            map.put("source", contentUrl);
            if (!nativePython) {
                map.put("loader", atvpUrl(baseUrl));
            }
        }
        map.put("preheatUrl", preheatManifestUrl(baseUrl, contentToken));
        map.put("token", token.isBlank() ? "-" : token);
        map.put("secret", secret);
        map.put("playbackSourceKind", "spider_plugin");
        map.put("playbackSourceKey", pluginSiteKey(plugin));
        map.put("playbackSourceName", plugin.getName());
        // 代理配置对所有运行模式下发:Java 转发由 PyProxy 读它调 VideoStreamProxy;
        // Python 原生由 Atvp.py 读它,向后端声明 client-proxy 取直链,再经本地 /player 接口改写为分片代理地址。
        map.put("local_proxy_config", localProxyConfig);
        if (StringUtils.isNotBlank(plugin.getExtend())) {
            map.put("data", plugin.getExtend());
        }
        return map;
    }

    private Map<String, Object> buildPluginSite(Plugin plugin, String token, String secret,
                                                String playbackToken, String configUrl,
                                                List<PluginFilter> enabledFilters) throws JsonProcessingException {
        Map<String, Object> site = new HashMap<>();
        site.put("filterable", 1);
        site.put("quickSearch", 1);
        site.put("name", plugin.getName());
        site.put("changeable", 0);
        String url = readHostAddress("");
        boolean nativePython = isNativePythonPluginRunMode();
        site.put("api", selectPluginApi(plugin, nativePython, url));
        site.put("type", 3);
        site.put("key", pluginSiteKey(plugin));
        site.put("searchable", 1);
        String jar = url + "/spring.jar?v=" + SPIDER_JAR_VERSION;
        site.put("jar", jar);

        if ("8cdcaa4255534ca19aaa18948ea9c3524c1d".equals(plugin.getExternalId())) {
            site.put("indexs", 1);
        }

        Map<String, Object> map = buildPluginExtPayload(
                plugin,
                url,
                getCurrentOrFirstToken(),
                token,
                secret,
                nativePython,
                readLocalProxyConfig()
        );
        map.put("playbackToken", playbackToken);
        map.put("playbackConfigUrl", configUrl);
        // 每个插件站点只下发与自己作用域匹配的过滤器
        List<Map<String, Object>> filters = buildPluginFilters(plugin, enabledFilters);
        if (!filters.isEmpty()) {
            map.put("filters", filters);
        }
        String ext = objectMapper.writeValueAsString(map);
        ext = Base64.getEncoder().encodeToString(ext.getBytes());
        site.put("ext", ext);
        return site;
    }

    private List<Map<String, Object>> buildPluginFilters(Plugin plugin, List<PluginFilter> enabledFilters) {
        List<Map<String, Object>> filters = new ArrayList<>();
        String token = getCurrentOrFirstToken();
        String address = readHostAddress("");
        for (PluginFilter filter : enabledFilters) {
            if (!isPluginFilterInScope(filter, plugin)) {
                continue;
            }
            List<String> stages = parsePluginFilterStages(filter.getStages());
            if (stages.isEmpty()) {
                continue;
            }
            Map<String, Object> map = new HashMap<>();
            map.put("name", filter.getName());
            map.put("source", address + "/plugin-filters/" + token + "/" + filter.getId() + ".py?v=" + getPluginFilterRevision(filter));
            map.put("stages", stages);
            map.put("error_strategy", StringUtils.defaultIfBlank(filter.getErrorStrategy(), "skip"));
            if (StringUtils.isNotBlank(filter.getExtend())) {
                map.put("data", filter.getExtend());
            }
            filters.add(map);
        }
        return filters;
    }

    private boolean isPluginFilterInScope(PluginFilter filter, Plugin plugin) {
        String scope = StringUtils.defaultIfBlank(filter.getPluginScope(), "all");
        if ("all".equals(scope)) {
            return true;
        }
        // 过滤器按插件 ID 生效，避免插件改名后作用范围失效
        Set<String> pluginIds = parsePluginFilterPluginIds(filter.getPluginIds());
        String pluginId = plugin.getId() == null ? "" : plugin.getId().toString();
        boolean selected = pluginIds.contains(pluginId);
        if ("include".equals(scope)) {
            return selected;
        }
        if ("exclude".equals(scope)) {
            return !selected;
        }
        return true;
    }

    private Set<String> parsePluginFilterPluginIds(String pluginIds) {
        if (StringUtils.isBlank(pluginIds)) {
            return Set.of();
        }
        return Arrays.stream(pluginIds.split(","))
                .map(StringUtils::trimToEmpty)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
    }

    private String getPluginFilterRevision(PluginFilter filter) {
        if (filter.getLastCheckedAt() != null) {
            return String.valueOf(filter.getLastCheckedAt().toInstant().toEpochMilli());
        }
        if (filter.getVersion() != null) {
            return String.valueOf(filter.getVersion());
        }
        return String.valueOf(filter.getId());
    }

    private List<String> parsePluginFilterStages(String stages) {
        if (StringUtils.isBlank(stages)) {
            return List.of();
        }
        List<String> list = Arrays.stream(stages.split(","))
                .map(StringUtils::trimToEmpty)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        return list;
    }

    /**
     * 订阅上游拉取的出站代理:全局 Setting {@code subscription_proxy}
     * ({@code http://host:port} / {@code socks5://host:port},留空直连)。
     * 与「GitHub 代理配置」(加速站 URL 前缀替换,仅作用于插件/包下载)互补 —— 订阅上游
     * (饭太硬/GitHub 托管配置等)此前始终直连,GitHub 加速从不覆盖此链路;墙内部署拉不动时须真代理。
     * JVM 不读 HTTP_PROXY 环境变量,须显式挂 {@code java.net.Proxy};保存后下一请求即生效,免重启。
     * 非法代理值经 {@link MetadataHttp#parseProxy} 抛 IllegalArgumentException,由 loadConfigJson
     * 记日志可见,不静默回落直连(同 TelegramHttp 原则)。
     */
    private OkHttpClient subscriptionOkHttpClient() {
        String proxy;
        try {
            proxy = settingRepository.findById(SUBSCRIPTION_PROXY_KEY)
                    .map(Setting::getValue)
                    .map(StringUtils::trimToNull)
                    .orElse(null);
        } catch (Exception e) {
            log.warn("read subscription proxy setting failed: {}", e.getMessage());
            proxy = subscriptionProxySnapshot;
        }
        if (!Objects.equals(proxy, subscriptionProxySnapshot)) {
            synchronized (subscriptionProxyClients) {
                if (!Objects.equals(proxy, subscriptionProxySnapshot)) {
                    log.info("subscription outbound proxy changed: {}", proxy == null ? "direct" : proxy);
                    subscriptionProxyClients.clear();
                    subscriptionProxySnapshot = proxy;
                }
            }
        }
        if (proxy == null) {
            return okHttpClient;
        }
        return subscriptionProxyClients.computeIfAbsent(proxy,
                key -> okHttpClient.newBuilder().proxy(MetadataHttp.parseProxy(key)).build());
    }

    private String loadConfigJson(String url) {
        if (url == null || url.isEmpty()) {
            return loadLocalConfigJson("my.json");
        } else if (!url.startsWith("http")) {
            return loadLocalConfigJson(url);
        }

        try {
            log.info("load json from {}", url);
            Request request = new Request.Builder()
                    .url(url)
                    .addHeader("Accept", Constants.ACCEPT)
                    .addHeader("Accept-Language", "en-US,en;q=0.9,zh-CN;q=0.8,zh;q=0.7,ja;q=0.6,zh-TW;q=0.5")
                    .addHeader("User-Agent", Constants.OK_USER_AGENT)
                    .build();

            Call call = subscriptionOkHttpClient().newCall(request);
            Response response = call.execute();
            String html = response.body().string();
            response.close();

            return html;
        } catch (Exception e) {
            log.warn("load config json failed", e);
            return null;
        }
    }

    private String loadLocalConfigJson(String name) {
        try {
            Path file;
            String folder;
            if (name.startsWith("/")) {
                file = Utils.getWebPath(name);
                folder = getFolder(name);
            } else {
                file = Utils.getWebPath("tvbox", name);
                folder = "/tvbox/" + getFolder(name);
            }
            // 安全:规范化后必须仍位于 web 根(/www)之下,杜绝 ../ 或绝对路径穿越读取任意文件(如 /etc/passwd、/opt/alist/data/config.json)
            Path webRoot = Utils.getWebPath().toAbsolutePath().normalize();
            Path resolved = file.toAbsolutePath().normalize();
            if (!resolved.startsWith(webRoot)) {
                log.warn("rejected config path outside web root: {}", name);
                return null;
            }
            file = resolved;
            if (Files.exists(file)) {
                log.info("load json from {}", file);
                String json = Files.readString(file);
                String address = readHostAddress();
                // String token = getCurrentOrFirstToken();
                json = appendMd5sum(name, json);
                // 用当前请求 token(订阅 token、USER 用户名、或无 token 的 "")原样注入;仅 currentToken==null(未走 checkToken 的可信内部/管理端,如 getCatalog)才回退全局首个订阅 token。
                // 关键:/sub/{id} 等用户路径会经 checkToken 把 currentToken 设为 "",不算"内部",不注入全局 —— 避免无 token 客户端拿到全局订阅 token 再访问 tokenm/zx/tvfan
                // 例外:亲友共享模式(anonymousAccess)下用户显式接受该泄漏面,匿名请求也注入首个 token,老订阅地址零改动
                String currentReqToken = currentToken.get();
                String subToken = currentReqToken != null ? currentReqToken : getFirstSubscriptionToken();
                if (StringUtils.isBlank(subToken) && anonymousAccess) {
                    subToken = getFirstSubscriptionToken();
                }
                // u- 用户 token 升级为凭证形态再入 URL:tokenm 只认带密钥形态(裸 u- 无熵),
                // zx/tvfan 目前本就只收共享 token,嵌入哪种都会 400,不影响
                subToken = userService.toCredentialToken(subToken);
                // 凭证接口 URL 注入按矩阵行控制(#1084):行关(或总开关关)则保留原相对占位符,
                // 插件取不到配置入口;行开时端点本身还会按行逐盘过滤凭证字段
                if (appProperties.allowPlugin("pg")) {
                    json = json.replace("./lib/tokenm.json", address + "/pg/lib/tokenm" + (StringUtils.isBlank(subToken) ? "" : "?token=" + subToken));
                }
                if (appProperties.allowPlugin("zx")) {
                    json = json.replace("./peizhi.json", address + "/zx/config" + (StringUtils.isBlank(subToken) ? "" : "?token=" + subToken));
                    json = json.replace("./json/peizhi.json", address + "/zx/config" + (StringUtils.isBlank(subToken) ? "" : "?token=" + subToken));
                }
                if (appProperties.allowPlugin("fty")) {
                    json = json.replace("tvfan/Cloud-drive.txt", address + "/tvfan/config" + (StringUtils.isBlank(subToken) ? "" : "?token=" + subToken));
                }
                json = json.replace("./", address + folder);
                //json = json.replace(address + folder + "lib/tokenm.json", "./lib/tokenm.json");
                json = json.replace("DOCKER_ADDRESS", address);
                json = json.replace("ATV_ADDRESS", address);
                return json;
            }
        } catch (IOException e) {
            log.warn("", e);
            return null;
        }
        return null;
    }

    private static String appendMd5sum(String name, String json) {
        if ("/pg/jsm.json".equals(name)) {
            try {
                String md5 = Files.readString(Utils.getWebPath("pg", "pg.jar.md5")).trim();
                log.debug("pg.jar.md5: {}", md5);
                json = json.replace("./pg.jar", "./pg.jar;md5;" + md5);
            } catch (Exception e) {
                log.warn("read md5 file failed", e);
            }
        }
        return json;
    }

    private String getFolder(String path) {
        int index = path.lastIndexOf("/");
        if (index > 0) {
            return path.substring(0, index + 1);
        }
        return "";
    }

    public String readHostAddress() {
        return readHostAddress("");
    }

    public String readHostAddress(String path) {
        UriComponents uriComponents = ServletUriComponentsBuilder.fromCurrentRequest()
                .scheme(Utils.publicScheme(appProperties.isEnableHttps())) // 反代 TLS 终结采信 X-Forwarded-Proto(#1073)
                .replacePath(path)
                .replaceQuery(null)
                .build();
        return uriComponents.toUriString();
    }

    /** 订阅里 spring.jar 的引用地址(带内容版本参数)。 */
    public String spiderJarUrl() {
        return readHostAddress("/spring.jar") + "?v=" + SPIDER_JAR_VERSION;
    }

    private String readAListAddress() {
        Site site = siteRepository.findById(1).orElseThrow();
        if (site.getUrl().startsWith("http://localhost")) {
            return ServletUriComponentsBuilder.fromCurrentRequest()
                    .port(aListLocalService.getExternalPort())
                    .replacePath("")
                    .replaceQuery(null)
                    .build()
                    .toUriString();
        } else {
            return site.getUrl();
        }
    }

    public Map<String, Object> convertResult(String json, String configKey) {
        Map<String, Object> map = new HashMap<>();
        map.put("sites", new ArrayList<>());
        map.put("rules", new ArrayList<>());
        if (json == null || json.isEmpty()) {
            return map;
        }

        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            // ignore
        }

        try {
            String content = json.replace("\r", " ").replace("\n", " ");
            Pattern pattern = Pattern.compile("[A-Za-z0]{8}\\*\\*");
            Matcher matcher = pattern.matcher(content);
            if (matcher.find()) {
                content = content.substring(content.indexOf(matcher.group()) + 10);
                content = content.replace(" ", "");
                content = new String(Base64.getDecoder().decode(content));
            }

            if (content.startsWith("2423")) {
                String data = content.substring(content.indexOf("2324") + 4, content.length() - 26);
                content = new String(toBytes(content)).toLowerCase();
                String key = rightPadding(content.substring(content.indexOf("$#") + 2, content.indexOf("#$")), "0", 16);
                String iv = rightPadding(content.substring(content.length() - 13), "0", 16);
                json = CBC(data, key, iv);
            } else if (configKey != null) {
                try {
                    return objectMapper.readValue(json, Map.class);
                } catch (Exception e) {
                    // ignore
                }
                json = ECB(content, configKey);
            } else {
                json = ConfigPayloadExtractor.extract(content);
            }

            int index = json.indexOf('{');
            if (index > 0) {
                json = json.substring(index);
            }

            json = Pattern.compile("^\\s*#.*\r?\n?", Pattern.MULTILINE).matcher(json).replaceAll("");
            json = Pattern.compile("^\\s*//.*\r?\n?", Pattern.MULTILINE).matcher(json).replaceAll("");
            json = json.replace("\r", " ").replace("\n", " ");
            json = json.replace("{Cloud-drive", "{\"Cloud-drive");
            if (json.contains("tvfan/Cloud-drive.txt")) {
                // fty 行关(或总开关关)不注入凭证配置入口,占位符原样保留(#1084)
                if (appProperties.allowPlugin("fty")) {
                    String address = readHostAddress();
                    // 同 loadLocalConfigJson:用户请求(含空 token "")原样注入,仅 currentToken==null 的可信内部场景回退全局首个;
                    // 亲友共享模式下匿名请求同样回退首个 token
                    String currentReqToken = currentToken.get();
                    String subToken = currentReqToken != null ? currentReqToken : getFirstSubscriptionToken();
                    if (StringUtils.isBlank(subToken) && anonymousAccess) {
                        subToken = getFirstSubscriptionToken();
                    }
                    json = json.replace("tvfan/Cloud-drive.txt", address + "/tvfan/config" + (StringUtils.isBlank(subToken) ? "" : "?token=" + subToken));
                }
            }

            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            log.warn("load json failed", e);
            return map;
        }
    }

    public static String rightPadding(String key, String replace, int Length) {
        String strReturn;
        int curLength = key.trim().length();
        if (curLength > Length) {
            strReturn = key.trim().substring(0, Length);
        } else if (curLength == Length) {
            strReturn = key.trim();
        } else {
            strReturn = key.trim() + String.valueOf(replace).repeat((Length - curLength));
        }
        return strReturn;
    }

    public static String ECB(String data, String key) {
        try {
            key = rightPadding(key, "0", 16);
            byte[] data2 = toBytes(data);
            SecretKeySpec keySpec = new SecretKeySpec(key.getBytes(), "AES");
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            return new String(cipher.doFinal(data2));
        } catch (Exception e) {
            log.warn("", e);
        }
        return null;
    }

    public static String CBC(String data, String key, String iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            SecretKeySpec keySpec = new SecretKeySpec(key.getBytes(), "AES");
            AlgorithmParameterSpec paramSpec = new IvParameterSpec(iv.getBytes());
            cipher.init(Cipher.DECRYPT_MODE, keySpec, paramSpec);
            return new String(cipher.doFinal(toBytes(data)));
        } catch (Exception e) {
            log.warn("", e);
        }
        return null;
    }

    private static byte[] toBytes(String src) {
        int l = src.length() / 2;
        byte[] ret = new byte[l];
        for (int i = 0; i < l; i++) {
            ret[i] = Integer.valueOf(src.substring(i * 2, i * 2 + 2), 16).byteValue();
        }
        return ret;
    }

    public String repository(String token, String id) {
        try {
            String baseUrl = readHostAddress("/sub" + (StringUtils.isNotBlank(token) ? "/" + token : "") + "/");
            if ("0".equals(id)) {
                return getRepo(baseUrl);
            }

            Path path = Utils.getWebPath("tvbox", "repo", id + ".json");
            if (Files.exists(path)) {
                String json = Files.readString(path);
                if (StringUtils.isBlank(json)) {
                    return getRepo(baseUrl);
                }
                json = json.replace("DOCKER_ADDRESS/tvbox/my.json", baseUrl + id);
                json = json.replace("ATV_ADDRESS", readHostAddress());
                json = json.replace("TOKEN", StringUtils.isBlank(token) ? "-" : token);
                return json;
            }

            path = Utils.getWebPath("tvbox", "juhe.jso");
            if (Files.exists(path)) {
                String json = Files.readString(path);
                json = json.replace("DOCKER_ADDRESS/tvbox/my.json", baseUrl + id);
                return json;
            }
        } catch (IOException e) {
            log.warn("", e);
            return null;
        }
        return null;
    }

    private String getRepo(String baseUrl) throws JsonProcessingException {
        List<Map<String, String>> urls = new ArrayList<>();
        for (var sub : subscriptionRepository.findAll()) {
            urls.add(Map.of("name", sub.getName(), "url", baseUrl + sub.getSid()));
        }
        Map<String, Object> map = Map.of("urls", urls);
        return objectMapper.writeValueAsString(map);
    }

    public Map<String, Object> getCatalog(String sid) {
        Subscription sub = subscriptionRepository.findBySid(sid).orElseThrow(NotFoundException::new);
        String apiUrl = sub.getUrl() == null ? "" : sub.getUrl();
        Map<String, Object> config = new HashMap<>();
        // 与 subscription() 保持一致:apiUrl 为空时也要处理空串(加载默认 my.json 的上游站点)
        for (String url : apiUrl.split(",")) {
            String[] parts = url.split("@", 2);
            String prefix = "";
            if (parts.length == 2) {
                prefix = parts[0].trim() + "@";
                url = parts[1].trim();
            }
            overrideConfig(config, fixUrl(url.trim()), prefix, getConfigData(url.trim()));
        }
        return buildCatalog(config, subscriptionSourceService.findEnabledSources());
    }

    static Map<String, Object> buildCatalog(Map<String, Object> config, List<SubscriptionSourceService.SubscriptionSourceRef> sources) {
        Set<String> builtinPluginKeys = new HashSet<>();
        List<Map<String, Object>> sourceSites = new ArrayList<>();
        for (SubscriptionSourceService.SubscriptionSourceRef source : sources) {
            String key;
            String origin;
            if (source.builtin()) {
                key = "csp_Push".equals(source.siteKey()) ? "push_agent" : source.siteKey();
                origin = "builtin";
            } else if (source.plugin() != null) {
                key = pluginSiteKey(source.plugin());
                origin = "plugin";
            } else {
                continue;
            }
            if (key == null) {
                continue;
            }
            builtinPluginKeys.add(key);
            // atv_home(影视首页)单形态通吃后即常规站点条目,随目录返回 —— 白名单模式必须可选,
            // 否则影视首页被订阅级白名单过滤(该订阅看不到首页);key 参与去重,上游手写条目不以 upstream 形态重复
            Map<String, Object> item = new HashMap<>();
            item.put("key", key);
            item.put("name", source.name() == null ? key : source.name());
            item.put("origin", origin);
            sourceSites.add(item);
        }

        List<Map<String, Object>> upstream = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Object sitesObj = config.get("sites");
        if (sitesObj instanceof List<?> list) {
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> s) || s.get("key") == null) {
                    continue;
                }
                String key = String.valueOf(s.get("key"));
                if (builtinPluginKeys.contains(key) || !seen.add(key)) {
                    continue;
                }
                Map<String, Object> item = new HashMap<>();
                item.put("key", key);
                item.put("name", s.get("name") == null ? key : s.get("name"));
                item.put("origin", "upstream");
                upstream.add(item);
            }
        }

        List<Map<String, Object>> parses = new ArrayList<>();
        Object parsesObj = config.get("parses");
        if (parsesObj instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> p && p.get("name") != null) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("name", String.valueOf(p.get("name")));
                    parses.add(item);
                }
            }
        }

        List<Map<String, Object>> allSites = new ArrayList<>();
        allSites.addAll(sourceSites);
        allSites.addAll(upstream);
        Map<String, Object> result = new HashMap<>();
        result.put("sites", allSites);
        result.put("parses", parses);
        return result;
    }

    /** 插件显示名允许重命名；订阅站点 key 必须使用跨设备稳定的 manifest id。 */
    static String pluginSiteKey(Plugin plugin) {
        // 自定义网页源:站点目录 key 与下发的 csp_WebHome 站点 key 保持一致(配置编辑器归类为受管源)
        if (PluginService.isWebPagePlugin(plugin)) {
            return PluginService.webPageSiteKey(plugin);
        }
        if (StringUtils.isNotBlank(plugin.getExternalId())) {
            return plugin.getExternalId();
        }
        return "plugin-" + plugin.getId();
    }

    public Map<String, Object> getGlobalConfig() {
        return settingRepository.findById(Constants.GLOBAL_SUBSCRIPTION_OVERRIDE)
                .map(Setting::getValue)
                .map(json -> {
                    try {
                        return objectMapper.readValue(json, Map.class);
                    } catch (Exception e) {
                        log.warn("Failed to parse global config", e);
                        return new HashMap<String, Object>();
                    }
                })
                .orElse(new HashMap<>());
    }

    public void updateGlobalConfig(Map<String, Object> config) {
        try {
            String json = objectMapper.writeValueAsString(config);
            settingRepository.save(new Setting(Constants.GLOBAL_SUBSCRIPTION_OVERRIDE, json));
        } catch (Exception e) {
            log.warn("Failed to save global config", e);
            throw new BadRequestException("Invalid config format");
        }
    }

    private void applyGlobalConfig(Map<String, Object> config) {
        String json = settingRepository.findById(Constants.GLOBAL_SUBSCRIPTION_OVERRIDE)
                .map(Setting::getValue)
                .orElse("");
        if (StringUtils.isNotBlank(json)) {
            overrideConfig(config, json);
        }
    }
}
