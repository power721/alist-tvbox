package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.domain.DriveId;
import cn.har01d.alist_tvbox.domain.DriverType;
import cn.har01d.alist_tvbox.dto.ClientSyncRule;
import cn.har01d.alist_tvbox.dto.OpenApiDto;
import cn.har01d.alist_tvbox.dto.ParseRequest;
import cn.har01d.alist_tvbox.dto.ShareLink;
import cn.har01d.alist_tvbox.dto.SharesDto;
import cn.har01d.alist_tvbox.dto.StorageReloadProgress;
import cn.har01d.alist_tvbox.entity.AListAlias;
import cn.har01d.alist_tvbox.entity.AListAliasRepository;
import cn.har01d.alist_tvbox.entity.Account;
import cn.har01d.alist_tvbox.entity.AccountRepository;
import cn.har01d.alist_tvbox.entity.DriverAccount;
import cn.har01d.alist_tvbox.entity.DriverAccountRepository;
import cn.har01d.alist_tvbox.entity.MetaRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.entity.Share;
import cn.har01d.alist_tvbox.entity.ShareRepository;
import cn.har01d.alist_tvbox.entity.Site;
import cn.har01d.alist_tvbox.entity.SiteRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.model.FsResponse;
import cn.har01d.alist_tvbox.model.LoginRequest;
import cn.har01d.alist_tvbox.model.LoginResponse;
import cn.har01d.alist_tvbox.model.Response;
import cn.har01d.alist_tvbox.storage.AList;
import cn.har01d.alist_tvbox.storage.Alias;
import cn.har01d.alist_tvbox.storage.AliyunShare;
import cn.har01d.alist_tvbox.storage.BaiduShare;
import cn.har01d.alist_tvbox.storage.GuangYaPanShare;
import cn.har01d.alist_tvbox.storage.Local;
import cn.har01d.alist_tvbox.storage.OpenList;
import cn.har01d.alist_tvbox.storage.Pan115Index;
import cn.har01d.alist_tvbox.storage.Pan115Share;
import cn.har01d.alist_tvbox.storage.Pan123Share;
import cn.har01d.alist_tvbox.storage.Pan139Share;
import cn.har01d.alist_tvbox.storage.Pan189Share;
import cn.har01d.alist_tvbox.storage.PikPakShare;
import cn.har01d.alist_tvbox.storage.QuarkShare;
import cn.har01d.alist_tvbox.storage.Storage;
import cn.har01d.alist_tvbox.storage.StrmStorage;
import cn.har01d.alist_tvbox.storage.ThunderShare;
import cn.har01d.alist_tvbox.storage.UCShare;
import cn.har01d.alist_tvbox.storage.UrlTree;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.har01d.alist_tvbox.util.Constants.ALIST_LOGIN;
import static cn.har01d.alist_tvbox.util.Constants.ALI_SECRET;
import static cn.har01d.alist_tvbox.util.Constants.ATV_PASSWORD;
import static cn.har01d.alist_tvbox.util.Constants.BILIBILI_COOKIE;
import static cn.har01d.alist_tvbox.util.Constants.OPEN_TOKEN_URL;

@Slf4j
@Service

public class ShareService {

    private final AppProperties appProperties;
    private final ShareRepository shareRepository;
    private final MetaRepository metaRepository;
    private final AListAliasRepository aliasRepository;
    private final SettingRepository settingRepository;
    private final SiteRepository siteRepository;
    private final AccountRepository accountRepository;
    private final DriverAccountRepository driverAccountRepository;
    private final AccountService accountService;
    private final AListLocalService aListLocalService;
    private final AListService aListService;
    private final ConfigFileService configFileService;
    private final PikPakService pikPakService;
    private final DriverAccountService driverAccountService;
    private final OfflineDownloadService offlineDownloadService;
    private final RestTemplate restTemplate;
    private final Environment environment;

    private final int offset = 99900;
    private final AtomicInteger shareId = new AtomicInteger(20000);
    private final ObjectMapper objectMapper;
    private final UserService userService;

    private static final int RELOAD_ALL_PAGE_SIZE = 500;
    /** 风控/限流失败特征(判定整盘跳过):百度 errno -62/-19/-65 家族 + 通用限流措辞。
     *  errno 支须兼容 reload 报错的 {@code (errno=-62)} 括号形态(PowerList baiduErrnoMessage 翻译文案)
     *  与未翻译裸 body 的 {@code "errno":-62} JSON 形态。 */
    private static final Pattern RELOAD_THROTTLED = Pattern.compile(
            "(?i)errno\\s*[=:]\\s*(-62|-19|-65)|触发百度风控|访问频率太快|操作过于频繁|验证次数过多|请稍[后候]|too many (requests|attempts)|rate.?limit|\\b429\\b");
    private final AtomicBoolean reloadAllRunning = new AtomicBoolean();
    private volatile boolean reloadAllCancelled;
    private final StorageReloadProgress reloadProgress = new StorageReloadProgress();

    record FailedStorageRef(int id, String driver) {
    }

