package cn.har01d.alist_tvbox.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import cn.har01d.alist_tvbox.auth.TokenFilter;
import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.domain.DriverType;
import cn.har01d.alist_tvbox.domain.Role;
import cn.har01d.alist_tvbox.dto.ClientSyncRule;
import cn.har01d.alist_tvbox.dto.DanmakuConfig;
import cn.har01d.alist_tvbox.dto.MediaSubscriptionPoolFilter;
import cn.har01d.alist_tvbox.dto.SearchSetting;
import cn.har01d.alist_tvbox.dto.backup.BackupRestoreMode;
import cn.har01d.alist_tvbox.dto.backup.BackupRestoreResponse;
import cn.har01d.alist_tvbox.entity.DriverAccountRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.service.backup.DatabaseBackupService;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.IdUtils;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
public class SettingService {
    private final JdbcTemplate jdbcTemplate;
    private final Environment environment;
    private final AppProperties appProperties;
    private final AListLocalService aListLocalService;
    private final TokenFilter tokenFilter;
    private final SettingRepository settingRepository;
    private final DriverAccountRepository driverAccountRepository;
    private final ObjectMapper objectMapper;
    private final GitHubProxyService gitHubProxyService;
    private final DatabaseBackupService databaseBackupService;

    public SettingService(JdbcTemplate jdbcTemplate,
                          Environment environment,
                          AppProperties appProperties,
                          AListLocalService aListLocalService,
                          TokenFilter tokenFilter,
                          SettingRepository settingRepository,
                          DriverAccountRepository driverAccountRepository,
                          ObjectMapper objectMapper,
                          GitHubProxyService gitHubProxyService,
                          DatabaseBackupService databaseBackupService) {
        this.jdbcTemplate = jdbcTemplate;
        this.environment = environment;
        this.appProperties = appProperties;
        this.aListLocalService = aListLocalService;
        this.tokenFilter = tokenFilter;
        this.settingRepository = settingRepository;
        this.driverAccountRepository = driverAccountRepository;
        this.objectMapper = objectMapper;
        this.gitHubProxyService = gitHubProxyService;
        this.databaseBackupService = databaseBackupService;
    }

