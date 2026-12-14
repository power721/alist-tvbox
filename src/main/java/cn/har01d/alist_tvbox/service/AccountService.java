package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.dto.AListLogin;
import cn.har01d.alist_tvbox.dto.AccountDto;
import cn.har01d.alist_tvbox.dto.AccountInfo;
import cn.har01d.alist_tvbox.dto.CheckinLog;
import cn.har01d.alist_tvbox.dto.CheckinResponse;
import cn.har01d.alist_tvbox.dto.CheckinResult;
import cn.har01d.alist_tvbox.entity.Account;
import cn.har01d.alist_tvbox.entity.AccountRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.exception.NotFoundException;
import cn.har01d.alist_tvbox.model.AListUser;
import cn.har01d.alist_tvbox.model.LoginRequest;
import cn.har01d.alist_tvbox.model.LoginResponse;
import cn.har01d.alist_tvbox.model.UserResponse;
import cn.har01d.alist_tvbox.storage.AliyundriveOpen;
import cn.har01d.alist_tvbox.util.Constants;
import cn.har01d.alist_tvbox.util.IdUtils;
import cn.har01d.alist_tvbox.util.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.time.Duration;

import static cn.har01d.alist_tvbox.util.Constants.ACCESS_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.ALIST_LOGIN;
import static cn.har01d.alist_tvbox.util.Constants.ALIST_PASSWORD;
import static cn.har01d.alist_tvbox.util.Constants.ALIST_USERNAME;
import static cn.har01d.alist_tvbox.util.Constants.ALI_SECRET;
import static cn.har01d.alist_tvbox.util.Constants.ATV_PASSWORD;
import static cn.har01d.alist_tvbox.util.Constants.AUTO_CHECKIN;
import static cn.har01d.alist_tvbox.util.Constants.CHECKIN_DAYS;
import static cn.har01d.alist_tvbox.util.Constants.CHECKIN_TIME;
import static cn.har01d.alist_tvbox.util.Constants.FOLDER_ID;
import static cn.har01d.alist_tvbox.util.Constants.OPEN_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.OPEN_TOKEN_TIME;
import static cn.har01d.alist_tvbox.util.Constants.OPEN_TOKEN_URL;
import static cn.har01d.alist_tvbox.util.Constants.REFRESH_TOKEN;
import static cn.har01d.alist_tvbox.util.Constants.REFRESH_TOKEN_TIME;
import static cn.har01d.alist_tvbox.util.Constants.SCHEDULE_TIME;
import static cn.har01d.alist_tvbox.util.Constants.SHOW_MY_ALI;
import static cn.har01d.alist_tvbox.util.Constants.ZONE_ID;