    public ShareService(AppProperties appProperties,
                        ShareRepository shareRepository,
                        MetaRepository metaRepository,
                        AListAliasRepository aliasRepository,
                        SettingRepository settingRepository,
                        SiteRepository siteRepository,
                        AccountRepository accountRepository,
                        DriverAccountRepository driverAccountRepository,
                        AListService aListService,
                        DriverAccountService driverAccountService,
                        AccountService accountService,
                        AListLocalService aListLocalService,
                        ConfigFileService configFileService,
                        PikPakService pikPakService,
                        OfflineDownloadService offlineDownloadService,
                        RestTemplateBuilder builder,
                        Environment environment,
                        ObjectMapper objectMapper,
                        UserService userService) {
        this.appProperties = appProperties;
        this.shareRepository = shareRepository;
        this.metaRepository = metaRepository;
        this.aliasRepository = aliasRepository;
        this.settingRepository = settingRepository;
        this.siteRepository = siteRepository;
        this.accountRepository = accountRepository;
        this.driverAccountRepository = driverAccountRepository;
        this.aListService = aListService;
        this.driverAccountService = driverAccountService;
        this.accountService = accountService;
        this.aListLocalService = aListLocalService;
        this.configFileService = configFileService;
        this.pikPakService = pikPakService;
        this.offlineDownloadService = offlineDownloadService;
        this.environment = environment;
        this.objectMapper = objectMapper;
        this.userService = userService;
        this.restTemplate = builder.rootUri("http://localhost:" + aListLocalService.getInternalPort()).connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60)).build();
    }

    @PostConstruct
    public void setup() {
        migrateId();
        updateAListDriverType();
        loadOpenTokenUrl();

        pikPakService.readPikPak();
        driverAccountService.loadStorages();

        cleanTempShares(false);

        List<Share> list = shareRepository.findAll();
        fixPath(list);

        if (list.isEmpty()) {
            list = loadSharesFromFile();
        }

        List<Share> shares = list.stream().filter(e -> e.getId() >= offset).collect(Collectors.toList());
        log.debug("delete {} shares", shares.size());
        shareRepository.deleteAll(shares);

        list = list.stream().filter(e -> e.getId() < offset).collect(Collectors.toList());
        var add = loadLatestShare();
        list.addAll(add);

        loadAListShares(list);
        loadAListAlias();
        loadSites();
        pikPakService.loadPikPak();
        loadIndex115();
        configFileService.writeFiles();
        readTvTxt();

        aListLocalService.startAListServer();
    }

    private void fixPath(List<Share> shares) {
        if (!settingRepository.existsByName("fix_share_path")) {
            List<Share> changed = new ArrayList<>();
            for (Share share : shares) {
                String path = share.getPath();
                share.setPath(Storage.getMountPath(share));
                if (!path.equals(share.getPath())) {
                    changed.add(share);
                }
            }

            log.info("fix_share_path {}", changed.size());
            try {
                shareRepository.saveAll(changed);
            } catch (Exception e) {
                log.warn("fix_share_path error, retry one by one", e);
                for (Share share : changed) {
                    try {
                        shareRepository.save(share);
                    } catch (Exception e1) {
                        log.error("fix_share_path error", e1);
                    }
                }
            }
            settingRepository.save(new Setting("fix_share_path", ""));
        }
    }

    private void migrateId() {
        if (!settingRepository.existsByName("migrate_share_ids")) {
            List<Share> list = shareRepository.findAll();
            for (Share share : list) {
                share.setId(shareId.getAndIncrement());
            }
            shareRepository.deleteAll();
            shareRepository.saveAll(list);
            settingRepository.save(new Setting("migrate_share_ids", ""));
        }
    }

    @Scheduled(cron = "0 30 * * * *")
    public void cleanShares() {
        cleanTempShares(true);
        cleanInvalidShares();
    }

    public int getNextId() {
        return shareId.getAndIncrement();
    }

    private void cleanTempShares(boolean delete) {
        List<Share> list = shareRepository.findByTempTrue();
        Instant time = Instant.now().minus(appProperties.getTempShareExpiration(), ChronoUnit.HOURS);

        List<Integer> ids = new ArrayList<>();
        for (Share share : list) {
            if (share.isTemp() && share.getTime() != null && share.getTime().isBefore(time)) {
                log.info("Delete temp share: {} {}", share.getId(), share.getPath());
                shareRepository.delete(share);
                ids.add(share.getId());
            }
        }

        if (ids.isEmpty()) {
            return;
        }

        if (delete) {
            String token = accountService.login();
            for (int id : ids) {
                try {
                    deleteStorage(id, token);
                } catch (Exception e) {
                    log.warn("cleanTempShare error", e);
                }
            }
        }
    }

    public void cleanInvalidShares() {
        if (appProperties.isCleanInvalidShares()) {
            cleanStorages();
        }
    }

    @Scheduled(cron = "0 0 * * * *")
    public void validateShares() {
        if (appProperties.isCleanInvalidShares()) {
            int hour = LocalDateTime.now().getHour();
            if (hour % appProperties.getValidateSharesInterval() == 0) {
                validateStorages();
            }
        }
    }

    public void loadAListAlias() {
        List<AListAlias> list = aliasRepository.findAll();
        if (list.isEmpty()) {
            return;
        }

        try {
            for (AListAlias alias : list) {
                try {
                    Alias storage = new Alias(alias);
                    aListLocalService.saveStorage(storage);
                } catch (Exception e) {
                    log.warn("{}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private void loadSites() {
        for (Site site : siteRepository.findAll()) {
            if (site.getId() == 1 || site.isDisabled() || site.getUrl().startsWith("http://localhost")) {
                continue;
            }
            try {
                Storage storage = site.getStorageVersion() != null && site.getStorageVersion() == 4 ? new OpenList(site) : new AList(site);
                aListLocalService.saveStorage(storage);
            } catch (Exception e) {
                log.warn("{}", e.getMessage());
            }
        }
    }

    private void loadIndex115() {
        try {
            Share share = new Share();
            share.setId(7999);
            share.setPath(Constants.INDEX_115_NAME);
            Pan115Index storage = new Pan115Index(share);
            aListLocalService.saveStorage(storage);
        } catch (Exception e) {
            log.warn("register index115 storage failed: {}", e.getMessage());
        }
    }

    public void reloadIndex115() {
        aListLocalService.validateAListStatus();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, accountService.login());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(null, headers);
        ResponseEntity<Response> response = restTemplate.exchange("/api/admin/index115/reload", HttpMethod.POST, entity, Response.class);
        log.info("reload index115 response: {}", response.getBody());
    }

    private void loadOpenTokenUrl() {
        if (settingRepository.existsById(OPEN_TOKEN_URL)) {
            return;
        }

        try {
            String url = null;
            try {
                Path file = Utils.getDataPath("open_token_url.txt");
                if (Files.exists(file)) {
                    url = Files.readString(file).trim();
                    log.debug("loadOpenTokenUrl {}", url);
                    settingRepository.save(new Setting(OPEN_TOKEN_URL, url));
                }
            } catch (Exception e) {
                log.warn("", e);
            }
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    public void updateOpenTokenUrl(OpenApiDto dto) {
        String url = dto.getUrl();
        settingRepository.save(new Setting(OPEN_TOKEN_URL, url));
        settingRepository.save(new Setting("open_api_client_id", dto.getClientId() == null ? "" : dto.getClientId().trim()));
        settingRepository.save(new Setting("open_api_client_secret", dto.getClientSecret() == null ? "" : dto.getClientSecret().trim()));
        aListLocalService.setSetting("open_token_url", url, "string");
        aListLocalService.setSetting("open_api_client_id", dto.getClientId().trim(), "string");
        aListLocalService.setSetting("open_api_client_secret", dto.getClientSecret().trim(), "string");
    }

    private List<Share> loadSharesFromFile() {
        List<Share> list = new ArrayList<>();
        Path path = Utils.getDataPath("alishare_list.txt");
        if (Files.exists(path)) {
            try {
                log.info("loading share list from file");
                List<String> lines = Files.readAllLines(path);
                for (String line : lines) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 1) {
                        try {
                            Share share = new Share();
                            share.setId(shareId.getAndIncrement());
                            share.setPath(parts[0]);
                            share.setShareId(parts[1]);
                            if (parts.length > 2) {
                                share.setFolderId(parts[2]);
                            }
                            share.setType(0);
                            list.add(share);
                        } catch (Exception e) {
                            log.warn("", e);
                        }
                    }
                }
                shareRepository.saveAll(list);
            } catch (Exception e) {
                log.warn("", e);
            }
        }
        list.addAll(loadPikPakFromFile());
        return list;
    }

    private List<Share> loadPikPakFromFile() {
        List<Share> list = new ArrayList<>();
        Path path = Utils.getDataPath("pikpakshare_list.txt");
        if (Files.exists(path)) {
            try {
                log.info("loading PikPak share list from file");
                List<String> lines = Files.readAllLines(path);
                for (String line : lines) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 1) {
                        try {
                            Share share = new Share();
                            share.setId(shareId.getAndIncrement());
                            share.setPath(parts[0]);
                            share.setShareId(parts[1]);
                            if (parts.length > 2) {
                                share.setFolderId(parts[2]);
                            } else {
                                share.setFolderId("");
                            }
                            share.setType(1);
                            list.add(share);
                        } catch (Exception e) {
                            log.warn("", e);
                        }
                    }
                }
                shareRepository.saveAll(list);
            } catch (Exception e) {
                log.warn("", e);
            }
        }
        return list;
    }

    public int importShares(SharesDto dto) {
        int count = 0;
        Integer defaultType = DriveId.toTypeOrNull(dto.getType());
        if (defaultType == null) {
            defaultType = 0;
        }
        log.info("import share list");
        for (String line : dto.getContent().split("\n")) {
            String[] parts = line.trim().split("\\s+");
            log.debug("import {} {}", parts.length, line);
            if (parts.length > 1) {
                try {
                    Share share = new Share();
                    share.setId(shareId.get());
                    share.setType(defaultType);
                    share.setPath(parts[0]);
                    String[] id = parts[1].split(":", 2);
                    if (!parts[1].contains("http") && id.length > 1) {
                        Integer parsedType = DriveId.toTypeOrNull(id[0]);
                        if (parsedType != null) {
                            share.setType(parsedType);
                            share.setShareId(id[1]);
                        } else {
                            log.warn("Unknown drive type '{}' in line: {}", id[0], line);
                            continue;
                        }
                    } else {
                        share.setShareId(parts[1]);
                    }

                    // Special handling for STRM type (11:STRM)
                    if (share.getType() == 11 && "STRM".equals(share.getShareId())) {
                        // For STRM, parts[2] is the Base64 encoded cookie JSON
                        if (parts.length > 2) {
                            try {
                                byte[] decodedBytes = java.util.Base64.getDecoder().decode(parts[2]);
                                share.setCookie(new String(decodedBytes, java.nio.charset.StandardCharsets.UTF_8));
                            } catch (Exception e) {
                                log.warn("Failed to decode STRM cookie: {}", e.getMessage());
                            }
                        }
                        // STRM uses empty shareId
                        share.setShareId("");
                    } else {
                        // Standard format for other types
                        if (parts.length > 2) {
                            share.setFolderId(parts[2]);
                        }
                        if (parts.length > 3) {
                            share.setPassword(parts[3]);
                        }
                    }
                    share.setPath(getMountPath(share));
                    if (shareRepository.existsByPath(share.getPath())) {
                        continue;
                    }
                    create(share);
                    count++;

                    // Sleep after each import if delay is specified
                    if (dto.getDelay() > 0) {
                        Thread.sleep(dto.getDelay());
                    }
                } catch (Exception e) {
                    log.warn("import share failed", e);
                }
            }
        }

        log.info("loaded {} shares", count);
        return count;
    }

    public String exportShare(HttpServletResponse response, String drive) {
        int type = DriveId.toType(drive);
        List<Share> list = type < 0 ? shareRepository.findAll() : shareRepository.findByType(type);
        StringBuilder sb = new StringBuilder();
        String fileName = type < 0 ? "shares.txt" : DriveId.toDrive(type) + "_shares.txt";

        for (Share share : list) {
            if (share.isTemp()) {
                continue;
            }

            sb.append(getMountPath(share).replace(" ", "")).append("  ");

            // Special handling for STRM type (type 11)
            if (share.getType() == 11) {
                sb.append(DriveId.toDrive(share.getType())).append(":STRM").append("  ");
                // Export the cookie field (Base64 encoded to avoid parsing issues)
                String cookieJson = StringUtils.isBlank(share.getCookie()) ? "{}" : share.getCookie();
                sb.append(java.util.Base64.getEncoder().encodeToString(cookieJson.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            } else {
                // Standard format for other types
                sb.append(DriveId.toDrive(share.getType())).append(":")
                        .append(share.getShareId()).append("  ")
                        .append(StringUtils.isBlank(share.getFolderId()) ? "root" : share.getFolderId()).append("  ")
                        .append(share.getPassword());
            }

            sb.append("\n");
        }

        log.info("export {} shares to file: {}", list.size(), fileName);
        response.addHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        response.setContentType("text/plain");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        return sb.toString();
    }

    private void loadAListShares(List<Share> list) {
        if (list.isEmpty()) {
            return;
        }

        boolean pikpak = false;
        try {
            for (Share share : list) {
                try {
                    Storage storage = saveStorage(share, false);
                    if (storage != null && storage.getDriver().equals("PikPakShare")) {
                        pikpak = true;
                    }
                    if (share.getId() < offset) {
                        shareId.set(Math.max(shareId.get(), share.getId() + 1));
                    }
                    if (share.getType() == null) {
                        share.setType(0);
                        shareRepository.save(share);
                    }
                } catch (Exception e) {
                    log.warn("{}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("", e);
        }

        if (pikpak) {
            pikPakService.updateIndexFile();
        }
    }

    private Storage saveStorage(Share share, boolean disabled) {
        Storage storage = switch (share.getType() == null ? "ali" : DriveId.toDrive(share.getType())) {
            case "ali" -> new AliyunShare(share);
            case "pikpak" -> new PikPakShare(share);
            case "115" -> new Pan115Share(share);
            case "local" -> new Local(share);
            case "quark" -> new QuarkShare(share);
            case "uc" -> new UCShare(share);
            case "189" -> new Pan189Share(share);
            case "thunder" -> new ThunderShare(share);
            case "123" -> new Pan123Share(share);
            case "139" -> new Pan139Share(share);
            case "baidu" -> new BaiduShare(share);
            case "duck" -> new GuangYaPanShare(share);
            case "strm" -> new StrmStorage(share);
            default -> null;
        };

        if (storage != null) {
            storage.setDisabled(disabled);
            aListLocalService.saveStorage(storage);
        }

        return storage;
    }

    private void updateAListDriverType() {
        try {
            log.info("update storage driver type");
            aListLocalService.executeUpdate("update x_storages set driver = 'AliyunShare' where driver = 'AliyundriveShare'");
        } catch (Exception e) {
            throw new BadRequestException(e);
        }
    }

    private void updateCookieByApi(String key, String cookie) {
        int status = aListLocalService.checkStatus();
        if (status == 1) {
            aListLocalService.setSetting(key, cookie, "text");
            throw new BadRequestException("AList服务启动中");
        }

        String token = status >= 2 ? login() : "";
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        Map<String, Object> body = new HashMap<>();
        body.put("key", key);
        body.put("type", "text");
        body.put("flag", 1);
        body.put("value", cookie);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<String> response = restTemplate.exchange("/api/admin/setting/update", HttpMethod.POST, entity, String.class);
        log.info("updateCookieByApi {} response: {}", response.getBody());
    }

    public String login() {
        String username = "atv";
        String password = settingRepository.findById(ATV_PASSWORD).map(Setting::getValue).orElseThrow(BadRequestException::new);
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        LoginResponse response = restTemplate.postForObject("/api/auth/login", request, LoginResponse.class);
        log.debug("AList login response: {}", response);
        if (response == null || response.getData() == null || response.getData().getToken() == null) {
            // data 为 null = 登录被拒(401 账号不存在/密码错、429 连续失败锁定);裸 NPE 会吞掉真实原因
            String message = response == null ? "无响应" : response.getCode() + " " + response.getMessage();
            log.error("AList login failed: {}", message);
            throw new BadRequestException("AList 登录失败: " + message);
        }
        return response.getData().getToken();
    }

    private String getMountPath(Share share) {
        return Storage.getMountPath(share);
    }

    private void readTvTxt() {
        Path file = Utils.getDataPath("tv.txt");
        if (Files.exists(file)) {
            log.info("read tv from file");
            try {
                StringBuilder sb = parseTvFile(file);
                Storage storage = new UrlTree(2050, "/\uD83C\uDDF9\uD83C\uDDFB直播/我的自选", sb.toString());
                aListLocalService.saveStorage(storage);
            } catch (Exception e) {
                log.warn("", e);
            }
        }
    }

    private static StringBuilder parseTvFile(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String[] parts = line.trim().split(",");
            if ((parts.length == 1 || "#genre#".equals(parts[1])) && StringUtils.isNotBlank(parts[0])) {
                sb.append(parts[0]).append(":\\n");
            } else if (parts.length == 2 && !StringUtils.isAnyBlank(parts[0], parts[1])) {
                sb.append("  ").append(parts[0]).append(".m3u8:").append(parts[1]).append("\\n");
            } else {
                sb.append("\\n");
            }
        }
        return sb;
    }

    public Page<Share> list(Pageable pageable, String drive) {
        return list(pageable, drive, null);
    }

    public Page<Share> list(Pageable pageable, String drive, String keyword) {
        Integer type = DriveId.toTypeOrNull(drive);
        if (type != null && type > -1) {
            if (StringUtils.isBlank(keyword)) {
                return shareRepository.findByType(type, pageable);
            } else {
                return shareRepository.findByTypeAndPathContains(type, keyword, pageable);
            }
        }

        if (StringUtils.isBlank(keyword)) {
            return shareRepository.findAll(pageable);
        } else {
            return shareRepository.findByPathContains(keyword, pageable);
        }
    }

    public String getQuarkCookie(String id) {
        if (!appProperties.isClientCookieSync()) {
            return "";
        }
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (aliSecret.equals(id)) {
            return driverAccountRepository.findByTypeAndMasterTrue(DriverType.QUARK).map(DriverAccount::getCookie).orElse("").trim();
        }
        return "";
    }

    public String getUcCookie(String id) {
        if (!appProperties.isClientCookieSync()) {
            return "";
        }
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (aliSecret.equals(id)) {
            return driverAccountRepository.findByTypeAndMasterTrue(DriverType.UC).map(DriverAccount::getCookie).orElse("").trim();
        }
        return "";
    }

    public String get115Cookie(String id) {
        if (!appProperties.isClientCookieSync()) {
            return "";
        }
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (aliSecret.equals(id)) {
            return driverAccountRepository.findByTypeAndMasterTrue(DriverType.PAN115).map(DriverAccount::getCookie).orElse("").trim();
        }
        return "";
    }

    public String getBaiduCookie(String id) {
        if (!appProperties.isClientCookieSync()) {
            return "";
        }
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (aliSecret.equals(id)) {
            return driverAccountRepository.findByTypeAndMasterTrue(DriverType.BAIDU).map(DriverAccount::getCookie).orElse("").trim();
        }
        return "";
    }

    public ObjectNode getCookies(String id) {
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        ObjectNode result = objectMapper.createObjectNode();
        // 用户凭证下载:仅认 u-{username}-{vod_secret}(配置注入的 secret 同源)。u-{username} 本身无熵
        //(用户名可猜测),不能当授权用,裸 u- token / 密钥不符一律空结果;
        // 命中后仍按归属过滤,只下发本人账号凭证;B 站 cookie 等全局凭证仅共享 secret(管理员设备)可取
        int uid = 0;
        if (id.startsWith(Constants.USER_TOKEN_PREFIX)) {
            String body = id.substring(Constants.USER_TOKEN_PREFIX.length());
            int sep = body.lastIndexOf('-');
            if (sep > 0 && sep + 1 < body.length()) {
                var user = userService.findByUsername(body.substring(0, sep));
                String secret = body.substring(sep + 1);
                if (user != null && secret.equals(userService.vodSecretOf(user))) {
                    uid = user.getId() == null ? 0 : user.getId();
                }
            }
        }
        if (!aliSecret.equals(id) && uid == 0) {
            return result;
        }
        // 凭证同步关闭(#1084):合法密钥也返回空,spring.jar 拿到空响应即不写任何
        // 第三方插件兼容位置;对已部署的存量 spring.jar 同样生效(它们只写服务端下发的内容)
        if (!appProperties.isClientCookieSync()) {
            log.info("client cookie sync disabled, credentials not distributed");
            return result;
        }
        ObjectNode policy = buildSyncPolicy();
        if (policy != null) {
            result.set("syncPolicy", policy);
        }

        Optional<DriverAccount> quark = account(DriverType.QUARK, uid);
        Optional<DriverAccount> uc = account(DriverType.UC, uid);
        Optional<DriverAccount> baidu = account(DriverType.BAIDU, uid);
        putCookie(result, "quark", quark.map(DriverAccount::getCookie).orElse("").trim());
        putCookie(result, "uc", uc.map(DriverAccount::getCookie).orElse("").trim());
        putCookie(result, "baidu", baidu.map(DriverAccount::getCookie).orElse("").trim());

        account(DriverType.CLOUD189, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("189");
            node.put("cookie", account.getCookie());
            node.put("username", account.getUsername());
            node.put("password", account.getPassword());
            // 完整会话(sessionKey 体系,PL 登录/刷新回写):摸鱼天翼登录态只认会话文件,
            // 账密/cookie 形态它还要自己跑 loginSubmit(验证码常挡)
            try {
                JsonNode session = objectMapper.readTree(account.getAddition()).get("tianyi_session");
                if (session != null && !session.isNull()) {
                    node.put("session", session.asText());
                }
            } catch (Exception e) {
                log.warn("read 189 session failed", e);
            }
        });

        account(DriverType.PAN123, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("123");
            node.put("username", account.getUsername());
            node.put("password", account.getPassword());
            // 123 token(由 Go 401 重登回写):摸鱼等第三方插件持有 token 免在线登录,绕开登录风控
            node.put("token", account.getToken());
        });

        account(DriverType.QUARK_TV, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("quarkTv");
            node.put("cookie", account.getCookie());
            node.put("token", account.getToken());
        });

        account(DriverType.UC_TV, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("ucTv");
            node.put("device_id", account.getUsername());
            node.put("access_token", account.getPassword());
            node.put("refresh_token", account.getToken());
        });

        account(DriverType.THUNDER, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("xunlei");
            node.put("access_token", account.getToken());
            // 真 refresh_token(PL SetTokenResp 回传落 addition):cookie 列是 captchaToken,
            // 冒充 refresh_token 下发会让摸鱼刷新必炸;存量无真值时宁缺毋滥
            try {
                var add = objectMapper.readTree(account.getAddition());
                JsonNode refresh = add.get("refresh_token");
                if (refresh != null && !refresh.isNull() && !refresh.asText().isBlank()) {
                    node.put("refresh_token", refresh.asText());
                }
                String code = add.get("device_id").asText();
                node.put("device_id", code);
            } catch (Exception ex) {
                // ignore(addition 缺 device_id 等不应炸掉整个 /cookies)
            }
        });

        account(DriverType.PAN115, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("115");
            node.put("cookie", account.getCookie());
            try {
                String code = objectMapper.readTree(account.getAddition()).get("delete_code").asText();
                node.put("delete_code", code);
            } catch (JsonProcessingException ex) {
                // ignore
            }
        });

        Optional<Account> ali = uid == 0 ? accountRepository.getFirstByMasterTrue()
                : accountRepository.findFirstByOwnerUidOrderByIdAsc(uid);
        ali.ifPresent(account -> {
            // access token 都是 2h TTL、调度按天刷,下发前按需续期(过期才刷,防频控);
            // 开放域 token 给 xs jar 等开放平台客户端用(openFile 列表),消费域给 user/get 校验;
            // nick_name 是 xs jar aliyun.txt 的 homeContent 登录门判定字段(空则客户端播种哑值)
            accountService.ensureFreshAccessTokens(account);
            ObjectNode node = result.putObject("ali");
            node.put("refresh_token", account.getRefreshToken());
            node.put("access_token", account.getAccessToken());
            node.put("open_refresh_token", account.getOpenToken());
            node.put("open_access_token", account.getOpenAccessToken());
            node.put("nick_name", account.getNickname() == null ? "" : account.getNickname());
        });

        putToken(result, "139", account(DriverType.PAN139, uid).map(DriverAccount::getToken).orElse("").trim());
        // 光鸭 access 仅 2h 寿命,客户端无法自刷新即掉登录(#1088):一并下发 addition 里的 refresh_token
        account(DriverType.GUANGYA, uid).ifPresent(account -> {
            ObjectNode node = result.putObject("guangya");
            node.put("token", account.getToken() == null ? "" : account.getToken().trim());
            try {
                JsonNode refresh = objectMapper.readTree(account.getAddition()).get("refresh_token");
                if (refresh != null && !refresh.isNull() && !refresh.asText().isBlank()) {
                    node.put("refresh_token", refresh.asText());
                }
            } catch (Exception e) {
                log.warn("read guangya refresh_token failed", e);
            }
        });
        // B 站 cookie 是全局凭证:仅共享 secret(管理员设备)下发;用户 token 不带,spider 游客降级
        if (uid == 0) {
            putCookie(result, "bili", settingRepository.findById(BILIBILI_COOKIE).map(Setting::getValue).orElse(""));
        }
        return result;
    }

    /**
     * 矩阵策略下发(#1084):/cookies 响应携带 syncPolicy(仅 spider 侧消费的 7 个插件键;
     * zx/pg/cat 由服务端通道直接执行不下发)。与 spider「行缺失」语义(启用+全部网盘)等价的行
     * 不下发——出厂关的行(摸鱼/潇洒/王二小/VOX/OK影视/嗷呜)未配置时也必须显式下发
     * enabled:false;出厂开的行(饭太硬)未配置则与缺省等价、不下发。
     * 旧版 spring.jar 忽略未知键(矩阵过滤需新版 spring.jar)。
     */
    private ObjectNode buildSyncPolicy() {
        Map<String, ClientSyncRule> scope = appProperties.getClientCookieScope() == null
                ? Map.of() : appProperties.getClientCookieScope();
        ObjectNode node = objectMapper.createObjectNode();
        for (String plugin : ClientSyncRule.SPIDER_PLUGINS) {
            ClientSyncRule rule = scope.get(plugin);
            if (ClientSyncRule.matchesSpiderDefault(plugin, rule)) {
                continue;
            }
            ObjectNode row = node.putObject(plugin);
            row.put("enabled", ClientSyncRule.effectiveEnabled(plugin, rule));
            if (rule != null && rule.getDrives() != null && !rule.getDrives().isEmpty()) {
                var drives = row.putArray("drives");
                for (String drive : rule.getDrives()) {
                    drives.add(drive);
                }
            }
        }
        return node.isEmpty() ? null : node;
    }

    /** getCookies 账号选取:共享 secret(uid=0)取全局 master;用户 token 取其本人账号。 */
    private Optional<DriverAccount> account(DriverType type, int uid) {        return uid == 0 ? driverAccountRepository.findByTypeAndMasterTrue(type)
                : driverAccountRepository.findFirstByOwnerUidAndTypeOrderByIdAsc(uid, type);
    }

    private String getAvailableAliRefreshToken(String id) {
        try {
            return accountService.getAliRefreshToken(id);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private String getAvailableAliOpenRefreshToken(String id) {
        try {
            return accountService.getAliOpenRefreshToken(id);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void putCookie(ObjectNode result, String key, String cookie) {
        if (StringUtils.isBlank(cookie)) {
            return;
        }
        ObjectNode node = result.putObject(key);
        node.put("cookie", cookie.trim());
    }

    private void putToken(ObjectNode result, String key, String token) {
        if (StringUtils.isBlank(token)) {
            return;
        }
        ObjectNode node = result.putObject(key);
        node.put("token", token.trim());
    }

    private void putLogin(ObjectNode result, String key, String username, String password) {
        ObjectNode node = result.putObject(key);
        node.put("username", username.trim());
        node.put("password", password.trim());
    }

    private static final Pattern SHARE_115_LINK = Pattern.compile("https://(?:115|115cdn|anxia).com/s/([\\w-]+)(?:\\?password=([\\w-]+))?");
    private static final Pattern SHARE_XL_LINK = Pattern.compile("https://pan.xunlei.com/s/([\\w-]+)(?:\\?pwd=([\\w-]+))?");
    private static final Pattern SHARE_BD_LINK1 = Pattern.compile("https://pan.baidu.com/s/([\\w-]+)(?:\\?pwd=([\\w-]+))?");
    private static final Pattern SHARE_BD_LINK2 = Pattern.compile("https://pan.baidu.com/(?:share|wap)/init\\?surl=([\\w-]+)(?:&pwd=([\\w-]+))?");
    private static final Pattern SHARE_PK_LINK = Pattern.compile("https://mypikpak.com/s/([\\w-]+)(?:\\?pwd=([\\w-]+))?");
    private static final Pattern SHARE_189_LINK1 = Pattern.compile("https://cloud.189.cn/web/share\\?code=([\\w-]+)");
    private static final Pattern SHARE_189_LINK2 = Pattern.compile("https://cloud.189.cn/t/([\\w-]+)(?:（访问码：(\\w+)）)?");
    private static final Pattern SHARE_189_LINK3 = Pattern.compile("https://h5.cloud.189.cn/share.html#/t/([\\w-]+)");
    private static final Pattern SHARE_139_LINK1 = Pattern.compile("https://caiyun.139.com/m/i\\?([\\w-]+)");
    private static final Pattern SHARE_139_LINK2 = Pattern.compile("https://yun.139.com/shareweb/#/w/i/([\\w-]+)");
    private static final Pattern SHARE_139_LINK3 = Pattern.compile("https://caiyun.139.com/w/i/([\\w-]+)");
    private static final Pattern SHARE_139_LINK4 = Pattern.compile("https://caiyun.feixin.10086.cn/([\\w-]+)");
    private static final Pattern SHARE_QUARK_LINK = Pattern.compile("https://pan.quark.cn/s/([\\w-]+)");
    private static final Pattern SHARE_UC_LINK = Pattern.compile("https://(?:drive|fast).uc.cn/s/([\\w-]+)(?:\\?password=(\\w+))?");
    private static final Pattern SHARE_ALI_LINK1 = Pattern.compile("https://www.(?:alipan|aliyundrive).com/s/([\\w-]+)/folder/([\\w-]+)(?:\\?password=(\\w+))?");
    private static final Pattern SHARE_ALI_LINK2 = Pattern.compile("https://www.(?:alipan|aliyundrive).com/s/([\\w-]+)(?:\\?password=(\\w+))?");
    private static final Pattern SHARE_123_LINK1 = Pattern.compile("https://(?:www\\.)?123(?:684|685|865|912|pan|592)\\.(?:com|cn)/s/([\\w-]+)提取码[:：](\\w+)");
    private static final Pattern SHARE_123_LINK2 = Pattern.compile("https://(?:www\\.)?123(?:684|685|865|912|pan|592)\\.(?:com|cn)/s/([\\w-]+)(?:\\.html)?(?:\\??提取码[:：](\\w+))?");
    private static final Pattern SHARE_123_LINK3 = Pattern.compile("https://.+\\.share\\.123pan\\.cn/123pan/([\\w-]+)");
    private static final Pattern SHARE_123_LINK4 = Pattern.compile("https://(?:www\\.)?123pan\\.(?:cn|com)/123pan/([\\w-]+)");
    private static final Pattern SHARE_GUANGYA_LINK = Pattern.compile("https://(?:www\\.)?guangyapan\\.com/s/([A-Za-z0-9_-]+)");
    public static final Pattern PASSWORD = Pattern.compile("(?:密码|提取码|验证码|访问码|分享密码|密钥|pwd|password|code|share_pwd|pass_code|#)[=:：\\s]*([a-zA-Z0-9]{1,4})");

    public String getLinkByPath(String path) {
        String tid = path.split("/temp/")[1];
        tid = tid.split("/")[0];
        String[] parts = tid.split("@");
        String id = parts[1];
        String url = switch (DriveId.normalize(parts[0])) {
            case "ali" -> "https://www.alipan.com/s/" + id;
            case "pikpak" -> "https://mypikpak.com/s/" + id;
            case "thunder" -> "https://pan.xunlei.com/s/" + id;
            case "123" -> "https://123pan.com/s/" + id;
            case "quark" -> "https://pan.quark.cn/s/" + id;
            case "139" -> "https://caiyun.139.com/w/i/" + id;
            case "uc" -> "https://drive.uc.cn/s/" + id;
            case "115" -> "https://115.com/s/" + id;
            case "189" -> "https://cloud.189.cn/t/" + id;
            case "baidu" -> "https://pan.baidu.com/s/" + id;
            case "duck" -> "https://www.guangyapan.com/s/" + id;
            default -> throw new IllegalArgumentException("Unexpected type: " + parts[0]);
        };
        if (parts.length > 2) {
            url += "?password=" + parts[2];
        }
        return url;
    }

    private static final Pattern URL_PWD = Pattern.compile("[?&]pwd=([a-zA-Z0-9]{4})(?:[^a-zA-Z0-9]|$)");
    private static final Pattern URL_PASSWORD = Pattern.compile("[?&]password=([a-zA-Z0-9]{4})(?:[^a-zA-Z0-9]|$)");
    private static final Pattern TIANYI_ACCESS_CODE = Pattern.compile("(?:（访问码：|%EF%BC%88%E8%AE%BF%E9%97%AE%E7%A0%81%EF%BC%9A)([a-zA-Z0-9]+)(?:）|%EF%BC%89)");
    private static final Pattern PAN123_EXTRACT_CODE = Pattern.compile("(?:提取码|%E6%8F%90%E5%8F%96%E7%A0%81)(?:[:：]|%EF%BC%9A|%3A)([a-zA-Z0-9]+)");

    /**
     * Validate share link to prevent open redirect and SSRF attacks
     * Only allow whitelisted cloud storage domains
     */
    private boolean isValidShareLink(String link) {
        if (StringUtils.isBlank(link)) {
            return false;
        }

        // Allow magnet and ed2k links for offline download
        String lowerLink = link.toLowerCase();
        if (lowerLink.startsWith("magnet:") || lowerLink.startsWith("ed2k:")) {
            return true;
        }

        // Must be HTTPS
        if (!lowerLink.startsWith("https://")) {
            log.warn("Share link must use HTTPS: {}", link);
            return false;
        }

        // Whitelist of allowed domains
        String[] allowedDomains = {
                "alipan.com",
                "aliyundrive.com",
                "123684.com", "123685.com", "123865.com", "123912.com", "123pan.com", "123592.com",
                "123684.cn", "123685.cn", "123865.cn", "123912.cn", "123pan.cn", "123592.cn",
                "guangyapan.com",
                "mypikpak.com",
                "xunlei.com",
                "quark.cn",
                "139.com",
                "uc.cn",
                "115.com", "115cdn.com", "anxia.com",
                "189.cn",
                "baidu.com"
        };

        try {
            URI uri = new URI(link);
            String host = uri.getHost();
            if (host == null) {
                return false;
            }

            host = host.toLowerCase();
            for (String domain : allowedDomains) {
                if (host.contains(domain)) {
                    return true;
                }
            }

            log.warn("Share link from untrusted domain: {}", host);
            return false;
        } catch (Exception e) {
            log.warn("Invalid share link URL: {}", link, e);
            return false;
        }
    }

    private String parsePassword(String url) {
        // 天翼云盘 URL 编码的访问码
        var m = TIANYI_ACCESS_CODE.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        // URL 中的 pwd 参数
        m = URL_PWD.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        // 115网盘 URL 中的 password 参数
        m = URL_PASSWORD.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        // 123网盘 URL 编码的提取码
        m = PAN123_EXTRACT_CODE.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        // 通用密码提取
        m = PASSWORD.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    private String normalizeBaiduShareId(String shareId) {
        if (StringUtils.isBlank(shareId)) {
            return shareId;
        }
        if (shareId.length() == 23 && shareId.startsWith("1")) {
            return shareId;
        }
        if (shareId.length() == 22 && !shareId.startsWith("1")) {
            return "1" + shareId;
        }
        return shareId;
    }

    public boolean parseLink(Share share) {
        String url = share.getShareId();
        if (!url.startsWith("http")) {
            String[] parts = url.split("@");
            if (parts.length == 3 || (parts.length == 2 && url.endsWith("@"))) {
                int type = DriveId.toType(parts[0]);
                share.setType(type);
                share.setShareId(type == 10 ? normalizeBaiduShareId(parts[1]) : parts[1]);
                if (parts.length > 2) {
                    share.setPassword(parts[2]);
                }
                return true;
            }
            return false;
        }

        var m = SHARE_115_LINK.matcher(url);
        if (m.find()) {
            share.setType(8);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_XL_LINK.matcher(url);
        if (m.find()) {
            share.setType(2);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_189_LINK1.matcher(url);
        if (m.find()) {
            share.setType(9);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_189_LINK2.matcher(url);
        if (m.find()) {
            share.setType(9);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_189_LINK3.matcher(url);
        if (m.find()) {
            share.setType(9);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_139_LINK1.matcher(url);
        if (m.find()) {
            share.setType(6);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_139_LINK2.matcher(url);
        if (m.find()) {
            share.setType(6);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_139_LINK3.matcher(url);
        if (m.find()) {
            share.setType(6);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_139_LINK4.matcher(url);
        if (m.find()) {
            share.setType(6);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_123_LINK1.matcher(url);
        if (m.find()) {
            share.setType(3);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_123_LINK2.matcher(url);
        if (m.find()) {
            share.setType(3);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_123_LINK3.matcher(url);
        if (m.find()) {
            share.setType(3);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_123_LINK4.matcher(url);
        if (m.find()) {
            share.setType(3);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_QUARK_LINK.matcher(url);
        if (m.find()) {
            share.setType(5);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_UC_LINK.matcher(url);
        if (m.find()) {
            share.setType(7);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_ALI_LINK1.matcher(url);
        if (m.find()) {
            share.setType(0);
            share.setShareId(m.group(1));
            share.setFolderId(m.group(2));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_ALI_LINK2.matcher(url);
        if (m.find()) {
            share.setType(0);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_BD_LINK1.matcher(url);
        if (m.find()) {
            share.setType(10);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_BD_LINK2.matcher(url);
        if (m.find()) {
            share.setType(10);
            share.setShareId(normalizeBaiduShareId(m.group(1)));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_PK_LINK.matcher(url);
        if (m.find()) {
            share.setType(1);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        m = SHARE_GUANGYA_LINK.matcher(url);
        if (m.find()) {
            share.setType(12);
            share.setShareId(m.group(1));
            share.setPassword(parsePassword(url));
            return true;
        }

        return false;
    }

    private void parseShare(Share share) {
        String url = share.getShareId();
        if (StringUtils.isBlank(url)) {
            return;
        }

        if (parseLink(share)) {
            return;
        }

        int index = url.indexOf("/s/");
        if (index > 0) {
            url = url.substring(index + 3);
        }
        index = url.indexOf("/t/");
        if (index > 0) {
            url = url.substring(index + 3);
        }
        index = url.indexOf("#/list/share/");
        if (index > 0) {
            String path = url.substring(index + 13);
            String[] parts = path.split("/");
            path = parts[parts.length - 1].split("-")[0];
            share.setFolderId(path);
            url = url.substring(0, index);
        }
        index = url.indexOf('?');
        if (index > 0) {
            url = url.substring(0, index);
        }

        String[] parts = url.split("/");
        if (parts.length == 3 && "folder".equals(parts[1])) {
            share.setShareId(parts[0]);
            share.setFolderId(parts[2]);
        } else if (parts.length == 2) {
            share.setShareId(parts[0]);
            share.setFolderId(parts[1]);
        } else {
            share.setShareId(parts[0]);
        }
    }

    public String add(ShareLink dto) {
        String link = StringUtils.trimToEmpty(URLDecoder.decode(dto.getLink(), StandardCharsets.UTF_8));

        // Validate URL to prevent open redirect and SSRF
        if (!isValidShareLink(link)) {
            log.warn("Blocked invalid or suspicious share link: {}", link);
            throw new BadRequestException("Invalid share link format");
        }

        if (isOfflineDownloadLink(link)) {
            return offlineDownloadService.downloadPath(new ParseRequest(link));
        }

        Share share = new Share();
        share.setShareId(link);
        share.setPassword(dto.getCode());
        if (!parseLink(share)) {
            log.warn("无法识别的分享链接: {}", share.getShareId());
            throw new BadRequestException("无法识别的分享链接");
        }
        if (StringUtils.isBlank(dto.getPath())) {
            share.setTemp(true);
            share.setPath("temp/" + DriveId.toDrive(share.getType()) + "@" + share.getShareId() + "@" + share.getPassword());
        } else {
            share.setPath(dto.getPath());
        }
        share.setPath(getMountPath(share));
        String path = share.getPath();
        if (!shareRepository.existsByPath(path)) {
            create(share);
            if (StringUtils.isNotBlank(share.getError())) {
                String error = share.getError()
                        .replace("failed load storage:", "")
                        .replace("failed init storage:", "")
                        .trim();
                throw new BadRequestException(error);
            }
        } else {
            touchTempShare(path);
        }
        Site site = siteRepository.findById(1).orElseThrow();

        for (int i = 0; i < 3; i++) {
            FsResponse response = aListService.listFiles(site, path, 1, 1);
            if (response.getTotal() == 1 && response.getFiles().get(0).getType() == 1) {
                path = path + "/" + response.getFiles().get(0).getName();
            } else {
                break;
            }
        }

        return path;
    }

    // 临时分享按"最后使用"滑动续期:add() 命中既有挂载时刷新 time。否则过期
    // 判断以首次挂载时间为准,追更剧集每 72h 被定时清理一次,下一次播放要重新
    // enable 百度分享存储(实测 ~4.8s 网络初始化),显著拖慢网盘起播。
    private void touchTempShare(String path) {
        try {
            Share existing = shareRepository.findByPath(path);
            if (existing != null && existing.isTemp()) {
                existing.setTime(Instant.now());
                shareRepository.save(existing);
            }
        } catch (Exception e) {
            log.warn("touch temp share failed: {}", path, e);
        }
    }

    // Short-lived link -> title cache populated at search time (before the Share row
    // exists) so the very first detail call - which creates the Share - can still recover
    // the real title and persist it. Shared across all detail entry points (/pansou,
    // /parse) so a title captured by a search on one path is visible on another.
    private final Cache<String, String> shareTitleCache = Caffeine.newBuilder().maximumSize(200).expireAfterWrite(Duration.ofHours(2)).build();

    public void cacheShareTitle(String link, String title) {
        if (StringUtils.isNotBlank(link) && StringUtils.isNotBlank(title)) {
            shareTitleCache.put(link, title);
        }
    }

    // Parse a raw share link into a transient Share (type + normalized shareId) the same
    // way add() does, but without mounting storage or any network call. Used to key the
    // title store by the same (type, shareId) that the persisted Share rows use, so the
    // lookup survives shareId normalization (e.g. baidu URL -> 23-char id).
    public Share parseShareLink(String link) {
        if (StringUtils.isBlank(link)) {
            return null;
        }
        Share probe = new Share();
        probe.setShareId(link);
        return parseLink(probe) ? probe : null;
    }

    // Recover the persisted display title for a raw share link, or null if unknown.
    public String findShareTitle(String link) {
        Share probe = parseShareLink(link);
        if (probe == null) {
            return null;
        }
        // The same (type, shareId) can legitimately have multiple rows (subscription
        // mount + temp push, different passwords); pick the first row that has a title
        // instead of a unique-result query that throws on duplicates.
        return shareRepository.findByTypeAndShareId(probe.getType(), probe.getShareId()).stream()
                .map(Share::getTitle)
                .filter(StringUtils::isNotBlank)
                .findFirst()
                .orElse(null);
    }

    // Persist the display title for a raw share link's existing Share row (best-effort).
    // Called when a title is recovered from a transient source (detail param or the
    // in-memory cache) so that history re-entry after cache expiry/restart can recover it.
    public void saveShareTitle(String link, String title) {
        if (StringUtils.isBlank(title)) {
            return;
        }
        try {
            Share probe = parseShareLink(link);
            if (probe == null) {
                return;
            }
            shareRepository.findByTypeAndShareId(probe.getType(), probe.getShareId()).forEach(share -> {
                if (!Objects.equals(title, share.getTitle())) {
                    share.setTitle(title);
                    shareRepository.save(share);
                }
            });
        } catch (Exception e) {
            log.warn("saveShareTitle failed for {}: {}", link, e.getMessage());
        }
    }

    // Resolve the display title for a raw share link from any detail entry point
    // (RemoteSearchService.detail via /pansou, ParseService.drive via /parse, ...):
    // caller param -> in-memory search cache -> persisted Share.title. A known title is
    // persisted so a later history re-entry (cache expired / restart) recovers it.
    // Returns null when the title is unknown (caller then falls back to the storage
    // folder name).
    public String resolveShareTitle(String link, String title) {
        String known = StringUtils.defaultIfBlank(title, shareTitleCache.getIfPresent(link));
        if (StringUtils.isNotBlank(known)) {
            saveShareTitle(link, known);
            return known;
        }
        return findShareTitle(link);
    }

    private boolean isOfflineDownloadLink(String link) {
        String value = StringUtils.lowerCase(link);
        return value.startsWith("magnet:") || value.startsWith("ed2k:");
    }

    public Share create(Share share) {
        aListLocalService.validateAListStatus();
        fixStrmConfig(share);
        validate(share);
        parseShare(share);
        fixFolderId(share);

        try {
            String token = accountService.login();
            int id;
            if (environment.acceptsProfiles(Profiles.of("docker"))) {
                id = aListLocalService.getNextStorageId();
            } else {
                id = shareId.getAndIncrement();
            }
            share.setId(id);

            share.setPath(Storage.getMountPath(share));
            saveStorage(share, true);

            shareRepository.save(share);

            String error = enableStorageAwaitingSnapshot(share.getId(), token);
            share.setError(error);
            if (appProperties.isCleanInvalidShares() && invalid(error)) {
                shareRepository.delete(share);
                deleteStorage(share.getId(), token);
            }
        } catch (Exception e) {
            log.warn("", e);
            throw new BadRequestException(e);
        }
        return share;
    }

    public Share update(Integer id, Share share) {
        aListLocalService.validateAListStatus();
        fixStrmConfig(share);
        validate(share);
        parseShare(share);
        fixFolderId(share);

        share.setPath(Storage.getMountPath(share));

        share.setId(id);
        share.setTemp(false);
        shareRepository.save(share);

        String token = accountService.login();
        try {
            deleteStorage(id, token);
            saveStorage(share, true);
            enableStorage(id, token);
        } catch (Exception e) {
            throw new BadRequestException(e);
        }
        return share;
    }

    private void validate(Share share) {
        if (StringUtils.isBlank(share.getPath())) {
            throw new BadRequestException("挂载路径不能为空");
        }
        if (share.getPath().equals("/")) {
            throw new BadRequestException("挂载路径不能为/");
        }
//        if (share.getPath().contains(" ")) {
//            throw new BadRequestException("挂载路径不能包含空格");
//        }

        // STRM 和本地存储类型不需要 shareId
        if (share.getType() != 4 && share.getType() != 11) {
            if (StringUtils.isBlank(share.getShareId())) {
                throw new BadRequestException("分享ID不能为空");
            }
        }

        // STRM 类型使用 cookie 字段存储配置 JSON
        if (share.getType() == 11) {
            if (StringUtils.isBlank(share.getCookie())) {
                throw new BadRequestException("STRM配置不能为空");
            }
            try {
                // 验证 JSON 格式
                objectMapper.readTree(share.getCookie());
            } catch (Exception e) {
                throw new BadRequestException("STRM配置格式错误", e);
            }
        }

        if (share.getCookie() != null) {
            share.setCookie(share.getCookie().trim());
        }
    }

    private void fixStrmConfig(Share share) {
        if (share.getType() != 11) {
            return;
        }

        try {
            JsonNode config = null;
            if (share.getStrmConfig() != null) {
                config = objectMapper.valueToTree(share.getStrmConfig());
            } else if (StringUtils.isNotBlank(share.getCookie())) {
                config = objectMapper.readTree(share.getCookie());
            }

            if (config == null) {
                return;
            }

            if (isAListLoginEnabled() && config instanceof ObjectNode objectNode) {
                objectNode.put("withSign", true);
            }
            share.setCookie(objectMapper.writeValueAsString(config));
        } catch (Exception e) {
            log.warn("解析STRM配置失败", e);
        }
    }

    private boolean isAListLoginEnabled() {
        return settingRepository.findById(ALIST_LOGIN)
                .map(Setting::getValue)
                .orElse("")
                .equals("true");
    }

    private static void fixFolderId(Share share) {
        // STRM 类型使用 cookie 字段存储配置，folderId 不需要修正
        if (share.getType() == 11) {
            return;
        }

        if (StringUtils.isBlank(share.getFolderId())) {
            if (share.getType() == 3 || share.getType() == 5 || share.getType() == 7) {
                share.setFolderId("0");
            } else if (share.getType() == 0) {
                share.setFolderId("root");
            } else if (share.getType() == 4) {
                share.setFolderId("/");
            }
        } else if ("root".equals(share.getFolderId())) {
            if ((share.getType() == 1 || share.getType() == 2 || share.getType() == 9)) {
                share.setFolderId("");
            } else if (share.getType() == 3 || share.getType() == 5 || share.getType() == 7 || share.getType() == 8) {
                share.setFolderId("0");
            } else if (share.getType() == 10) {
                share.setFolderId("/");
            }
        }
    }

    public String enableStorage(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<Map> response = restTemplate.exchange("/api/admin/storage/enable?id=" + id, HttpMethod.POST, entity, Map.class);
        log.info("enable storage response: {}", response.getBody());
        int code = (int) response.getBody().get("code");
        if (code >= 400) {
            return (String) response.getBody().get("message");
        } else {
            return null;
        }
    }

    /** 115 新建分享是快照语义:建完立刻挂载(追剧自有分享首批/补批)时,服务端可能尚未生成完快照,
     * enable(init 即列分享根目录)必报「正在生成文件快照」。该态秒级自愈,按退避重试等就绪;
     * 其它错误原样返回。重试节奏抽成方法供测试替换(免真实 sleep)。 */
    private static final long[] SNAPSHOT_RETRY_DELAYS_MILLIS = {3_000, 5_000, 10_000, 20_000, 30_000};

    static boolean isSnapshotPending(String error) {
        return error != null && error.contains("正在生成文件快照");
    }

    long[] snapshotRetryDelayMillis() {
        return SNAPSHOT_RETRY_DELAYS_MILLIS;
    }

    String enableStorageAwaitingSnapshot(Integer id, String token) {
        String error = enableStorage(id, token);
        long[] delays = snapshotRetryDelayMillis();
        for (int i = 0; isSnapshotPending(error) && i < delays.length; i++) {
            log.warn("storage {} enable blocked by pending share snapshot, retry {}/{} in {}ms: {}",
                    id, i + 1, delays.length, delays[i], error);
            try {
                Thread.sleep(delays[i]);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            error = enableStorage(id, token);
        }
        return error;
    }

    public void deleteShares(List<Integer> ids) {
        aListLocalService.validateAListStatus();
        for (Integer id : ids) {
            try {
                // 先清 AList 侧再删本地行:AList 调用失败时本地行保留,可重试;反序在 AList 失败时留下无句柄的孤儿 storage
                String token = accountService.login();
                deleteStorage(id, token);
                shareRepository.deleteById(id);
            } catch (Exception e) {
                log.warn("delete share {} failed: {}", id, e.getMessage());
            }
        }
    }

    public void deleteShare(Integer id) {
        aListLocalService.validateAListStatus();
        // 先清 AList 侧再删本地行:AList 调用失败时本地行保留,删除可重试(重删已消失的 storage 无副作用)
        String token = accountService.login();
        deleteStorage(id, token);
        shareRepository.deleteById(id);
    }

    public int deleteShares(String drive) {
        Integer type = DriveId.toTypeOrNull(drive);
        List<Share> shares = type != null ? shareRepository.findByType(type) : shareRepository.findAll();
        List<Share> removable = shares;
        if (aListLocalService.getStatus() != 0) {
            // AList 在运行:逐条先清 AList 侧,失败的保留本地行待重试,只删已清理的
            String token = accountService.login();
            removable = new ArrayList<>(shares.size());
            for (Share share : shares) {
                try {
                    deleteStorage(share.getId(), token);
                    removable.add(share);
                } catch (Exception e) {
                    log.warn("delete storage {} failed, keep share row: {}", share.getId(), e.getMessage());
                }
            }
        }
        shareRepository.deleteAll(removable);
        log.info("delete {} shares type: {}", removable.size(), type);
        return removable.size();
    }

    public void deleteStorage(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<String> response = restTemplate.exchange("/api/admin/storage/delete?id=" + id, HttpMethod.POST, entity, String.class);
        log.info("delete storage response: {}", response.getBody());
    }

    public JsonNode listStorages(Pageable pageable) {
        aListLocalService.validateAListStatus();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, accountService.login());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(null, headers);
        ResponseEntity<JsonNode> response = restTemplate.exchange("/api/admin/storage/failed?page=" + pageable.getPageNumber() + "&per_page=" + pageable.getPageSize(), HttpMethod.GET, entity, JsonNode.class);
        return response.getBody();
    }

    /** 路径归属存储的驱动名(追剧手动路径资源标注盘线路);找不到返回 null,不校验 AList 状态(尽力而为)。 */
    public String findStorageDriverByPath(String path) {
        try {
            return aListLocalService.findStorageDriverByPath(path);
        } catch (Exception e) {
            log.warn("find storage driver by path failed: {}", e.getMessage());
            return null;
        }
    }

    public void validateStorages() {
        aListLocalService.validateAListStatus();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, accountService.login());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(null, headers);
        ResponseEntity<JsonNode> response = restTemplate.exchange("/api/admin/storage/failed", HttpMethod.POST, entity, JsonNode.class);
    }

    public int cleanStorages() {
        int count = 0;
        int size = 500;
        int retry = 1;
        while (retry++ < 10) {
            Pageable pageable = PageRequest.of(1, size);
            JsonNode result = listStorages(pageable);
            JsonNode content = result.get("data").get("content");
            if (content instanceof ArrayNode) {
                for (int i = 0; i < content.size(); i++) {
                    JsonNode item = content.get(i);
                    String status = item.get("status").asText();
                    if (invalid(status)) {
                        int id = item.get("id").asInt();
                        String path = item.get("mount_path").asText();
                        // 追剧订阅的固定挂载:失效不删,由订阅巡检换源(重挂同一 mount_path),删了会断播放历史
                        if (path.startsWith(Constants.SUBSCRIPTION_MOUNT_ROOT)) {
                            log.info("skip subscription share (auto re-source by media subscription check): {} {}", id, path);
                            continue;
                        }
                        log.warn("delete invalid share: {} {} reason: {}", id, path, status);
                        deleteShare(id);
                        count++;
                    }
                }
                if (content.size() < size) {
                    break;
                }
            }
        }
        return count;
    }

    private static boolean invalid(String status) {
        if (status == null) {
            return false;
        }
        return status.contains("分享码错误或者分享地址错误")
                || status.contains("share_link is forbidden")
                || status.contains("share_link is expired")
                || status.contains("share_link is cancelled by the creator")
                || status.contains("share_link cannot be found")
                || status.contains("share_pwd is not valid")
                || status.contains("guest missing pwd_id or stoken")
                || status.contains("获取天翼网盘分享信息为空")
                || status.contains("文件涉及违规内容")
                || status.contains("分享者用户封禁链接查看受限")
                || status.contains("链接已失效")
                || status.contains("分享地址已失效")
                || status.contains("好友已取消了分享")
                || status.contains("分享已取消")
                || status.contains("分享不存在")
                || status.contains("文件不存在")
                || status.contains("文件没有被分享")
                || status.contains("分享无法访问")
                ;
    }

    public Response reloadStorage(Integer id) {
        aListLocalService.validateAListStatus();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, accountService.login());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(null, headers);
        ResponseEntity<Response> response = restTemplate.exchange("/api/admin/storage/reload?id=" + id, HttpMethod.POST, entity, Response.class);
        log.debug("reload storage {}: {}", id, response.getBody());
        return response.getBody();
    }

    public StorageReloadProgress getReloadAllProgress() {
        return reloadProgress;
    }

    public StorageReloadProgress startReloadAllStorages(long intervalMs) {
        if (intervalMs < 0 || intervalMs > 600_000) {
            throw new BadRequestException("间隔必须在 0-600000 毫秒之间");
        }
        if (!reloadAllRunning.compareAndSet(false, true)) {
            throw new BadRequestException("批量重载正在进行中");
        }
        reloadAllCancelled = false;
        // 进度在启动线程同步初始化:后台线程被调度前查询方就能看到 running=true,不会误判"已完成";
        // running=true 必须最后置位,否则并发查询会看到新任务叠加上一轮残留计数
        reloadProgress.setCancelled(false);
        reloadProgress.setTotal(0);
        reloadProgress.setProcessed(0);
        reloadProgress.setSuccess(0);
        reloadProgress.setFailed(0);
        reloadProgress.setThrottled(0);
        reloadProgress.setThrottledDrivers(Set.of());
        reloadProgress.setError(null);
        reloadProgress.setInterval(intervalMs);
        reloadProgress.setStartedTime(System.currentTimeMillis());
        reloadProgress.setFinishedTime(0);
        reloadProgress.setRunning(true);
        Thread thread = new Thread(() -> {
            try {
                doReloadAllStorages(intervalMs);
            } catch (Exception e) {
                // doReloadAllStorages 内部不总揽异常,逃逸到这里必须收尾进度,
                // 否则 running 永久 true、前端轮询不停
                log.error("reload all storages crashed", e);
                reloadProgress.setError("批量重载异常中断: " + e.getMessage());
                finishReloadAll();
            } finally {
                reloadAllRunning.set(false);
            }
        }, "storage-reload-all");
        thread.start();
        return reloadProgress;
    }

    public StorageReloadProgress cancelReloadAllStorages() {
        if (reloadAllRunning.get()) {
            // 纯协作取消,不 interrupt:重载线程全程在读写 H2,而 JDK 对 NIO FileChannel 上的
            // interrupt 是异步关闭 channel(ClosedByInterruptException) → H2 全库 panic 关闭。
            // 循环每条目检查 reloadAllCancelled,当前条目靠 HTTP 超时兜底自然结束后即退出。
            reloadAllCancelled = true;
            log.info("cancel reload all storages requested");
        }
        return reloadProgress;
    }

    void doReloadAllStorages(long intervalMs) {
        List<FailedStorageRef> storages;
        try {
            storages = collectFailedStorages();
        } catch (Exception e) {
            log.warn("collect failed storages failed", e);
            reloadProgress.setError("获取失效资源列表失败: " + e.getMessage());
            finishReloadAll();
            return;
        }

        reloadProgress.setTotal(storages.size());
        log.info("reload all storages begin: {} items, interval {}ms", storages.size(), intervalMs);

        // 某网盘触发风控说明该盘在风控窗口内,继续请求必然失败且可能加重风控:
        // 记下驱动名,后续同盘条目直接跳过(不请求),其他网盘正常处理
        Set<String> throttledDrivers = new HashSet<>();
        boolean first = true;
        for (FailedStorageRef storage : storages) {
            if (reloadAllCancelled) {
                log.info("reload all storages cancelled at {}/{}", reloadProgress.getProcessed(), storages.size());
                break;
            }
            if (storage.driver() != null && throttledDrivers.contains(storage.driver())) {
                reloadProgress.setThrottled(reloadProgress.getThrottled() + 1);
                reloadProgress.setProcessed(reloadProgress.getSuccess() + reloadProgress.getFailed() + reloadProgress.getThrottled());
                continue;
            }
            if (!first && intervalMs > 0) {
                // 取消是纯协作不打断(防 interrupt 恰逢 H2 NIO 读页炸全库),节流等待须分片
                // 轮询取消标志 —— 整段 Thread.sleep(intervalMs) 会把取消响应拖到睡满为止
                long deadline = System.currentTimeMillis() + intervalMs;
                try {
                    long remain;
                    while (!reloadAllCancelled && (remain = deadline - System.currentTimeMillis()) > 0) {
                        Thread.sleep(Math.min(1000, remain));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            first = false;
            boolean ok = false;
            String errorText = null;
            try {
                Response response = reloadStorage(storage.id());
                if (response != null && response.getCode() != null && response.getCode() == 200) {
                    ok = true;
                } else {
                    errorText = response == null ? "empty response" : response.getMessage();
                }
            } catch (Exception e) {
                if (reloadAllCancelled) {
                    break;
                }
                errorText = e.getMessage();
            }
            if (ok) {
                reloadProgress.setSuccess(reloadProgress.getSuccess() + 1);
            } else if (isThrottledReload(errorText)) {
                log.warn("reload storage {} throttled ({}): {}, skip remaining storages of this driver",
                        storage.id(), storage.driver(), errorText);
                if (storage.driver() != null) {
                    throttledDrivers.add(storage.driver());
                    reloadProgress.setThrottledDrivers(Set.copyOf(throttledDrivers));
                }
                reloadProgress.setThrottled(reloadProgress.getThrottled() + 1);
            } else {
                log.warn("reload storage {} failed: {}", storage.id(), errorText);
                reloadProgress.setFailed(reloadProgress.getFailed() + 1);
            }
            reloadProgress.setProcessed(reloadProgress.getSuccess() + reloadProgress.getFailed() + reloadProgress.getThrottled());
        }
        if (reloadAllCancelled) {
            reloadProgress.setCancelled(true);
        }
        finishReloadAll();
        log.info("reload all storages end: total {} success {} failed {} throttled {} cancelled {}",
                reloadProgress.getTotal(), reloadProgress.getSuccess(), reloadProgress.getFailed(),
                reloadProgress.getThrottled(), reloadProgress.isCancelled());
    }

    private boolean isThrottledReload(String message) {
        return message != null && RELOAD_THROTTLED.matcher(message).find();
    }

    private void finishReloadAll() {
        reloadProgress.setRunning(false);
        reloadProgress.setFinishedTime(System.currentTimeMillis());
    }

    List<FailedStorageRef> collectFailedStorages() {
        List<FailedStorageRef> storages = new ArrayList<>();
        // AList 侧页码从 1 开始,cleanStorages 的 PageRequest.of(1, size) 同口径
        for (int page = 1; ; page++) {
            JsonNode result = listStorages(PageRequest.of(page, RELOAD_ALL_PAGE_SIZE));
            JsonNode content = result == null ? null : result.get("data").get("content");
            if (!(content instanceof ArrayNode array)) {
                break;
            }
            for (JsonNode item : array) {
                JsonNode driver = item.get("driver");
                storages.add(new FailedStorageRef(item.get("id").asInt(),
                        driver == null ? null : driver.asText()));
            }
            if (array.size() < RELOAD_ALL_PAGE_SIZE) {
                break;
            }
        }
        return storages;
    }

    private List<Share> loadLatestShare() {
        List<Share> shares = new ArrayList<>();
        if (!environment.matchesProfiles("xiaoya")) {
            return shares;
        }

        int id = offset;
        try {
            var resource = new ClassPathResource("shares.txt");
            String lines = resource.getContentAsString(StandardCharsets.UTF_8);
            for (String line : lines.split("\n")) {
                Share share = importShare(line, id++);
                if (share != null) {
                    shares.add(share);
                }
            }
        } catch (IOException e) {
            log.warn("load shares.txt failed", e);
        }

        if (driverAccountService.countByType(DriverType.PAN115) > 0) {
            log.debug("load 115_shares.txt");
            try {
                var resource = new ClassPathResource("115_shares.txt");
                String lines = resource.getContentAsString(StandardCharsets.UTF_8);
                for (String line : lines.split("\n")) {
                    Share share = importShare(line, id++);
                    if (share != null) {
                        shares.add(share);
                    }
                }
            } catch (IOException e) {
                log.warn("load 115_shares.txt failed", e);
            }
            metaRepository.enableByTid(8);
        } else {
            log.info("disable 115 shares data");
            metaRepository.disableByTid(8);
        }

        log.info("load {} shares", shares.size());
        return shares;
    }

    private Share importShare(String line, int id) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length > 1) {
            try {
                Share share = new Share();
                share.setId(id);
                share.setPath(parts[0]);
                String[] sid = parts[1].split(":", 2);
                if (sid.length > 1) {
                    share.setType(DriveId.toType(sid[0]));
                    share.setShareId(sid[1]);
                } else {
                    share.setType(0);
                    share.setShareId(sid[0]);
                }
                if (parts.length > 2) {
                    share.setFolderId(parts[2]);
                }
                if (parts.length > 3) {
                    share.setPassword(parts[3]);
                }
                return shareRepository.save(share);
            } catch (Exception e) {
                log.warn("{}", e.getMessage());
            }
        }
        return null;
    }

}