    @PostConstruct
    public void setup() {
        settingRepository.save(new Setting("install_mode", environment.getProperty("INSTALL", "xiaoya")));
        appProperties.setMerge(settingRepository.findById("merge_site_source").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setHeartbeat(settingRepository.findById("bilibili_heartbeat").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setActionSeparateLine(settingRepository.findById("bilibili_action_separate_line").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setSupportDash(settingRepository.findById("bilibili_dash").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setReplaceAliToken(settingRepository.findById("replace_ali_token").map(Setting::getValue).orElse("").equals("true"));
        // 默认开:仅显式 "false" 关闭(存量行为不变;行级出厂默认见 ClientSyncRule)
        appProperties.setClientCookieSync(!settingRepository.findById("client_cookie_sync").map(Setting::getValue).orElse("").equals("false"));
        appProperties.setClientCookieScope(parseClientCookieScope(settingRepository.findById("client_cookie_scope").map(Setting::getValue).orElse("")));
        appProperties.setEnableHttps(settingRepository.findById("enable_https").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setCleanInvalidShares(settingRepository.findById("clean_invalid_shares").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setEnabledToken(settingRepository.findById(Constants.ENABLED_TOKEN).map(Setting::getValue).orElse("").equals("true"));
        appProperties.setPlaybackSyncEnabled(settingRepository.findById("playback_sync_enabled")
                .map(Setting::getValue).orElse("").equals("true"));
        appProperties.setPlaybackSyncScope(settingRepository.findById("playback_sync_scope")
                .map(Setting::getValue).filter(StringUtils::isNotBlank).orElse("token"));
        appProperties.setMix(!settingRepository.findById("mix_site_source").map(Setting::getValue).orElse("").equals("false"));
        appProperties.setLiveHotMode(normalizeLiveHotMode(settingRepository.findById("live_hot_mode").map(Setting::getValue).orElse(null)));
        // 未配置过时保留 AppProperties 默认值(默认隐藏花椒,见其注释);配置存在则完全以用户值为准
        settingRepository.findById("live_hidden_platforms")
                .ifPresent(s -> appProperties.setLiveHiddenPlatforms(parseList(s.getValue())));
        appProperties.setLivePlatformOrder(parseList(settingRepository.findById("live_platform_order").map(Setting::getValue).orElse("")));
        appProperties.setLiveProxyMode(normalizeLiveProxyMode(settingRepository.findById("live_proxy_mode").map(Setting::getValue).orElse(null)));
        // T4:总开关默认开(仅显式 "false" 关闭);代理策略坏值回落 all;仅独立地址默认关(显式 "true" 开)
        appProperties.setT4Enabled(!settingRepository.findById(Constants.T4_ENABLED).map(Setting::getValue).orElse("").equals("false"));
        appProperties.setT4ProxyMode("direct".equals(settingRepository.findById(Constants.T4_PROXY_MODE).map(Setting::getValue).orElse("")) ? "direct" : "all");
        appProperties.setT4StandaloneOnly(settingRepository.findById(Constants.T4_STANDALONE_ONLY).map(Setting::getValue).orElse("").equals("true"));
        // 详情增强默认关(显式 "true" 开);优先级坏值回落 douban
        appProperties.setT4DetailEnhance(settingRepository.findById(Constants.T4_DETAIL_ENHANCE).map(Setting::getValue).orElse("").equals("true"));
        appProperties.setT4EnhancePriority("tmdb".equals(settingRepository.findById(Constants.T4_ENHANCE_PRIORITY).map(Setting::getValue).orElse("")) ? "tmdb" : "douban");
        // 猫影视 T4 桥默认开(仅显式 "false" 关闭)
        appProperties.setCatT4Enabled(!settingRepository.findById(Constants.CAT_T4_ENABLED).map(Setting::getValue).orElse("").equals("false"));
        appProperties.setSearchable(!settingRepository.findById("bilibili_searchable").map(Setting::getValue).orElse("").equals("false"));
        appProperties.setTgSearch(settingRepository.findById("tg_search").map(Setting::getValue).orElse(""));
        appProperties.setTgSearchApiKey(settingRepository.findById("tg_search_api_key").map(Setting::getValue).orElse(""));
        appProperties.setPanCheckUrl(settingRepository.findById("pan_check_url").map(Setting::getValue).orElse(""));
        appProperties.setPanCheckTimeoutMs(settingRepository.findById("pan_check_timeout_ms").map(Setting::getValue)
                .filter(StringUtils::isNotBlank).map(v -> parseIntOrNull("pan_check_timeout_ms", v)).orElse(null));
        appProperties.setPanSouUrl(settingRepository.findById("pan_sou_url").map(Setting::getValue).orElse(""));
        appProperties.setPanSouSource(settingRepository.findById("pan_sou_source").map(Setting::getValue).orElse("all"));
        appProperties.setPanSouChannels(settingRepository.findById("pan_sou_channels").map(Setting::getValue).map(this::normalizePanSouChannels).orElse("custom"));
        appProperties.setPanSouUsername(settingRepository.findById("pan_sou_username").map(Setting::getValue).orElse(""));
        appProperties.setPanSouPassword(settingRepository.findById("pan_sou_password").map(Setting::getValue).orElse(""));
        appProperties.setPanSouLinkCheckEnabled(settingRepository.findById("pan_sou_link_check_enabled").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setPanSouLinkCheckMaxCount(settingRepository.findById("pan_sou_link_check_max_count").map(Setting::getValue).map(v -> parseIntOrDefault("pan_sou_link_check_max_count", v, 300)).orElse(300));
        appProperties.setPanSouLinkCheckTypes(parseList(settingRepository.findById("pan_sou_link_check_types").map(Setting::getValue).orElse("")));
        appProperties.setPanSouConc(settingRepository.findById("pan_sou_conc").map(Setting::getValue)
                .filter(StringUtils::isNotBlank).map(v -> parseIntOrNull("pan_sou_conc", v)).orElse(null));
        appProperties.setPanSouRefresh(settingRepository.findById("pan_sou_refresh").map(Setting::getValue).orElse("").equals("true"));
        appProperties.setPanSouRes(settingRepository.findById("pan_sou_res").map(Setting::getValue).filter(StringUtils::isNotBlank).orElse("merge"));
        appProperties.setPanSouFilterInclude(parseList(settingRepository.findById("pan_sou_filter_include").map(Setting::getValue).orElse("")));
        appProperties.setPanSouFilterExclude(parseList(settingRepository.findById("pan_sou_filter_exclude").map(Setting::getValue).orElse("")));
        appProperties.setTgSortField(settingRepository.findById("tg_sort_field").map(Setting::getValue).orElse("time"));
        appProperties.setTempShareExpiration(settingRepository.findById("temp_share_expiration").map(Setting::getValue).map(v -> parseIntOrDefault("temp_share_expiration", v, 72)).orElse(72));
        appProperties.setValidateSharesInterval(settingRepository.findById("validateSharesInterval").map(Setting::getValue).map(v -> parseIntOrDefault("validateSharesInterval", v, 4)).orElse(4));
        appProperties.setLocalProxyConfig(loadLocalProxyConfig());
        appProperties.setDanmakuConfig(loadDanmakuConfig());
        appProperties.setQns(settingRepository.findById("bilibili_qn").map(Setting::getValue).map(e -> e.split(",")).map(Arrays::asList).orElse(List.of()));
        settingRepository.findById("debug_log").ifPresent(this::setLogLevel);
        settingRepository.findById("user_agent").ifPresent(e -> appProperties.setUserAgent(e.getValue()));
        settingRepository.findById("panSouPlugins").ifPresent(e -> appProperties.setPanSouPlugins(Arrays.asList(e.getValue().split(","))));
        String value = settingRepository.findById("tg_drivers").map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(value)) {
            settingRepository.save(new Setting("tg_drivers", String.join(",", appProperties.getTgDrivers())));
        } else {
            appProperties.setTgDrivers(Arrays.asList(value.split(",")));
        }
        value = settingRepository.findById("tgDriverOrder").map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(value)) {
            List<String> orders = new ArrayList<>(appProperties.getTgDrivers());
            for (int i = 0; i < appProperties.getTgDriverOrder().size(); i++) {
                if (i != 4 && !orders.contains(String.valueOf(i))) {
                    orders.add(String.valueOf(i));
                }
            }
            appProperties.setTgDriverOrder(orders);
            settingRepository.save(new Setting("tgDriverOrder", String.join(",", orders)));
        } else {
            appProperties.setTgDriverOrder(normalizeTgDrivers(value));
        }
        value = settingRepository.findById("tg_timeout").map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(value)) {
            settingRepository.save(new Setting("tg_timeout", String.valueOf(appProperties.getTgTimeout())));
        } else {
            appProperties.setTgTimeout(parseIntOrDefault("tg_timeout", value, appProperties.getTgTimeout()));
        }
        value = settingRepository.findById("search_excluded_paths").map(Setting::getValue).orElse("");
        String old = "/电视剧/韩国,/电视剧/英国,/电视剧/港台,/电视剧/泰剧,/电视剧/欧美,/电视剧/日本,/电视剧/新加坡,/电视剧/中国/七米蓝";
        if (StringUtils.isBlank(value) || value.equals(old)) {
            value = "/电视剧/韩国,/电视剧/英国,/电视剧/港台,/电视剧/泰剧,/电视剧/欧美,/电视剧/日本,/电视剧/新加坡,/电视剧/俄罗斯/,/电视剧/法国/,/电视剧/德国/,/电视剧/中国/七米蓝";
            settingRepository.save(new Setting("search_excluded_paths", value));
        }
        appProperties.setExcludedPaths(Arrays.asList(value.split(",")));
        value = settingRepository.findById("system_id").map(Setting::getValue).orElse("");
        if (StringUtils.isBlank(value)) {
            value = UUID.randomUUID().toString();
            settingRepository.save(new Setting("system_id", value));
        }
        if (!settingRepository.existsById("api_key")) {
            generateApiKey();
        }
        Utils.setTrustedProxies(Arrays.stream(settingRepository.findById("trusted_proxies").map(Setting::getValue).orElse("").split(","))
                .map(String::trim).filter(StringUtils::isNotBlank).collect(Collectors.toSet()));
        initBasicAuthCredentials();
        appProperties.setSystemId(value);
        log.info("system id: {}", value);
    }

    /** 启动装配用:脏配置回退默认值并告警 —— 单条配置写坏不该 brick 整个启动(启动失败连修复入口都没有)。 */
    private int parseIntOrDefault(String key, String value, int defaultValue) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            log.warn("setting {} has invalid number '{}', fallback to {}", key, value, defaultValue);
            return defaultValue;
        }
    }

    private Integer parseIntOrNull(String key, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            log.warn("setting {} has invalid number '{}', ignored", key, value);
            return null;
        }
    }

    /** 配置更新用:非数字直接 400,不落库不 500。 */
    private int requireInt(String key, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException("配置 " + key + " 必须是数字: " + value);
        }
    }