@Slf4j
@Service
public class AccountService {
    public static final ZoneOffset ZONE_OFFSET = ZoneOffset.of("+08:00");
    public static final int IDX = 4600;
    private static final String ALI_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) aDrive/6.1.0 Chrome/112.0.5615.165 Electron/24.1.3.7 Safari/537.36";
    private final AccountRepository accountRepository;
    private final SettingRepository settingRepository;
    private final AListLocalService aListLocalService;
    private final IndexService indexService;
    private final RestTemplate aListClient;
    private final RestTemplate restTemplate;
    private final TaskScheduler scheduler;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate alistJdbcTemplate;
    private final AppProperties appProperties;
    private ScheduledFuture<?> scheduledFuture;

    public AccountService(AccountRepository accountRepository,
                          SettingRepository settingRepository,
                          AListLocalService aListLocalService,
                          IndexService indexService,
                          AppProperties appProperties,
                          TaskScheduler scheduler,
                          RestTemplateBuilder builder,
                          ObjectMapper objectMapper,
                          @Qualifier("alistJdbcTemplate") JdbcTemplate alistJdbcTemplate) {
        this.accountRepository = accountRepository;
        this.settingRepository = settingRepository;
        this.aListLocalService = aListLocalService;
        this.indexService = indexService;
        this.appProperties = appProperties;
        this.scheduler = scheduler;
        this.objectMapper = objectMapper;
        this.alistJdbcTemplate = alistJdbcTemplate;
        this.aListClient = builder.rootUri("http://localhost:" + aListLocalService.getInternalPort()).connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(60)).build();
        this.restTemplate = builder.connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(30)).build();
    }

    @PostConstruct
    public void setup() {
        if (!settingRepository.existsById(ALI_SECRET)) {
            settingRepository.save(new Setting(ALI_SECRET, UUID.randomUUID().toString().replace("-", "")));
        }
        if (!settingRepository.existsByName("fix_ali_concurrency")) {
            fixConcurrency();
        }
        if (!settingRepository.existsByName("fix_ali_chunk_size")) {
            fixChunkSize();
        }
        if (!settingRepository.existsByName("security_hardening")) {
            securityHardening();
        }
        scheduleAutoCheckinTime();

        if (accountRepository.count() == 0) {
            String refreshToken = settingRepository.findById(REFRESH_TOKEN).map(Setting::getValue).orElse("");
            String openToken = settingRepository.findById(OPEN_TOKEN).map(Setting::getValue).orElse("");
            Account account = new Account();

            if (StringUtils.isAllBlank(refreshToken, openToken)) {
                log.info("load account from files");
                refreshToken = readRefreshToken();
                openToken = readOpenToken();
            } else {
                log.info("load account from settings");
                settingRepository.deleteById(REFRESH_TOKEN);
                settingRepository.deleteById(OPEN_TOKEN);
                settingRepository.deleteById(FOLDER_ID);
                account.setRefreshTokenTime(settingRepository.findById(REFRESH_TOKEN_TIME).map(Setting::getValue).map(Instant::parse).orElse(null));
                account.setOpenTokenTime(settingRepository.findById(OPEN_TOKEN_TIME).map(Setting::getValue).map(Instant::parse).orElse(null));
                account.setCheckinTime(settingRepository.findById(CHECKIN_TIME).map(Setting::getValue).map(Instant::parse).orElse(null));
                account.setCheckinDays(settingRepository.findById(CHECKIN_DAYS).map(Setting::getValue).map(Integer::parseInt).orElse(0));
                account.setAutoCheckin(settingRepository.findById(AUTO_CHECKIN).map(Setting::getValue).map(Boolean::valueOf).orElse(false));
                account.setShowMyAli(settingRepository.findById(SHOW_MY_ALI).map(Setting::getValue).map(Boolean::valueOf).orElse(false));
            }

            account.setRefreshToken(refreshToken);
            account.setOpenToken(openToken);
            account.setMaster(true);

            if (!StringUtils.isAllBlank(refreshToken, openToken)) {
                accountRepository.save(account);
            } else {
                log.warn("No account");
            }
            readLogin();
        }

        if (accountRepository.count() > 0) {
            try {
                updateAliAccountId();
            } catch (Exception e) {
                log.warn("", e);
            }

            try {
                updateTokens();
            } catch (Exception e) {
                log.warn("", e);
            }

            try {
                enableMyAli();
            } catch (Exception e) {
                log.warn("", e);
            }
        }

        try {
            addAdminUser();
            enableLogin();
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private void fixConcurrency() {
        List<Account> accounts = accountRepository.findAll();
        for (Account account : accounts) {
            account.setConcurrency(4);
        }
        accountRepository.saveAll(accounts);
        settingRepository.save(new Setting("fix_ali_concurrency", ""));
    }

    private void fixChunkSize() {
        List<Account> accounts = accountRepository.findAll();
        for (Account account : accounts) {
            account.setChunkSize(256);
        }
        accountRepository.saveAll(accounts);
        settingRepository.save(new Setting("fix_ali_chunk_size", ""));
    }

    private void updateAliAccountId() {
        accountRepository.getFirstByMasterTrue().map(Account::getId).ifPresent(id -> {
            int storageId = IDX + (id - 1) * 2;
            log.info("updateAliAccountId {}", storageId);
            aListLocalService.setSetting("ali_account_id", String.valueOf(storageId), "number");
        });
    }

    private void addAdminUser() {
        try {
            // id=4 是 atv 账号的固定约定(updateAListLogin 的 id=3 同族);外来旧 alist 库可能已有
            // 占用 id=4 的用户,PK 冲突会让 INSERT 被 executeUpdate 吞掉 → atv 缺失 → 登录恒 401,
            // 故按用户名与 id 双条件清位
            aListLocalService.executeUpdate("DELETE FROM x_users WHERE username = 'atv' OR id = 4");
            int rows = aListLocalService.executeUpdate(
                    "INSERT INTO x_users (id,username,password,base_path,role,permission) VALUES(4,'atv',?,'/',2,65535)",
                    generatePassword());
            if (rows == 0) {
                log.error("创建 AList atv 账号失败,管理接口将持续登录失败;请检查 alist 数据库是否初始化/可写");
            }
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    public String generatePassword() {
        Setting setting = settingRepository.findById(ATV_PASSWORD).orElse(null);
        if (setting == null) {
            log.info("generate new password");
            setting = new Setting(ATV_PASSWORD, IdUtils.generate(12));
            settingRepository.save(setting);
        }
        return setting.getValue();
    }

    public String resetPassword() {
        log.info("generate new password");
        String password = IdUtils.generate(12);
        settingRepository.save(new Setting(ATV_PASSWORD, password));
        String sql = "UPDATE x_users SET password = ? WHERE username = 'atv'";
        aListLocalService.executeUpdate(sql, password);
        return password;
    }

    private String readRefreshToken() {
        Path path = Utils.getDataPath("mytoken.txt");
        if (Files.exists(path)) {
            try {
                log.info("read refresh token from file");
                List<String> lines = Files.readAllLines(path);
                if (!lines.isEmpty()) {
                    return lines.get(0).trim();
                }
            } catch (Exception e) {
                log.warn("", e);
            }
        }
        return "";
    }

    private String readOpenToken() {
        Path path = Utils.getDataPath("myopentoken.txt");
        if (Files.exists(path)) {
            try {
                log.info("read open token from file");
                List<String> lines = Files.readAllLines(path);
                if (!lines.isEmpty()) {
                    return lines.get(0).trim();
                }
            } catch (Exception e) {
                log.warn("", e);
            }
        }
        return "";
    }

    private void readLogin() {
        try {
            String password = settingRepository.findById(ALIST_PASSWORD).map(Setting::getValue).orElse(null);
            if (password != null) {
                return;
            }

            AListLogin login = new AListLogin();
            Path pass = Utils.getDataPath("guestpass.txt");
            if (Files.exists(pass)) {
                log.info("read guest password from file");
                List<String> lines = Files.readAllLines(pass);
                if (!lines.isEmpty()) {
                    login.setUsername("guest");
                    login.setPassword(lines.get(0));
                    login.setEnabled(true);
                }
            }

            Path guest = Utils.getDataPath("guestlogin.txt");
            if (Files.exists(guest)) {
                log.info("guestlogin.txt");
                login.setUsername("dav");
                login.setEnabled(true);
            }

            settingRepository.save(new Setting(ALIST_USERNAME, login.getUsername()));
            settingRepository.save(new Setting(ALIST_PASSWORD, login.getPassword()));
            settingRepository.save(new Setting(ALIST_LOGIN, String.valueOf(login.isEnabled())));
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private void scheduleAutoCheckinTime() {
        try {
            LocalTime localTime = getScheduleTime();
            log.info("schedule time: {}", localTime);
            scheduledFuture = scheduler.schedule(this::handleScheduleTask, new CronTrigger(String.format("%d %d %d * * ?", localTime.getSecond(), localTime.getMinute(), localTime.getHour())));
            if (LocalTime.now().isAfter(localTime)) {
                autoCheckin();
            }
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private LocalTime getScheduleTime() {
        String time = settingRepository.findById(SCHEDULE_TIME).map(Setting::getValue).orElse(null);
        LocalTime localTime = LocalTime.of(9, 0, 0);
        if (time != null) {
            try {
                localTime = Instant.parse(time).atZone(ZoneId.of(ZONE_ID)).toLocalTime();
            } catch (Exception e) {
                log.warn("", e);
                settingRepository.save(new Setting(SCHEDULE_TIME, "2023-07-31T00:00:00.000Z"));
            }
        }
        return localTime;
    }

    public void autoCheckin() {
        for (Account account : accountRepository.findAll()) {
            if (account.isAutoCheckin()) {
                try {
                    checkin(account, false);
                } catch (Exception e) {
                    log.warn("{}", e.getMessage());
                }
            }
        }
    }

    public void handleScheduleTask() {
        log.info("handleScheduleTask");
        for (Account account : accountRepository.findAll()) {
            try {
                refreshTokens(account);
            } catch (Exception e) {
                log.warn("", e);
            }

            if (account.isAutoCheckin()) {
                try {
                    checkin(account, true);
                } catch (Exception e) {
                    log.warn("", e);
                }
            }
        }

        indexService.getRemoteVersion();
    }

    private boolean shouldRefreshOpenToken(Account account) {
        if (StringUtils.isBlank(account.getOpenToken())) {
            return false;
        }
        if (account.getOpenTokenTime() == null) {
            return true;
        }
        try {
            String json = account.getOpenToken().split("\\.")[1];
            byte[] bytes = Base64.getDecoder().decode(json);
            JsonNode map = objectMapper.readTree(bytes);
            log.debug("open token: {}", map);
            int exp = map.get("exp").asInt();
            Instant expireTime = Instant.ofEpochSecond(exp).plus(3, ChronoUnit.DAYS);
            return expireTime.isAfter(Instant.now());
        } catch (Exception e) {
            log.warn("", e);
        }
        return true;
    }

    /**
     * /cookies 下发前保证 access token 可用:两个域的 access token 都是 2h TTL,
     * 调度刷新(refreshTokens)按天跑,下发时常已过期。这里按需刷新——仅当 JWT exp 已过
     * (留 60s 余量)才走刷新,避免设备每次拉取都轮换 refresh token 触发阿里频控。
     * 刷新会轮换 refresh token(getAliToken/getAliOpenToken 的响应含新值),保存回账号。
     */
    public void ensureFreshAccessTokens(Account account) {
        boolean changed = false;
        try {
            if (StringUtils.isNotBlank(account.getOpenToken())
                    && !isAccessTokenFresh(account.getOpenAccessToken())) {
                log.info("refresh expired open access token for account {}", account.getId());
                account.setOpenTokenTime(Instant.now());
                account.setOpenAccessTokenTime(Instant.now());
                Map<Object, Object> response = getAliOpenToken(account.getOpenToken());
                account.setOpenToken((String) response.get(REFRESH_TOKEN));
                account.setOpenAccessToken((String) response.get(ACCESS_TOKEN));
                changed = true;
            }
        } catch (Exception e) {
            log.warn("refresh open access token failed", e);
        }
        try {
            if (StringUtils.isNotBlank(account.getRefreshToken())
                    && !isAccessTokenFresh(account.getAccessToken())) {
                log.info("refresh expired access token for account {}", account.getId());
                account.setRefreshTokenTime(Instant.now());
                Map<Object, Object> response = getAliToken(account.getRefreshToken());
                account.setNickname((String) response.get("nick_name"));
                account.setRefreshToken((String) response.get(REFRESH_TOKEN));
                account.setAccessToken((String) response.get(ACCESS_TOKEN));
                changed = true;
            }
        } catch (Exception e) {
            log.warn("refresh access token failed", e);
        }
        if (changed) {
            accountRepository.save(account);
            updateTokenToAList(account);
        }
    }

    /** access token 是否还有效(JWT exp 留 60s 余量);非 JWT/解析失败按已过期处理。 */
    private boolean isAccessTokenFresh(String accessToken) {
        if (StringUtils.isBlank(accessToken)) {
            return false;
        }
        try {
            String payload = accessToken.split("\\.")[1];
            byte[] bytes = Base64.getUrlDecoder().decode(payload);
            JsonNode map = objectMapper.readTree(bytes);
            return map.has("exp") && map.get("exp").asLong() > Instant.now().getEpochSecond() + 60;
        } catch (Exception e) {
            return false;
        }
    }

    private void refreshTokens(Account account) {
        boolean changed = false;
        Instant now = Instant.now().plusSeconds(60);
        Instant time;
        try {
            if (shouldRefreshOpenToken(account)) {
                log.info("update open refresh token {}: {}", account.getId(), account.getRefreshTokenTime());
                account.setOpenTokenTime(Instant.now());
                account.setOpenAccessTokenTime(Instant.now());
                Map<Object, Object> response = getAliOpenToken(account.getOpenToken());
                account.setOpenToken((String) response.get(REFRESH_TOKEN));
                account.setOpenAccessToken((String) response.get(ACCESS_TOKEN));
                changed = true;
            }
        } catch (Exception e) {
            log.warn("", e);
        }

        try {
            time = account.getRefreshTokenTime();
            // 距上次轮换超过 24h 才刷(305b9173 曾把 isBefore 误翻成 isAfter,变成「24h 内才刷」,
            // 每日调度首轮刷完即永久跳过,token 不再轮换)
            if ((time == null || time.plus(1, ChronoUnit.DAYS).isBefore(now)) && account.getRefreshToken() != null) {
                log.info("update refresh token {}: {}", account.getId(), time);
                account.setRefreshTokenTime(Instant.now());
                Map<Object, Object> response = getAliToken(account.getRefreshToken());
                account.setNickname((String) response.get("nick_name"));
                account.setRefreshToken((String) response.get(REFRESH_TOKEN));
                account.setAccessToken((String) response.get(ACCESS_TOKEN));
                changed = true;
            }
        } catch (Exception e) {
            log.warn("", e);
        }

        if (changed) {
            accountRepository.save(account);
            updateTokenToAList(account);
        }
    }

    public Map<Object, Object> getAliToken(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
        headers.set(HttpHeaders.REFERER, Constants.ALIPAN);
        Map<String, String> body = new HashMap<>();
        body.put(REFRESH_TOKEN, token);
        body.put("grant_type", REFRESH_TOKEN);
        log.debug("request Ali access token");
        HttpEntity<Map<String, String>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<Map> response = restTemplate.exchange("https://auth.aliyundrive.com/v2/account/token", HttpMethod.POST, entity, Map.class);
        log.debug("Ali access token refreshed");
        return response.getBody();
    }

    public Map<Object, Object> getAliOpenToken(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
        headers.set(HttpHeaders.REFERER, "https://xhofe.top/");
        Map<String, String> body = new HashMap<>();
        body.put(REFRESH_TOKEN, token);
        body.put("client_id", settingRepository.findById("open_api_client_id").map(Setting::getValue).orElse(""));
        body.put("client_secret", settingRepository.findById("open_api_client_secret").map(Setting::getValue).orElse(""));
        body.put("grant_type", REFRESH_TOKEN);
        log.debug("request Ali Open access token");
        HttpEntity<Map<String, String>> entity = new HttpEntity<>(body, headers);
        String url = settingRepository.findById(OPEN_TOKEN_URL).map(Setting::getValue).orElse("https://ycyup.cn/alipan/access_token");
        ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.POST, entity, Map.class);
        log.debug("Ali Open access token refreshed");
        return response.getBody();
    }

    public AccountInfo getInfo(Account requestedAccount) {
        Account account = requestedAccount.getId() == null ? requestedAccount
                : accountRepository.findById(requestedAccount.getId()).orElseThrow(NotFoundException::new);
        String accessToken = account.getAccessToken();
        if (StringUtils.isNotBlank(account.getRefreshToken())) {
            Map<Object, Object> tokens = getAliToken(account.getRefreshToken());
            accessToken = String.valueOf(tokens.get(ACCESS_TOKEN));
            account.setAccessToken(accessToken);
            account.setAccessTokenTime(Instant.now());
            String refreshToken = (String) tokens.get(REFRESH_TOKEN);
            if (StringUtils.isNotBlank(refreshToken)) {
                account.setRefreshToken(refreshToken);
                account.setRefreshTokenTime(Instant.now());
            }
            if (account.getId() != null) {
                accountRepository.save(account);
            }
        }
        if (StringUtils.isBlank(accessToken) || "null".equals(accessToken)) {
            throw new BadRequestException("阿里云盘 Access Token 为空");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        headers.set(HttpHeaders.USER_AGENT, ALI_USER_AGENT);
        headers.set(HttpHeaders.REFERER, Constants.ALIPAN);
        headers.set("X-Canary", "client=Android,app=adrive,version=v4.3.1");
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(Map.of(), headers);

        ObjectNode user = restTemplate.exchange("https://user.aliyundrive.com/v2/user/get", HttpMethod.POST,
                entity, ObjectNode.class).getBody();
        if (user == null) {
            throw new BadRequestException("阿里云盘账号信息获取失败");
        }

        var info = new AccountInfo();
        info.setId(user.path("user_id").asText());
        info.setName(firstNonBlank(user.path("display_name"), user.path("nick_name"), user.path("user_name"), user.path("phone")));
        info.setVip(StringUtils.defaultIfBlank(user.path("vip_identity").asText(), "普通用户").toUpperCase());
        info.setExpireAt(parseAliExpireAt(user.path("expire_at")));

        try {
            ObjectNode vip = restTemplate.exchange("https://api.aliyundrive.com/business/v1.0/users/vip/info",
                    HttpMethod.POST, entity, ObjectNode.class).getBody();
            log.debug("Ali VIP info: {}", vip);
            if (vip != null) {
                String identity = vip.path("identity").asText();
                if (StringUtils.isNotBlank(identity)) {
                    info.setVip("member".equalsIgnoreCase(identity) ? "普通用户" : identity.toUpperCase());
                }
                JsonNode vipList = vip.path("vipList");
                JsonNode currentVip = null;
                String vipCode = vip.path("vipCode").asText();
                if (vipList.isArray()) {
                    for (JsonNode item : vipList) {
                        if (vipCode.equals(item.path("code").asText())) {
                            currentVip = item;
                            break;
                        }
                    }
                }
                if (currentVip != null) {
                    String vipName = currentVip.path("name").asText();
                    if (StringUtils.isNotBlank(vipName)) {
                        info.setVip(vipName);
                    }
                    info.setExpireAt(parseAliExpireAt(currentVip.path("expire")));
                }
            }
        } catch (Exception e) {
            log.warn("Ali VIP info query failed: {}", e.getMessage());
        }

        ObjectNode personal = restTemplate.exchange("https://api.aliyundrive.com/v2/databox/get_personal_info", HttpMethod.POST,
                entity, ObjectNode.class).getBody();
        if (personal != null) {
            JsonNode rights = personal.path("personal_rights_info");
            if (!rights.isMissingNode()) {
                String rightsName = rights.path("name").asText("");
                if (StringUtils.isNotBlank(rightsName)) {
                    info.getAddition().put("rightsName", rightsName);
                }
            }
            JsonNode space = personal.path("personal_space_info");
            info.setUsedCapacity(space.path("used_size").asLong(0));
            info.setTotalCapacity(space.path("total_size").asLong(0));
        }
        return info;
    }

    private static String firstNonBlank(JsonNode... nodes) {
        for (JsonNode node : nodes) {
            String value = node == null ? "" : node.asText("").trim();
            if (StringUtils.isNotBlank(value)) {
                return value;
            }
        }
        return "";
    }

    private static Long parseAliExpireAt(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isNumber()) {
            long timestamp = value.asLong();
            return timestamp > 0 ? timestamp : null;
        }
        try {
            return Instant.parse(value.asText()).getEpochSecond();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void securityHardening() {
        String username = settingRepository.findById(ALIST_USERNAME).map(Setting::getValue).orElse("");
        String password = settingRepository.findById(ALIST_PASSWORD).map(Setting::getValue).orElse("");
        if (username.isEmpty() || password.isEmpty()) {
            settingRepository.save(new Setting(ALIST_LOGIN, "true"));
            settingRepository.save(new Setting(ALIST_USERNAME, Utils.generateUsername()));
            settingRepository.save(new Setting(ALIST_PASSWORD, Utils.generateSecurePassword()));
        }
        settingRepository.save(new Setting("security_hardening", ""));
    }

    public void enableLogin() {
        AListLogin login = new AListLogin();
        login.setEnabled(settingRepository.findById(ALIST_LOGIN).map(Setting::getValue).orElse("").equals("true"));
        login.setUsername(settingRepository.findById(ALIST_USERNAME).map(Setting::getValue).orElse(""));
        login.setPassword(settingRepository.findById(ALIST_PASSWORD).map(Setting::getValue).orElse(""));

        try {
            String sql;
            if (!aListLocalService.existsById("x_users", 2)) {
                sql = "INSERT INTO x_users (id,username,password,base_path,role,permission) VALUES (2,'guest','alist_tvbox','/',1,256)";
                aListLocalService.executeUpdate(sql);
            }

            sql = "update x_users set disabled = 1,permission=380 where username = 'admin'";
            aListLocalService.executeUpdate(sql);
            if (login.isEnabled()) {
                log.info("enable AList login: {}", login.getUsername());
                if (login.getUsername().equals("guest")) {
                    sql = "delete from x_users where id = 3";
                    aListLocalService.executeUpdate(sql);
                    sql = "update x_users set disabled = 0 where username = 'guest'";
                    aListLocalService.executeUpdate(sql);
                } else {
                    sql = "update x_users set disabled = 1 where username = 'guest'";
                    aListLocalService.executeUpdate(sql);
                    sql = "delete from x_users where id = 3";
                    aListLocalService.executeUpdate(sql);
                    sql = "INSERT INTO x_users (id,username,password,base_path,role,permission) VALUES (3,'" + sqlEscape(login.getUsername()) + "','" + sqlEscape(login.getPassword()) + "','/',0,380)";
                    aListLocalService.executeUpdate(sql);
                }
            } else {
                log.info("enable AList guest");
                sql = "update x_users set disabled = 0, permission = 368, password = 'alist_tvbox' where username = 'guest'";
                aListLocalService.executeUpdate(sql);
                sql = "delete from x_users where id = 3";
                aListLocalService.executeUpdate(sql);
            }
        } catch (Exception e) {
            log.warn("", e);
        }
        log.info("{} AList user {}", login.isEnabled() ? "enable" : "disable", login.getUsername());
    }

    public void enableMyAli() {
        List<Account> list = accountRepository.findAll();
        log.debug("enableMyAli {}", list.size());
        try {
            for (Account account : list) {
                try {
                    int id = IDX + (account.getId() - 1) * 2;
                    String name = account.getNickname();
                    if (StringUtils.isBlank(name)) {
                        name = String.valueOf(account.getId());
                    }
                    String sql;
                    if (account.isShowMyAli() || account.isMaster() || list.size() == 1) {
                        AliyundriveOpen storage = new AliyundriveOpen(account, "resource");
                        aListLocalService.saveStorage(storage);
                        storage = new AliyundriveOpen(account, "backup");
                        aListLocalService.saveStorage(storage);
                    } else {
                        sql = "DELETE FROM x_storages WHERE id = " + id;
                        aListLocalService.executeUpdate(sql);
                        log.info("remove AList storage {} {}", id, name);
                        sql = "DELETE FROM x_storages WHERE id = " + (id + 1);
                        aListLocalService.executeUpdate(sql);
                        log.info("remove AList storage {} {}", id, name);
                    }
                    log.info("enableMyAli {}", account.isShowMyAli() || account.isMaster());
                } catch (Exception e) {
                    log.warn("", e);
                }
            }
        } catch (Exception e) {
            throw new BadRequestException(e);
        }
    }

    public void updateTokens() {
        aListLocalService.executeUpdate("CREATE TABLE IF NOT EXISTS \"x_tokens\" (`key` text,`value` text,`account_id` integer,`modified` datetime,PRIMARY KEY (`key`))");
        List<Account> list = accountRepository.findAll();
        log.info("updateTokens {}", list.size());
        for (Account account : list) {
            // key 是主键:裸 INSERT 二次启动全部冲突,executeUpdate 又吞错 → AList 侧 token 永远陈旧;先删后插幂等
            aListLocalService.executeUpdate(String.format("DELETE FROM x_tokens WHERE `key` = 'RefreshToken-%d'", account.getId()));
            if (StringUtils.isNotBlank(account.getRefreshToken())) {
                String sql = "INSERT INTO x_tokens VALUES('RefreshToken-%d','%s',%d,'%s')";
                aListLocalService.executeUpdate(String.format(sql, account.getId(), account.getRefreshToken(), account.getId(), getTime(account.getRefreshTokenTime())));
            }
            aListLocalService.executeUpdate(String.format("DELETE FROM x_tokens WHERE `key` = 'RefreshTokenOpen-%d'", account.getId()));
            if (StringUtils.isNotBlank(account.getOpenToken())) {
                String sql = "INSERT INTO x_tokens VALUES('RefreshTokenOpen-%d','%s',%d,'%s')";
                aListLocalService.executeUpdate(String.format(sql, account.getId(), account.getOpenToken(), account.getId(), getTime(account.getOpenTokenTime())));
            }
            if (StringUtils.isNotBlank(account.getAccessToken())) {
                aListLocalService.executeUpdate(String.format("DELETE FROM x_tokens WHERE `key` = 'AccessToken-%d'", account.getId()));
                String sql = "INSERT INTO x_tokens VALUES('AccessToken-%d','%s',%d,'%s')";
                aListLocalService.executeUpdate(String.format(sql, account.getId(), account.getAccessToken(), account.getId(), getTime(account.getAccessTokenTime())));
            }
            if (StringUtils.isNotBlank(account.getOpenAccessToken())) {
                aListLocalService.executeUpdate(String.format("DELETE FROM x_tokens WHERE `key` = 'AccessTokenOpen-%d'", account.getId()));
                String sql = "INSERT INTO x_tokens VALUES('AccessTokenOpen-%d','%s',%d,'%s')";
                aListLocalService.executeUpdate(String.format(sql, account.getId(), account.getOpenAccessToken(), account.getId(), getTime(account.getOpenAccessTokenTime())));
            }
        }
    }

    private OffsetDateTime getTime(Instant time) {
        if (time == null) {
            return OffsetDateTime.now();
        }
        return time.atOffset(ZONE_OFFSET);
    }

    /** executeUpdate 只收裸 SQL:拼接值里的单引号会破坏语句(admin 输入面),按 SQL 字面量转义。 */
    private static String sqlEscape(String value) {
        return value == null ? "" : value.replace("'", "''");
    }

    public AListLogin updateAListLogin(AListLogin login) {
        aListLocalService.validateAListStatus();
        if (login.isEnabled()) {
            if (StringUtils.isBlank(login.getUsername())) {
                throw new BadRequestException("缺少用户名");
            }
            if (StringUtils.isBlank(login.getPassword())) {
                throw new BadRequestException("缺少密码");
            }
            if (login.getUsername().equals("atv") || login.getUsername().equals("admin")) {
                throw new BadRequestException("用户名已被使用");
            }
            if ("guest".equals(login.getUsername())) {
                login.setUsername("dav");
            }
        }

        settingRepository.save(new Setting(ALIST_USERNAME, login.getUsername()));
        settingRepository.save(new Setting(ALIST_PASSWORD, login.getPassword()));
        settingRepository.save(new Setting(ALIST_LOGIN, String.valueOf(login.isEnabled())));

        String token = login();
        AListUser guest = getUser(2, token);
        if (guest != null) {
            guest.setPassword("alist_tvbox");
            guest.setDisabled(login.isEnabled());
            updateUser(guest, token);
        }

        deleteUser(3, token);
        if (login.isEnabled()) {
            AListUser user = new AListUser();
            user.setId(3);
            user.setUsername(login.getUsername());
            user.setPassword(login.getPassword());
            createUser(user, token);
        }
        return login;
    }

    public String login() {
        String username = "atv";
        String password = settingRepository.findById(ATV_PASSWORD).map(Setting::getValue).orElseThrow(BadRequestException::new);
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        LoginResponse response = aListClient.postForObject("/api/auth/login", request, LoginResponse.class);
        log.debug("AList login response: {}", response);
        if (response == null || response.getData() == null || response.getData().getToken() == null) {
            // data 为 null = 登录被拒(401 账号不存在/密码错、429 连续失败锁定);裸 NPE 会吞掉真实原因
            String message = response == null ? "无响应" : response.getCode() + " " + response.getMessage();
            log.error("AList login failed: {}", message);
            throw new BadRequestException("AList 登录失败: " + message);
        }
        return response.getData().getToken();
    }

    private AListUser getUser(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<UserResponse> response = aListClient.exchange("/api/admin/user/get?id=" + id, HttpMethod.GET, entity, UserResponse.class);
        log.info("get AList user {} response: {}", id, response.getBody());
        return response.getBody().getData();
    }

    private void deleteUser(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/user/delete?id=" + id, HttpMethod.POST, entity, String.class);
        log.info("delete AList user {} response: {}", id, response.getBody());
    }

    private void updateUser(AListUser user, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<AListUser> entity = new HttpEntity<>(user, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/user/update", HttpMethod.POST, entity, String.class);
        log.info("update AList user {} response: {}", user.getId(), response.getBody());
    }

    private void createUser(AListUser user, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<AListUser> entity = new HttpEntity<>(user, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/user/create", HttpMethod.POST, entity, String.class);
        log.info("create AList user response: {}", response.getBody());
    }

    public AListLogin getAListLoginInfo() {
        String username = settingRepository.findById(ALIST_USERNAME).map(Setting::getValue).orElse("");
        String password = settingRepository.findById(ALIST_PASSWORD).map(Setting::getValue).orElse("");
        String enabled = settingRepository.findById(ALIST_LOGIN).map(Setting::getValue).orElse("");
        AListLogin login = new AListLogin();
        login.setUsername(username);
        login.setPassword(password);
        login.setEnabled("true".equals(enabled));
        return login;
    }

    public List<CheckinLog> getCheckinLogs(Integer id) {
        Account account = accountRepository.findById(id).orElseThrow(NotFoundException::new);
        Map<Object, Object> map = getAliToken(account.getRefreshToken());
        account.setNickname((String) map.get("nick_name"));
        String accessToken = (String) map.get(ACCESS_TOKEN);
        Map<String, Object> body = new HashMap<>();

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
        headers.set(HttpHeaders.REFERER, Constants.ALIPAN);
        headers.set("X-Canary", "client=web,app=adrive,version=v2.4.0");
        headers.set("X-Device-Id", "MpXKHKnbmzECAavdPTFxqhwD");
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<CheckinResponse> response = restTemplate.exchange("https://member.aliyundrive.com/v2/activity/sign_in_list", HttpMethod.POST, entity, CheckinResponse.class);

        log.debug("sign_in_list: {}", response.getBody());
        List<CheckinLog> list = new ArrayList<>();
        CheckinResult result = response.getBody().getResult();
        if (result.getSignInCount() != account.getCheckinDays()) {
            account.setCheckinDays(result.getSignInCount());
            accountRepository.save(account);
        }
        LocalDate date = LocalDate.now();
        for (Map<String, Object> signInLog : result.getSignInInfos()) {
            date = date.withDayOfMonth(Integer.parseInt(signInLog.get("day").toString()));
            List<Map<String, Object>> rewards = (List<Map<String, Object>>) signInLog.get("rewards");
            CheckinLog log = new CheckinLog();
            log.setDate(date);
            log.setName(rewards.get(0).get("name").toString());
            log.setStatus(rewards.get(0).get("status").toString());
            if ("notStart".equals(log.getStatus())) {
                break;
            }
            list.add(log);

            log = new CheckinLog();
            log.setDate(date);
            log.setName(rewards.get(1).get("name").toString());
            log.setStatus(rewards.get(1).get("status").toString());
            list.add(log);
        }
        return list;
    }

    public CheckinResult checkin(Integer id, boolean force) {
        Account account = accountRepository.findById(id).orElseThrow(NotFoundException::new);
        return checkin(account, force);
    }

    public CheckinResult checkin(Account account, boolean force) {
        if (StringUtils.isBlank(account.getRefreshToken())) {
            return null;
        }
        if (!force) {
            validateCheckinTime(account);
        }

        log.info("checkin for account {}:{}", account.getId(), account.getNickname());
        Map<Object, Object> map = getAliToken(account.getRefreshToken());
        String accessToken = (String) map.get(ACCESS_TOKEN);
        String refreshToken = (String) map.get(REFRESH_TOKEN);
        account.setNickname((String) map.get("nick_name"));
        account.setRefreshToken(refreshToken);
        account.setRefreshTokenTime(Instant.now());

        settingRepository.save(new Setting(REFRESH_TOKEN_TIME, Instant.now().toString()));

        Map<String, Object> body = new HashMap<>();
        body.put(REFRESH_TOKEN, refreshToken);
        body.put("grant_type", REFRESH_TOKEN);
        log.debug("body: {}", body);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, appProperties.getUserAgent());
        headers.set(HttpHeaders.REFERER, Constants.ALIPAN);
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<CheckinResponse> response = restTemplate.exchange("https://member.aliyundrive.com/v1/activity/sign_in_list", HttpMethod.POST, entity, CheckinResponse.class);

        CheckinResult result = response.getBody().getResult();
        Instant now = Instant.now();
        result.setCheckinTime(now);
        account.setCheckinTime(Instant.now());

//        for (Map<String, Object> signInLog : result.getSignInLogs()) {
//            if (signInLog.get("status").equals("normal") && !signInLog.get("isReward").equals(true)) {
//                try {
//                    body = new HashMap<>();
//                    body.put("signInDay", signInLog.get("day"));
//                    log.debug("body: {}", body);
//
//                    headers = new HttpHeaders();
//                    headers.set(HttpHeaders.USER_AGENT, List.of(USER_AGENT));
//                    headers.set(HttpHeaders.REFERER, List.of("https://www.aliyundrive.com/"));
//                    headers.set(HttpHeaders.AUTHORIZATION, List.of("Bearer " + accessToken));
//                    entity = new HttpEntity<>(body, headers);
//                    ResponseEntity<RewardResponse> res = restTemplate.exchange("https://member.aliyundrive.com/v1/activity/sign_in_reward?_rx-s=mobile", HttpMethod.POST, entity, RewardResponse.class);
//                    log.debug("RewardResponse: {}", res.getBody());
//                    log.info("今日签到获得 {} {}", res.getBody().getResult().getName(), res.getBody().getResult().getDescription());
//                } catch (Exception e) {
//                    log.warn("领取奖励失败 {}", signInLog.get("day"), e);
//                }
//            }
//        }

        account.setCheckinDays(result.getSignInCount());
        log.info("{}  签到成功, 本月累计{}天", account.getNickname(), account.getCheckinDays());
        result.setSignInLogs(null);
        result.setNickname(account.getNickname());
        accountRepository.save(account);
        return result;
    }

    private void validateCheckinTime(Account account) {
        Instant checkinTime = account.getCheckinTime();
        if (checkinTime != null) {
            LocalDate time = checkinTime.atZone(ZoneId.of(ZONE_ID)).toLocalDate();
            if (LocalDate.now().isEqual(time)) {
                throw new BadRequestException(account.getNickname() + " 今日已签到");
            }
        }
    }

    public Instant updateScheduleTime(Instant time) {
        LocalTime localTime = time.atZone(ZoneId.of(ZONE_ID)).toLocalTime();
        settingRepository.save(new Setting(SCHEDULE_TIME, time.toString()));
        // 不打断正在执行的那一轮(任务全程读写 H2,interrupt 恰逢 NIO 读页会令 H2 全库 panic),
        // 签到有 validateCheckinTime 幂等防护,跑完自然收敛;新 CronTrigger 接管后续调度
        scheduledFuture.cancel(false);
        scheduledFuture = scheduler.schedule(this::handleScheduleTask, new CronTrigger(String.format("%d %d %d * * ?", localTime.getSecond(), localTime.getMinute(), localTime.getHour())));
        log.info("update schedule time: {}", localTime);
        return time;
    }

    public Account create(AccountDto dto) {
        long count = validateCreate(dto);
        Account account = new Account();
        account.setRefreshToken(dto.getRefreshToken().trim());
        account.setOpenToken(dto.getOpenToken().trim());
        account.setAutoCheckin(dto.isAutoCheckin());
        account.setShowMyAli(dto.isShowMyAli());
        account.setClean(dto.isClean());
        account.setUseProxy(dto.isUseProxy());
        account.setConcurrency(dto.getConcurrency());
        account.setOwnerUid(dto.getOwnerUid());
        account.setShared(dto.isShared());

        // 首个账号自动升 master 仅限全局账号:普通用户开首个个人账号不得抢占全局主账号位
        boolean firstGlobal = count == 0 && account.getOwnerUid() == 0;
        account.setMaster(dto.isMaster() || firstGlobal);
        if (account.isMaster()) {
            account.setShowMyAli(true);
        }
        accountRepository.save(account);

        if (firstGlobal) {
            updateTokens();
            int storageId = IDX + (account.getId() - 1) * 2;
            aListLocalService.setSetting("ali_account_id", String.valueOf(storageId), "number");
        } else if (account.isMaster()) {
            log.info("sync tokens for account {}", account);
            updateMaster(account);
            updateTokenToAList(account);
            updateAliAccountByApi(account);
        }

        checkin(account, false);
        showMyAliWithAPI(account);
        return account;
    }

    private long validateCreate(AccountDto dto) {
        long count = validate(dto);
        if (StringUtils.isNotBlank(dto.getRefreshToken()) && (accountRepository.existsByRefreshToken(dto.getRefreshToken()))) {
            throw new BadRequestException("阿里token重复");
        }
        return count;
    }

    private void updateTokenToAList(Account account) {
        try {
            String token = login();
            updateTokenToAList(account.getId(), "RefreshToken-" + account.getId(), account.getRefreshToken(), account.getRefreshTokenTime(), token);
            updateTokenToAList(account.getId(), "AccessToken-" + account.getId(), account.getAccessToken(), account.getAccessTokenTime(), token);
            updateTokenToAList(account.getId(), "RefreshTokenOpen-" + account.getId(), account.getOpenToken(), account.getOpenTokenTime(), token);
            updateTokenToAList(account.getId(), "AccessTokenOpen-" + account.getId(), account.getOpenAccessToken(), account.getOpenAccessTokenTime(), token);
        } catch (Exception e) {
            log.warn("", e);
        }
    }

    private long validate(AccountDto dto) {
        long count = accountRepository.count();
        if (count == 0) {
            if (StringUtils.isBlank(dto.getRefreshToken())) {
                throw new BadRequestException("阿里token不能为空");
            }
            if (StringUtils.isBlank(dto.getOpenToken())) {
                throw new BadRequestException("开放token不能为空");
            }
        }

        if (StringUtils.isNotBlank(dto.getRefreshToken()) && dto.getRefreshToken().length() > 128) {
            throw new BadRequestException("阿里token长度太长");
        }
        if (StringUtils.isNotBlank(dto.getOpenToken()) && dto.getOpenToken().length() < 128) {
            throw new BadRequestException("开放token长度太短");
        }

        if (StringUtils.isAllBlank(dto.getRefreshToken(), dto.getOpenToken())) {
            throw new BadRequestException("至少需要一个token");
        }
        return count;
    }

    public void updateTokens(Integer id, AccountDto dto) {
        log.debug("update tokens: {} {}", id, dto);

        Account account = accountRepository.findById(id).orElseThrow(NotFoundException::new);

        if (StringUtils.isNotBlank(dto.getRefreshToken())) {
            account.setRefreshToken(dto.getRefreshToken());
            account.setRefreshTokenTime(dto.getRefreshTokenTime());
        }

        if (StringUtils.isNotBlank(dto.getAccessToken())) {
            account.setAccessToken(dto.getAccessToken());
            account.setAccessTokenTime(dto.getAccessTokenTime());
        }

        if (StringUtils.isNotBlank(dto.getOpenToken())) {
            account.setOpenToken(dto.getOpenToken());
            account.setOpenTokenTime(dto.getOpenTokenTime());
        }

        if (StringUtils.isNotBlank(dto.getOpenAccessToken())) {
            account.setOpenAccessToken(dto.getOpenAccessToken());
            account.setOpenAccessTokenTime(dto.getOpenAccessTokenTime());
        }

        accountRepository.save(account);
    }

    public Account update(Integer id, AccountDto dto) {
        validateUpdate(id, dto);

        Account account = accountRepository.findById(id).orElseThrow(NotFoundException::new);
        boolean tokenChanged = !Objects.equals(account.getRefreshToken(), dto.getRefreshToken()) || !Objects.equals(account.getOpenToken(), dto.getOpenToken());
        boolean changed = tokenChanged || account.isMaster() != dto.isMaster();
        boolean aliChanged = tokenChanged
                || account.isShowMyAli() != dto.isShowMyAli()
                || account.isUseProxy() != dto.isUseProxy()
                || !Objects.equals(account.getConcurrency(), dto.getConcurrency());

        account.setRefreshToken(dto.getRefreshToken().trim());
        account.setOpenToken(dto.getOpenToken().trim());
        account.setAutoCheckin(dto.isAutoCheckin());
        account.setShowMyAli(dto.isShowMyAli());
        account.setMaster(dto.isMaster());
        account.setClean(dto.isClean());
        account.setUseProxy(dto.isUseProxy());
        account.setConcurrency(dto.getConcurrency());
        account.setShared(dto.isShared());

        if (changed && account.isMaster()) {
            updateMaster(account);
            updateAliAccountByApi(account);
        }

        if (aliChanged) {
            showMyAliWithAPI(account);
        }

        if (tokenChanged && account.isMaster()) {
            account.setOpenAccessToken("");
            log.info("sync tokens for account {}", account);
            updateTokenToAList(account);
        }

        return accountRepository.save(account);
    }

    private void updateAliAccountByApi(Account account) {
        int storageId = IDX + (account.getId() - 1) * 2;
        int status = aListLocalService.checkStatus();
        if (status == 1) {
            aListLocalService.executeUpdate("UPDATE x_setting_items SET value=" + storageId + " WHERE key = 'ali_account_id'");
            throw new BadRequestException("AList服务启动中");
        }

        String token = status >= 2 ? login() : "";
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        Map<String, Object> body = new HashMap<>();
        body.put("key", "ali_account_id");
        body.put("type", "number");
        body.put("flag", 1);
        body.put("value", String.valueOf(storageId));
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/setting/update", HttpMethod.POST, entity, String.class);
        log.info("updateAliAccountByApi {} response: {}", account.getId(), response.getBody());
    }

    private void updateMaster(Account account) {
        log.info("reset account master");
        List<Account> list = accountRepository.findAll();
        for (Account a : list) {
            a.setMaster(a.getId().equals(account.getId()));
            if (a.isMaster()) {
                a.setShowMyAli(true);
            }
        }
        accountRepository.saveAll(list);
    }

    private void validateUpdate(Integer id, AccountDto dto) {
        validate(dto);
        if (StringUtils.isNotBlank(dto.getRefreshToken())) {
            Account other = accountRepository.findByRefreshToken(dto.getRefreshToken());
            if (other != null && !id.equals(other.getId())) {
                throw new BadRequestException("阿里token重复");
            }
        }
    }

    public void showMyAli(Account account) {
        try {
            if (account.isShowMyAli() || account.isMaster()) {
                AliyundriveOpen storage = new AliyundriveOpen(account, "resource");
                aListLocalService.saveStorage(storage);
                storage = new AliyundriveOpen(account, "backup");
                aListLocalService.saveStorage(storage);
            }
        } catch (Exception e) {
            throw new BadRequestException(e);
        }
    }

    public void showMyAliWithAPI(Account account) {
        int status = aListLocalService.checkStatus();
        if (status == 1) {
            showMyAli(account);
            throw new BadRequestException("AList服务启动中");
        }

        String token = status >= 2 ? login() : "";
        int storageId = IDX + (account.getId() - 1) * 2;
        if (status == 0) {
            aListLocalService.executeUpdate("DELETE FROM x_storages WHERE id = " + storageId);
            aListLocalService.executeUpdate("DELETE FROM x_storages WHERE id = " + (storageId + 1));
        } else {
            deleteStorage(storageId, token);
            deleteStorage(storageId + 1, token);
        }

        try {
            String name = account.getNickname();
            if (StringUtils.isBlank(name)) {
                name = String.valueOf(account.getId());
            }
            if (account.isShowMyAli() || account.isMaster()) {
                AliyundriveOpen storage = new AliyundriveOpen(account, "resource");
                storage.setDisabled(true);
                aListLocalService.saveStorage(storage);
                storage = new AliyundriveOpen(account, "backup");
                storage.setDisabled(true);
                aListLocalService.saveStorage(storage);
                log.info("add AList storage {}", name);
                if (status >= 2) {
                    enableStorage(storageId, token);
                    enableStorage(storageId + 1, token);
                }
            } else {
                log.info("remove AList storage {}", name);
            }
        } catch (Exception e) {
            throw new BadRequestException(e);
        }
    }

    public void enableStorage(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/storage/enable?id=" + id, HttpMethod.POST, entity, String.class);
        log.info("enable AList storage {} response: {}", id, response.getBody());
    }

    public void deleteStorage(Integer id, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<String> entity = new HttpEntity<>(null, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/storage/delete?id=" + id, HttpMethod.POST, entity, String.class);
        log.info("delete AList storage {} response: {}", id, response.getBody());
    }

    public void delete(Integer id) {
        int status = aListLocalService.checkStatus();
        if (status == 1) {
            throw new BadRequestException("AList服务启动中");
        }

        Account account = accountRepository.findById(id).orElse(null);
        if (account != null) {
            // 先清 AList 侧状态再删本地行:AList 失败(启动中/不可用)时行保留,删除可重试
            account.setShowMyAli(false);
            // 删除路径强制走移除分支:主账号若保持 master,showMyAliWithAPI 尾部会把两个阿里 storage 重建+启用,本地行删掉后即成永久孤儿
            account.setMaster(false);
            showMyAliWithAPI(account);
            accountRepository.deleteById(id);
        }
    }

    private void updateTokenToAList(Integer accountId, String key, String value, Instant time, String token) {
        if (StringUtils.isEmpty(value)) {
            log.warn("Token is empty: {} {} ", accountId, key);
            return;
        }
        if (time == null) {
            time = Instant.now();
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        Map<String, Object> body = new HashMap<>();
        body.put("key", key);
        body.put("value", value);
        body.put("accountId", accountId);
        body.put("modified", time.atOffset(ZONE_OFFSET).toString());
        log.debug("updateTokenToAList: {}", body);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        ResponseEntity<String> response = aListClient.exchange("/api/admin/token/update", HttpMethod.POST, entity, String.class);
        log.info("updateTokenToAList {} response: {}", key, response.getBody());
    }

    public String getAliRefreshToken(String id) {
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        // 常量时间比较:secret 校验用 equals 可被计时侧信道逐字节探测
        if (constantTimeEquals(aliSecret, id)) {
            // 凭证同步关闭(#1084):合法密钥也不下发(客户端缓存的旧配置里的注入直链随之失效)
            if (!appProperties.isClientCookieSync()) {
                return null;
            }
            return accountRepository.getFirstByMasterTrue()
                    .map(Account::getRefreshToken)
                    .orElseThrow(NotFoundException::new);
        }
        return null;
    }

    public String getAliOpenRefreshToken(String id) {
        String aliSecret = settingRepository.findById(ALI_SECRET).map(Setting::getValue).orElse("");
        if (constantTimeEquals(aliSecret, id)) {
            if (!appProperties.isClientCookieSync()) {
                return null;
            }
            return accountRepository.getFirstByMasterTrue()
                    .map(Account::getOpenToken)
                    .orElseThrow(NotFoundException::new);
        }
        return null;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return java.security.MessageDigest.isEqual(
                a.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                b.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