    /** 空白返回空列表而非 null:调用方有 String.join(",", ...) 直接消费,null 会 NPE(live 平台管理空保存,#1083)。 */
    private List<String> parseList(String value) {
        if (StringUtils.isBlank(value)) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(StringUtils::isNotBlank).toList();
    }

    public String generateApiKey() {
        String apiKey = UUID.randomUUID().toString().replace("-", "");
        log.debug("generate api key: {}", Utils.mask(apiKey));
        settingRepository.save(new Setting("api_key", apiKey));
        tokenFilter.setApiKey(apiKey);
        return apiKey;
    }

    public void initBasicAuthCredentials() {
        String username = settingRepository.findById(Constants.BASIC_AUTH_USERNAME).map(Setting::getValue).orElse("");
        String password = settingRepository.findById(Constants.BASIC_AUTH_PASSWORD).map(Setting::getValue).orElse("");
        if (username.isEmpty() || password.isEmpty()) {
            username = IdUtils.generate(8);
            password = IdUtils.generate(16);
            settingRepository.save(new Setting(Constants.BASIC_AUTH_USERNAME, username));
            settingRepository.save(new Setting(Constants.BASIC_AUTH_PASSWORD, password));
            log.info("generated basic auth credentials (username={})", username);
        }
        tokenFilter.setBasicAuthCredentials(encodeBasicAuthHeader(username, password));
    }

    public Map<String, String> getBasicAuthCredentials() {
        String username = settingRepository.findById(Constants.BASIC_AUTH_USERNAME).map(Setting::getValue).orElse("");
        String password = settingRepository.findById(Constants.BASIC_AUTH_PASSWORD).map(Setting::getValue).orElse("");
        return Map.of("username", username, "password", password);
    }

    public Map<String, String> regenerateBasicAuthCredentials() {
        String username = IdUtils.generate(8);
        String password = IdUtils.generate(16);
        settingRepository.save(new Setting(Constants.BASIC_AUTH_USERNAME, username));
        settingRepository.save(new Setting(Constants.BASIC_AUTH_PASSWORD, password));
        tokenFilter.setBasicAuthCredentials(encodeBasicAuthHeader(username, password));
        log.info("regenerated basic auth credentials (username={})", username);
        return Map.of("username", username, "password", password);
    }

    private static String encodeBasicAuthHeader(String username, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    public FileSystemResource exportDatabase() throws IOException {
        File out = backupDatabase();
        if (out == null) {
            throw new IOException("备份数据库失败");
        }
        return new FileSystemResource(out);
    }

    public FileSystemResource exportJsonDatabase() throws Exception {
        return new FileSystemResource(databaseBackupService.exportBackupZip());
    }

    public BackupRestoreResponse importJsonDatabase(org.springframework.web.multipart.MultipartFile file,
                                                    BackupRestoreMode mode) throws Exception {
        Path temp = Files.createTempFile("database-json-upload-", ".zip");
        try {
            file.transferTo(temp);
            return databaseBackupService.restoreBackupZip(temp.toFile(), mode);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Scheduled(cron = "0 0 6 * * *")
    public synchronized File backupDatabase() {
        if (environment.matchesProfiles("mysql")) {
            return null;
        }

        // MOVIE/META/ALIAS 有意排除(豆瓣数据走 diff 增量链路,全量导出会让备份巨大;恢复端由
        // FlywayRepairConfig 补建空表)。FLYWAY_SCHEMA_HISTORY 必须随备份走:恢复出的库若没有
        // 迁移历史,baseline-on-migrate 会把库打到版本 1 并在已演进的结构上重放 V2+,启动必炸
        // ——即 database.zip 反复删库重建却恢复不生效的根因。
        Set<String> blacklist = Set.of(
                "META",
                "MOVIE",
                "ALIAS",
                "INFORMATION_SCHEMA"
        );

        try {
            List<String> tables = listTables();
            log.debug("tables: {}  blacklist: {}", tables, blacklist);

            // 标识符必须加引号：H2 未加引号的标识符折叠为大写，而 Flyway 11 的历史表是带引号小写
            // (flyway_schema_history) 存储的，裸写会被解析成 FLYWAY_SCHEMA_HISTORY 而报表不存在。
            // SHOW TABLES 返回的就是精确存储名，逐个加引号后按原名精确匹配，对大写业务表无影响。
            String tableList = tables.stream()
                    .filter(t -> blacklist.stream().noneMatch(b -> b.equalsIgnoreCase(t)))
                    .map(t -> "\"" + t.replace("\"", "\"\"") + "\"")
                    .collect(Collectors.joining(", "));

            log.info("backup database tables: {}", tableList);
            // 固定 /tmp/script.sql:定时与手动并发写同一路径产出交错损坏;且全库明文(含 basic-auth 密码)残留磁盘 —— 用随机临时文件并 finally 删除
            File sqlFile = Files.createTempFile("atv-backup-", ".sql").toFile();

            try {
                jdbcTemplate.execute("SCRIPT TO '" + sqlFile.getAbsolutePath() + "' TABLE " + tableList);

                File out = Utils.getDataPath(
                        "backup",
                        backupFilename("database-")
                ).toFile();

                try (FileOutputStream fos = new FileOutputStream(out);
                     ZipOutputStream zipOut = new ZipOutputStream(fos)) {
                    // 条目名必须固定为 script.sql:H2 RunScript 的 COMPRESSION ZIP 硬编码只认
                    // 这个名字(File not found: "script.sql in ..." 即条目名不符),此前用临时
                    // 文件名作条目导致 database.zip 恢复必然失败、init 反复删库重建。
                    Utils.zipFile(sqlFile, "script.sql", zipOut);
                }
                cleanBackups();
                return out;
            } finally {
                Files.deleteIfExists(sqlFile.toPath());
            }
        } catch (Exception e) {
            log.warn("backup database failed", e);
        }

        return null;
    }

    /**
     * Daily repository-based (database-independent) JSON backup, scheduled alongside the SQL backup.
     * Unlike {@link #backupDatabase()} this works on MySQL too – it exports through JPA repositories,
     * not H2's {@code SCRIPT TO}. Archive is written to {@code backup/database-json-<date>.zip} and
     * pruned by {@link #cleanBackups()}.
     */
    @Scheduled(cron = "0 30 6 * * *")
    public File backupJsonDatabase() {
        return backupJsonDatabase(false);
    }

    /**
     * On-demand JSON backup. {@code includeDouban=true} also exports the large movie/meta/alias tables
     * — used by the DB migration path so the target instance receives douban data. The daily scheduled
     * backup omits them to stay small.
     */
    public File backupJsonDatabase(boolean includeDouban) {
        try {
            File exported = databaseBackupService.exportBackupZip(includeDouban);
            File out = Utils.getDataPath("backup", backupFilename("database-json-")).toFile();
            Files.copy(exported.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (!exported.delete()) {
                exported.deleteOnExit();
            }
            log.info("JSON database backup saved to {}", out.getAbsolutePath());
            cleanBackups();
            return out;
        } catch (Exception e) {
            log.warn("JSON database backup failed", e);
        }
        return null;
    }

    private List<String> listTables() {
        return jdbcTemplate.query(
                "SHOW TABLES",
                (rs, rowNum) -> rs.getString(1)
        );
    }

    private static final Pattern DATE_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}-\\d{6}");

    /** 备份文件名时间戳：database[-json]-yyyy-MM-dd-HHmmss.zip。用 LocalDateTime.now() 取单一原子时刻，
     *  一天内多次备份（定时 + 立即）互不覆盖；cleanBackups 仍按日期保留 7 天。 */
    private static final DateTimeFormatter BACKUP_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss");

    private static String backupFilename(String prefix) {
        return prefix + LocalDateTime.now().format(BACKUP_FMT) + ".zip";
    }

    private void cleanBackups() {
        LocalDate day = LocalDate.now().minusDays(7);
        for (File file : Utils.listFiles(Utils.getDataPath("backup"), "zip")) {
            if (file.getName().startsWith("database-")) {
                try {
                    String name = file.getName().replace("database-", "").replace(".zip", "").replace("json-", "");
                    if (DATE_TIME.matcher(name).matches()) {
                        name = name.substring(0, "2026-06-16".length());
                    }
                    LocalDate date = LocalDate.parse(name);
                    if (date.isBefore(day)) {
                        file.delete();
                    }
                } catch (Exception e) {
                    log.warn("clean backup failed", e);
                }
            }
        }
    }

    public Map<String, String> findAll() {
        Map<String, String> map = settingRepository.findAll()
                .stream()
                .filter(e -> e.getName() != null && e.getValue() != null)
                .filter(e -> !USER_SETTING_ROW.matcher(e.getName()).matches())
                .collect(Collectors.toMap(Setting::getName, Setting::getValue));
        //map.remove("api_key");
        map.remove("bilibili_cookie");
        var authorities = SecurityContextHolder.getContext().getAuthentication().getAuthorities();
        if (!authorities.isEmpty() && authorities.iterator().next().getAuthority().equals(Role.USER.name())) {
            Map<String, String> settings = new HashMap<>();
            Set<String> keys = Set.of("alist_version", "app_version", "enabled_token", "search_excluded_paths",
                    "playback_sync_enabled", "danmaku_config");
            for (String key : keys) {
                settings.put(key, map.get(key));
            }
            settings.put("token", SecurityContextHolder.getContext().getAuthentication().getPrincipal().toString());
            return settings;
        }
        // 非 ADMIN(如 CLIENT)一律脱敏密钥类配置,避免泄漏 api_key、各 *_token/password/secret/cookie
        if (!isAdmin()) {
            map.keySet().removeIf(SettingService::isSecretKey);
        }
        return map;
    }

    public Setting get(String name) {
        Setting setting = settingRepository.findById(name).orElse(null);
        if (setting != null && isSecretKey(name)) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            // 仅在"已认证但非 ADMIN"时拒绝(防 CLIENT 经 /api/settings/{name} 绕过 findAll 脱敏);内部调用(无认证上下文)放行
            if (auth != null && !isAdmin()) {
                throw new BadRequestException("无权访问该配置");
            }
        }
        return setting;
    }

    private static boolean isAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> Role.ADMIN.name().equals(a.getAuthority()));
    }

    private static final Set<String> SECRET_SUFFIXES =
            Set.of("password", "secret", "api_key", "apikey", "token", "cookie", "refresh_token");

    private static boolean isSecretKey(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase();
        if (n.equals("api_key") || n.equals("token")) {
            return true;
        }
        for (String s : SECRET_SUFFIXES) {
            if (n.endsWith(s)) {
                return true;
            }
        }
        return n.contains("password") || n.contains("secret");
    }

    private String normalizeLiveHotMode(String value) {
        return "mix".equals(value) || "none".equals(value) ? value : "folder";
    }

    private String normalizeLiveProxyMode(String value) {
        // 默认直连优先(dual):未配置/非法值回落默认,显式配置"proxy"才全代理
        return "proxy".equals(value) ? "proxy" : "dual";
    }

    public Setting update(Setting setting) {
        if ("merge_site_source".equals(setting.getName())) {
            appProperties.setMerge("true".equals(setting.getValue()));
        }
        if ("bilibili_heartbeat".equals(setting.getName())) {
            appProperties.setHeartbeat("true".equals(setting.getValue()));
        }
        if ("bilibili_action_separate_line".equals(setting.getName())) {
            appProperties.setActionSeparateLine("true".equals(setting.getValue()));
        }
        if ("bilibili_searchable".equals(setting.getName())) {
            appProperties.setSearchable("true".equals(setting.getValue()));
        }
        if ("bilibili_dash".equals(setting.getName())) {
            appProperties.setSupportDash("true".equals(setting.getValue()));
        }
        if ("bilibili_qn".equals(setting.getName())) {
            appProperties.setQns(Arrays.asList(setting.getValue().split(",")));
        }
        if ("mix_site_source".equals(setting.getName())) {
            appProperties.setMix("true".equals(setting.getValue()));
        }
        if ("live_hot_mode".equals(setting.getName())) {
            setting.setValue(normalizeLiveHotMode(setting.getValue()));
            appProperties.setLiveHotMode(setting.getValue());
        }
        if ("live_hidden_platforms".equals(setting.getName())) {
            setting.setValue(String.join(",", parseList(setting.getValue())));
            appProperties.setLiveHiddenPlatforms(parseList(setting.getValue()));
        }
        if ("live_platform_order".equals(setting.getName())) {
            setting.setValue(String.join(",", parseList(setting.getValue())));
            appProperties.setLivePlatformOrder(parseList(setting.getValue()));
        }
        if ("live_proxy_mode".equals(setting.getName())) {
            setting.setValue(normalizeLiveProxyMode(setting.getValue()));
            appProperties.setLiveProxyMode(setting.getValue());
        }
        if (Constants.T4_ENABLED.equals(setting.getName())) {
            appProperties.setT4Enabled(!"false".equals(setting.getValue()));
        }
        if (Constants.T4_PROXY_MODE.equals(setting.getName())) {
            setting.setValue("direct".equals(setting.getValue()) ? "direct" : "all");
            appProperties.setT4ProxyMode(setting.getValue());
        }
        if (Constants.T4_STANDALONE_ONLY.equals(setting.getName())) {
            appProperties.setT4StandaloneOnly("true".equals(setting.getValue()));
        }
        if (Constants.T4_DETAIL_ENHANCE.equals(setting.getName())) {
            appProperties.setT4DetailEnhance("true".equals(setting.getValue()));
        }
        if (Constants.T4_ENHANCE_PRIORITY.equals(setting.getName())) {
            setting.setValue("tmdb".equals(setting.getValue()) ? "tmdb" : "douban");
            appProperties.setT4EnhancePriority(setting.getValue());
        }
        if (Constants.CAT_T4_ENABLED.equals(setting.getName())) {
            appProperties.setCatT4Enabled(!"false".equals(setting.getValue()));
        }
        if ("replace_ali_token".equals(setting.getName())) {
            appProperties.setReplaceAliToken("true".equals(setting.getValue()));
        }
        if ("client_cookie_sync".equals(setting.getName())) {
            appProperties.setClientCookieSync(!"false".equals(setting.getValue()));
        }
        if ("client_cookie_scope".equals(setting.getName())) {
            // 与全局开关不同,坏矩阵直接 400(不落库):静默回落会让用户以为已生效
            Map<String, ClientSyncRule> scope = requireClientCookieScope(setting.getValue());
            // 归一化回写:剔除与出厂默认等价的行(含显式写回出厂值的行),存进去的即为生效配置
            scope.entrySet().removeIf(e -> ClientSyncRule.isFactoryDefault(e.getKey(), e.getValue()));
            setting.setValue(writeClientCookieScope(scope));
            appProperties.setClientCookieScope(scope);
        }
        if ("enable_https".equals(setting.getName())) {
            appProperties.setEnableHttps("true".equals(setting.getValue()));
        }
        if ("clean_invalid_shares".equals(setting.getName())) {
            appProperties.setCleanInvalidShares("true".equals(setting.getValue()));
        }
        if ("playback_sync_enabled".equals(setting.getName())) {
            appProperties.setPlaybackSyncEnabled("true".equals(setting.getValue()));
        }
        if ("playback_sync_scope".equals(setting.getName())) {
            appProperties.setPlaybackSyncScope(StringUtils.isBlank(setting.getValue()) ? "token" : setting.getValue());
        }
        if ("temp_share_expiration".equals(setting.getName())) {
            appProperties.setTempShareExpiration(requireInt("temp_share_expiration", setting.getValue()));
        }
        if ("validateSharesInterval".equals(setting.getName())) {
            appProperties.setValidateSharesInterval(requireInt("validateSharesInterval", setting.getValue()));
        }
        if ("tg_drivers".equals(setting.getName())) {
            String value = StringUtils.isBlank(setting.getValue()) ? Constants.TG_DRIVERS : setting.getValue();
            setting.setValue(value);
            appProperties.setTgDrivers(Arrays.stream(value.split(",")).toList());
        }
        if ("tgDriverOrder".equals(setting.getName())) {
            String value = StringUtils.isBlank(setting.getValue()) ? Constants.TG_DRIVERS : setting.getValue();
            value = String.join(",", normalizeTgDrivers(value));
            setting.setValue(value);
            appProperties.setTgDriverOrder(Arrays.stream(value.split(",")).toList());
        }
        if ("tg_timeout".equals(setting.getName())) {
            appProperties.setTgTimeout(requireInt("tg_timeout", setting.getValue()));
        }
        if ("trusted_proxies".equals(setting.getName())) {
            // 信任反代列表:仅这些地址的请求才采信 X-Forwarded-For(逗号分隔,支持 192.168./* 前缀)
            Utils.setTrustedProxies(Arrays.stream(setting.getValue().split(","))
                    .map(String::trim).filter(StringUtils::isNotBlank).collect(Collectors.toSet()));
        }
        if ("tg_search".equals(setting.getName())) {
            if (setting.getValue().endsWith("/")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 1));
            }
            if (setting.getValue().endsWith("/api/search")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 11));
            }
            if (setting.getValue().endsWith("/api/health")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 11));
            }
            appProperties.setTgSearch(setting.getValue());
        }
        if ("tg_search_api_key".equals(setting.getName())) {
            appProperties.setTgSearchApiKey(setting.getValue());
        }
        if ("pan_sou_url".equals(setting.getName())) {
            if (setting.getValue().endsWith("/")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 1));
            }
            if (setting.getValue().endsWith("/api/search")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 11));
            }
            appProperties.setPanSouUrl(setting.getValue());
        }
        if ("pan_check_url".equals(setting.getName())) {
            if (setting.getValue().endsWith("/")) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - 1));
            }
            String suffix = "/api/v1/links/check";
            if (setting.getValue().endsWith(suffix)) {
                setting.setValue(setting.getValue().substring(0, setting.getValue().length() - suffix.length()));
            }
            appProperties.setPanCheckUrl(setting.getValue());
        }
        if ("pan_check_timeout_ms".equals(setting.getName())) {
            if (StringUtils.isBlank(setting.getValue())) {
                appProperties.setPanCheckTimeoutMs(null);
            } else {
                appProperties.setPanCheckTimeoutMs(Math.max(0, requireInt("pan_check_timeout_ms", setting.getValue())));
            }
        }
        if ("pan_sou_source".equals(setting.getName())) {
            appProperties.setPanSouSource(setting.getValue());
        }
        if ("pan_sou_channels".equals(setting.getName())) {
            String value = normalizePanSouChannels(setting.getValue());
            setting.setValue(value);
            appProperties.setPanSouChannels(value);
        }
        if ("pan_sou_username".equals(setting.getName())) {
            appProperties.setPanSouUsername(setting.getValue());
        }
        if ("pan_sou_password".equals(setting.getName())) {
            appProperties.setPanSouPassword(setting.getValue());
        }
        if ("pan_sou_link_check_enabled".equals(setting.getName())) {
            appProperties.setPanSouLinkCheckEnabled("true".equals(setting.getValue()));
        }
        if ("pan_sou_link_check_max_count".equals(setting.getName())) {
            int value = Math.max(0, requireInt("pan_sou_link_check_max_count", setting.getValue()));
            setting.setValue(String.valueOf(value));
            appProperties.setPanSouLinkCheckMaxCount(value);
        }
        if ("pan_sou_link_check_types".equals(setting.getName())) {
            appProperties.setPanSouLinkCheckTypes(parseList(setting.getValue()));
        }
        if ("panSouPlugins".equals(setting.getName())) {
            appProperties.setPanSouPlugins(Arrays.asList(setting.getValue().split(",")));
        }
        if ("pan_sou_conc".equals(setting.getName())) {
            if (StringUtils.isBlank(setting.getValue())) {
                appProperties.setPanSouConc(null);
            } else {
                appProperties.setPanSouConc(Math.max(0, requireInt("pan_sou_conc", setting.getValue())));
            }
        }
        if ("pan_sou_refresh".equals(setting.getName())) {
            appProperties.setPanSouRefresh("true".equals(setting.getValue()));
        }
        if ("pan_sou_res".equals(setting.getName())) {
            appProperties.setPanSouRes(StringUtils.isBlank(setting.getValue()) ? "merge" : setting.getValue());
        }
        if ("pan_sou_filter_include".equals(setting.getName())) {
            appProperties.setPanSouFilterInclude(parseList(setting.getValue()));
        }
        if ("pan_sou_filter_exclude".equals(setting.getName())) {
            appProperties.setPanSouFilterExclude(parseList(setting.getValue()));
        }
        if ("tg_sort_field".equals(setting.getName())) {
            appProperties.setTgSortField(setting.getValue());
        }
        if ("user_agent".equals(setting.getName())) {
            appProperties.setUserAgent(setting.getValue());
        }
        if ("debug_log".equals(setting.getName())) {
            setLogLevel(setting);
        }
        if ("local_proxy_config".equals(setting.getName())) {
            appProperties.setLocalProxyConfig(parseLocalProxyConfig(setting.getValue()));
            aListLocalService.updateProxyConfig(setting.getValue());
        }
        if ("danmaku_config".equals(setting.getName())) {
            // 归一化后回写,Setting 表里始终是钳位后的值,web-ui 读回即为生效配置
            DanmakuConfig danmakuConfig = parseDanmakuConfig(setting.getValue());
            appProperties.setDanmakuConfig(danmakuConfig);
            setting.setValue(writeDanmakuConfig(danmakuConfig));
        }
        if (MediaSubscriptionCheckService.MSUB_POOL_FILTER.equals(setting.getName())) {
            // 同款归一化回写;巡检侧即读即用(无缓存),下轮巡检生效
            MediaSubscriptionPoolFilter poolFilter = parsePoolFilter(setting.getValue());
            setting.setValue(writePoolFilter(poolFilter));
        }
        if ("delete_delay_time".equals(setting.getName())) {
            aListLocalService.updateSetting("delete_delay_time", setting.getValue(), "number");
        }
        if ("driver_round_robin".equals(setting.getName())) {
            aListLocalService.updateSetting("driver_round_robin", setting.getValue(), "bool");
        }
        if ("use_quark_tv".equals(setting.getName())) {
            aListLocalService.updateSetting("use_quark_tv", setting.getValue(), "bool");
        }
        if ("quark_multi_account_proxy".equals(setting.getName())) {
            aListLocalService.updateSetting("quark_multi_account_proxy", setting.getValue(), "bool");
        }
        if ("ali_lazy_load".equals(setting.getName())) {
            aListLocalService.updateSetting("ali_lazy_load", setting.getValue(), "bool");
        }
        if ("ali_to_115".equals(setting.getName())) {
            aListLocalService.updateSetting("ali_to_115", setting.getValue(), "bool");
        }
        if ("ali_to_115_fallback".equals(setting.getName())) {
            aListLocalService.updateSetting("ali_to_115_fallback", setting.getValue(), "bool");
        }
        if ("ali_to_123".equals(setting.getName())) {
            aListLocalService.updateSetting("ali_to_123", setting.getValue(), "bool");
        }
        if ("115_to_123".equals(setting.getName())) {
            aListLocalService.updateSetting("115_to_123", setting.getValue(), "bool");
        }
        if ("quark_to_123".equals(setting.getName())) {
            aListLocalService.updateSetting("quark_to_123", setting.getValue(), "bool");
        }
        if ("uc_to_123".equals(setting.getName())) {
            aListLocalService.updateSetting("uc_to_123", setting.getValue(), "bool");
        }
        if ("guangya_to_123".equals(setting.getName())) {
            aListLocalService.updateSetting("guangya_to_123", setting.getValue(), "bool");
        }
        if ("baidu_share_direct".equals(setting.getName())) {
            aListLocalService.updateSetting("baidu_share_direct", setting.getValue(), "bool");
        }
        if ("quark_share_direct".equals(setting.getName())) {
            aListLocalService.updateSetting("quark_share_direct", setting.getValue(), "bool");
        }
        if ("uc_share_direct".equals(setting.getName())) {
            aListLocalService.updateSetting("uc_share_direct", setting.getValue(), "bool");
        }
        if ("github_proxy".equals(setting.getName())) {
            try {
                gitHubProxyService.saveToFile(setting.getValue());
            } catch (IOException e) {
                log.error("保存 GitHub 代理到文件失败", e);
            }
        }
        if ("github_proxy_list".equals(setting.getName())) {
            try {
                // 解析 JSON 数组
                List<String> proxyList = objectMapper.readValue(setting.getValue(),
                        new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                        });
                gitHubProxyService.saveProxyListToFile(proxyList);
            } catch (IOException e) {
                log.error("保存 GitHub 代理列表到文件失败", e);
            }
        }
        return settingRepository.save(setting);
    }

    private Map<String, Map<String, Object>> loadLocalProxyConfig() {
        return settingRepository.findById("local_proxy_config")
                .map(Setting::getValue)
                .filter(StringUtils::isNotBlank)
                .map(this::parseLocalProxyConfig)
                .orElseGet(AppProperties::defaultLocalProxyConfig);
    }

    private List<String> normalizeTgDrivers(String value) {
        List<String> drivers = new ArrayList<>(Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList());
        for (String driver : Constants.TG_DRIVERS.split(",")) {
            if (!drivers.contains(driver)) {
                drivers.add(driver);
            }
        }
        return drivers;
    }

    private String normalizePanSouChannels(String value) {
        return switch (value) {
            case "project", "pansou" -> value;
            default -> "custom";
        };
    }

    private Map<String, Map<String, Object>> parseLocalProxyConfig(String value) {
        try {
            Map<String, Map<String, Object>> map = objectMapper.readValue(value, new TypeReference<>() {
            });
            return map == null || map.isEmpty() ? AppProperties.defaultLocalProxyConfig() : AppProperties.copyLocalProxyConfig(map);
        } catch (Exception e) {
            log.warn("parse local proxy config failed: {}", value, e);
            return AppProperties.defaultLocalProxyConfig();
        }
    }

    /** 用户级弹幕配置行名:dammu_config 全局基线之外的每用户覆盖,不进设置页白名单。 */
    public static String danmakuConfigKey(int uid) {
        return "danmaku_config:u" + uid;
    }

    /** 用户级弹幕配置:未配置(或 uid<=0 表示无归属)回落全局基线(管理员设置页维护的 danmaku_config)。 */
    public DanmakuConfig getDanmakuConfig(int uid) {
        if (uid <= 0) {
            return appProperties.getDanmakuConfig();
        }
        return settingRepository.findById(danmakuConfigKey(uid))
                .map(Setting::getValue)
                .filter(StringUtils::isNotBlank)
                .map(this::parseDanmakuConfig)
                .orElse(appProperties.getDanmakuConfig());
    }

    /** 保存用户级弹幕配置,归一化后落库(与全局基线同款钳位)。 */
    public void saveDanmakuConfig(int uid, DanmakuConfig config) {
        DanmakuConfig normalized = config == null ? new DanmakuConfig() : config;
        normalized.normalize();
        Setting setting = settingRepository.findById(danmakuConfigKey(uid))
                .orElseGet(() -> new Setting(danmakuConfigKey(uid), null));
        setting.setValue(writeDanmakuConfig(normalized));
        settingRepository.save(setting);
    }

    /** 启动装载:空白/坏值回落空矩阵(矩阵只是细粒度策略,坏值不该 brick 启动),update 路径才 400。 */
    private Map<String, ClientSyncRule> parseClientCookieScope(String value) {
        if (StringUtils.isBlank(value)) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(value, new TypeReference<Map<String, ClientSyncRule>>() {
            });
        } catch (Exception e) {
            log.warn("parse client_cookie_scope failed, fallback to empty scope: {}", value, e);
            return new HashMap<>();
        }
    }

    /** 配置更新用:非合法 JSON 直接 400。 */
    private Map<String, ClientSyncRule> requireClientCookieScope(String value) {
        try {
            Map<String, ClientSyncRule> scope = objectMapper.readValue(value, new TypeReference<Map<String, ClientSyncRule>>() {
            });
            return scope == null ? new HashMap<>() : scope;
        } catch (Exception e) {
            throw new BadRequestException("配置 client_cookie_scope 必须是 {plugin:{enabled,drives}} 形态的 JSON");
        }
    }

    private String writeClientCookieScope(Map<String, ClientSyncRule> scope) {
        try {
            return objectMapper.writeValueAsString(scope);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    /** 允许用户级覆盖的设置键白名单(普通用户经 /api/user-settings 读写自己的值,全局值仅管理员可改)。 */
    public static final Set<String> USER_SETTING_KEYS = Set.of(
            MediaSubscriptionCheckService.MSUB_POOL_FILTER,
            "msub_telegram_bot_token",
            "msub_telegram_chat_id",
            "msub_notify_quiet_hours");

    /** 用户级设置行形态 {key}:u{uid}:findAll 一律剔除,不进设置页、不随配置下发(含密钥类值)。 */
    private static final Pattern USER_SETTING_ROW = Pattern.compile(".+:u\\d+");

    /** 用户级设置行名:{key}:u{uid}(与 danmaku_config:u{uid} 同款键级命名空间先例)。 */
    public static String userSettingKey(String key, int uid) {
        return key + ":u" + uid;
    }

    /** 用户级读取(带回退):uid>0 先查 {key}:u{uid},未配置/为空回落全局键;均未配置返回空串。 */
    public String getUserSetting(String key, int uid) {
        if (uid > 0) {
            String value = settingRepository.findById(userSettingKey(key, uid))
                    .map(Setting::getValue)
                    .filter(StringUtils::isNotBlank)
                    .orElse(null);
            if (value != null) {
                return value;
            }
        }
        return settingRepository.findById(key).map(Setting::getValue).orElse("");
    }

    /** 是否已配置用户级值(前端区分「自己的值」与「继承的全局值」)。 */
    public boolean hasUserSetting(String key, int uid) {
        return uid > 0 && settingRepository.existsByName(userSettingKey(key, uid));
    }

    /**
     * 保存用户级值:仅落 {key}:u{uid},不动全局键;值为空 = 删除用户行(恢复回退全局)。
     * msub_pool_filter 与全局键同款归一化回写,坏值直接拒绝(不落库)。
     */
    public void saveUserSetting(String key, int uid, String value) {
        if (!USER_SETTING_KEYS.contains(key)) {
            throw new BadRequestException("不支持用户级覆盖: " + key);
        }
        String name = userSettingKey(key, uid);
        if (StringUtils.isBlank(value)) {
            settingRepository.deleteById(name);
            return;
        }
        if (MediaSubscriptionCheckService.MSUB_POOL_FILTER.equals(key)) {
            value = writePoolFilter(parsePoolFilter(value));
        }
        Setting setting = settingRepository.findById(name)
                .orElseGet(() -> new Setting(name, null));
        setting.setValue(value);
        settingRepository.save(setting);
    }

    private DanmakuConfig loadDanmakuConfig() {
        return settingRepository.findById("danmaku_config")
                .map(Setting::getValue)
                .filter(StringUtils::isNotBlank)
                .map(this::parseDanmakuConfig)
                .orElseGet(DanmakuConfig::new);
    }

    private DanmakuConfig parseDanmakuConfig(String value) {
        try {
            DanmakuConfig config = objectMapper.readValue(value, DanmakuConfig.class);
            if (config == null) {
                return new DanmakuConfig();
            }
            config.normalize();
            return config;
        } catch (Exception e) {
            log.warn("parse danmaku config failed: {}", value, e);
            return new DanmakuConfig();
        }
    }

    private String writeDanmakuConfig(DanmakuConfig config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception e) {
            log.warn("serialize danmaku config failed", e);
            return "{}";
        }
    }

    private MediaSubscriptionPoolFilter parsePoolFilter(String value) {
        try {
            MediaSubscriptionPoolFilter config = objectMapper.readValue(value, MediaSubscriptionPoolFilter.class);
            if (config == null) {
                return new MediaSubscriptionPoolFilter();
            }
            config.normalize();
            return config;
        } catch (Exception e) {
            log.warn("parse msub pool filter failed: {}", value, e);
            return new MediaSubscriptionPoolFilter();
        }
    }

    private String writePoolFilter(MediaSubscriptionPoolFilter config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception e) {
            log.warn("serialize msub pool filter failed", e);
            return "{}";
        }
    }

    private void setLogLevel(Setting setting) {
        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        ch.qos.logback.classic.Logger logger = loggerContext.getLogger("cn.har01d");
        if ("true".equals(setting.getValue())) {
            log.info("enable debug log");
            logger.setLevel(Level.DEBUG);
        } else {
            log.info("disable debug log");
            logger.setLevel(Level.INFO);
        }
    }

    public SearchSetting getSearchSetting() {
        SearchSetting searchSetting = new SearchSetting();
        searchSetting.setFiles(getIndexFiles());
        searchSetting.setSearchSources(getSearchSources());
        searchSetting.setExcludedPaths(settingRepository.findById("search_excluded_paths").map(Setting::getValue).orElse(""));
        return searchSetting;
    }

    public SearchSetting setSearchSetting(SearchSetting searchSetting) {
        setSearchSources(searchSetting.getSearchSources());
        setExcludedPaths(searchSetting.getExcludedPaths());
        return searchSetting;
    }

    private List<String> getIndexFiles() {
        List<String> list = new ArrayList<>();
        String base = Utils.getIndexPath() + "/";
        for (File file : Utils.listFiles(Utils.getIndexPath(), "txt")) {
            list.add(file.getAbsolutePath().replace(base, ""));
        }
        return list;
    }

    public List<String> getSearchSources() {
        List<String> sources = settingRepository.findById("search_index_source")
                .map(Setting::getValue)
                .map(e -> e.split(","))
                .map(Arrays::asList)
                .orElse(null);
        if (CollectionUtils.isEmpty(sources)) {
            sources = new ArrayList<>();
            Path index = Utils.getIndexPath("index.merged.txt");
            if (Files.exists(index)) {
                sources.add("index.merged.txt");
            } else {
                sources.add("index.video.txt");
            }

//            if (driverAccountRepository.countByType(DriverType.PAN115) > 0) {
//                Path index115 = Utils.getIndexPath("index.115.txt");
//                if (Files.exists(index115)) {
//                    sources.add("index.115.txt");
//                }
//            }
        } else {
            for (int i = 0; i < sources.size(); i++) {
                String source = sources.get(i);
                sources.set(i, source.replace("/data/index/", ""));
            }
        }
        log.debug("search sources: {}", sources);
        return sources;
    }

    private void setSearchSources(List<String> searchSources) {
        settingRepository.save(new Setting("search_index_source", String.join(",", searchSources)));
    }

    public void setExcludedPaths(List<String> excludedPaths) {
        appProperties.setExcludedPaths(excludedPaths);
        settingRepository.save(new Setting("search_excluded_paths", String.join(",", excludedPaths)));
    }

    private void setExcludedPaths(String excludedPaths) {
        List<String> list = new ArrayList<>();
        for (String path : excludedPaths.split(",")) {
            path = path.trim();
            if (!path.startsWith("/")) {
                throw new BadRequestException("路径必须以/开头");
            }
            list.add(path);
        }
        appProperties.setExcludedPaths(list);
        settingRepository.save(new Setting("search_excluded_paths", String.join(",", list)));
    }
}
