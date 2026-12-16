package cn.har01d.alist_tvbox.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import cn.har01d.alist_tvbox.entity.Plugin;
import cn.har01d.alist_tvbox.entity.PluginRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import cn.har01d.alist_tvbox.exception.NotFoundException;
import cn.har01d.alist_tvbox.model.PluginFilterConfigSchema;
import cn.har01d.alist_tvbox.util.ConfigSchemaParser;
import cn.har01d.alist_tvbox.util.Utils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class PluginService {
    // 清单候选按序探测: v3(含 name/tags 预览元数据) 优先, v2 兜底
    private static final List<String> PLUGIN_INDEX_FILES = List.of("spiders_v3.json", "spiders_v2.json");
    private static final String PLUGIN_INDEX_FILE = "spiders_v2.json";
    // 漫画源(playerContent 返回 pics:// 图集)仅 atv-player 支持渲染, TVBox 系宿主导入后无法播放, 按清单 tags 跳过
    private static final Set<String> UNSUPPORTED_TAGS = Set.of("漫画");
    private static final Pattern PLUGIN_ID = Pattern.compile("(?m)^\\s*//@id:([^\\s]+)\\s*$");
    private static final Pattern PYTHON_PLUGIN_ID = Pattern.compile(
            "(?m)^\\s*PLUGIN_ID\\s*=\\s*['\"]([^'\"]+)['\"]\\s*(?:#.*)?$");
    private static final Pattern PLUGIN_VERSION = Pattern.compile("(?m)^\\s*//@version:(\\d+)\\s*$");
    private static final Pattern PLUGIN_NAME = Pattern.compile("(?m)^\\s*//@name:(.+)\\s*$");
    // spider 插件配置结构声明：脚本顶层 PLUGIN_CONFIG_SCHEMA = { ... }；解析逻辑见 ConfigSchemaParser。
    private static final String PLUGIN_CONFIG_CONST = "PLUGIN_CONFIG_SCHEMA";
    private static final String GITHUB_PROXY = "github_proxy";
    // 订阅源每日自动对齐：仓库地址与开关均由用户在订阅源管理中设置，不内置默认源
    public static final String AUTO_UPDATE_URL_SETTING = "plugin_auto_update_url";
    public static final String AUTO_UPDATE_ENABLED_SETTING = "plugin_auto_update_enabled";

    // 文件-backed 插件：url 形如 /static/plugins/<相对路径>.py，由静态文件目录双向同步管理
    public static final String STATIC_URL_PREFIX = "/static/";
    public static final String FILE_PLUGIN_DIR = "plugins";
    public static final String FILE_PLUGIN_URL_PREFIX = STATIC_URL_PREFIX + FILE_PLUGIN_DIR + "/";
    // 文件-backed 自定义网页源：static/webhome/pages/ 下的 .html 自动注册为订阅源(csp_WebHome 站点)。
    // 页面经 /webhome/** 映射访问(带 no-cache,与内置 app.html 同机制),url 身份仍以 /static/ 前缀落库
    public static final String WEB_PAGE_DIR = "webhome/pages";
    public static final String WEB_PAGE_URL_PREFIX = STATIC_URL_PREFIX + WEB_PAGE_DIR + "/";

    private final PluginRepository pluginRepository;
    private final SettingRepository settingRepository;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final SubscriptionSourceService subscriptionSourceService;
    private final GitHubProxyService gitHubProxyService;

    @Autowired
    public PluginService(PluginRepository pluginRepository,
                         SettingRepository settingRepository,
                         RestTemplateBuilder builder,
                         ObjectMapper objectMapper,
                         TransactionTemplate transactionTemplate,
                         SubscriptionSourceService subscriptionSourceService,
                         GitHubProxyService gitHubProxyService) {
        this.pluginRepository = pluginRepository;
        this.settingRepository = settingRepository;
        this.restTemplate = builder.build();
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.subscriptionSourceService = subscriptionSourceService;
        this.gitHubProxyService = gitHubProxyService;
    }

    public record ImportResult(
            String sourceUrl,
            int createdCount,
            int refreshedCount,
            int skippedCount,
            int failedCount,
            List<String> created,
            List<String> refreshed,
            List<String> skipped,
            List<String> failed
    ) {
    }

    /** 导入前预览条目: 名称/分类/版本/校验与安装状态, 不下载插件本体。status: new|update|latest|unsupported|local|invalid。 */
    public record PluginPreviewEntry(
            String url,
            String file,
            String name,
            String externalId,
            Integer version,
            List<String> tags,
            boolean valid,
            boolean supported,
            boolean installed,
            Integer installedVersion,
            String status
    ) {
    }

    public record PluginPreviewResult(String sourceUrl, List<PluginPreviewEntry> entries) {
    }

    // file: 清单内声明的相对路径(展示用); url: 解析后的插件下载地址(身份/导入用)
    private record ImportEntry(String url, String file, String name, String externalId, Integer version, boolean valid, List<String> tags) {

        boolean hasUnsupportedTag() {
            return !tags.isEmpty() && tags.stream().anyMatch(UNSUPPORTED_TAGS::contains);
        }
    }

    private record DownloadedPlugin(String body, String sourceName, String externalId, Integer version) {
    }

    public List<Plugin> findAll() {
        return pluginRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .peek(this::applyConfigSchema)
                .toList();
    }

    public List<Plugin> findEnabled() {
        return pluginRepository.findByEnabledTrueOrderBySortOrderAscIdAsc();
    }

    @Transactional
    public Plugin create(Plugin plugin) {
        validateUrlUniqueness(plugin.getUrl(), null);
        applyDownloadedPlugin(plugin, downloadPluginData(plugin.getUrl()), null, false);
        validateExternalIdUniqueness(plugin.getExternalId(), null);
        plugin.setEnabled(true);
        plugin.setSortOrder(subscriptionSourceService.nextSortOrder());
        plugin.setLastCheckedAt(OffsetDateTime.now());
        plugin.setLastError("");
        return pluginRepository.save(plugin);
    }

    /**
     * 静态文件目录双向同步入口：按 url 严格匹配 upsert，不发起 HTTP 下载。
     * externalId 与现有不同 url 的插件冲突时丢弃，避免中断 reconcile。
     */
    @Transactional
    public Plugin upsertFromContent(String url, String body) {
        String name = extractPluginName(body);
        if (StringUtils.isBlank(name)) {
            name = deriveSourceName(url);
        }
        DownloadedPlugin downloaded = new DownloadedPlugin(body, name, extractPluginId(body), extractPluginVersion(body));

        Plugin existing = pluginRepository.findFirstByUrlOrderByIdAsc(url).orElse(null);
        if (existing != null) {
            applyDownloadedPlugin(existing, downloaded, null, shouldUpdateName(existing));
            existing.setLastCheckedAt(OffsetDateTime.now());
            existing.setLastError("");
            return pluginRepository.save(existing);
        }

        Plugin plugin = new Plugin();
        plugin.setUrl(url);
        applyDownloadedPlugin(plugin, downloaded, null, false);
        if (StringUtils.isNotBlank(plugin.getExternalId())
                && pluginRepository.findFirstByExternalIdOrderByIdAsc(plugin.getExternalId())
                        .filter(other -> !url.equals(other.getUrl()))
                        .isPresent()) {
            log.warn("externalId [{}] 与现有插件冲突，文件-backed 插件 [{}] 丢弃 externalId", plugin.getExternalId(), url);
            plugin.setExternalId(null);
        }
        plugin.setEnabled(true);
        plugin.setSortOrder(subscriptionSourceService.nextSortOrder());
        plugin.setLastCheckedAt(OffsetDateTime.now());
        plugin.setLastError("");
        return pluginRepository.save(plugin);
    }

    /**
     * 自定义网页源注册(static/webhome/pages/*.html 文件双向同步入口):按 url 匹配 upsert,
     * 不解析内容、不发起下载;重扫时保留用户改过的名称/开关/顺序,仅新建时用文件名兜底。
     */
    @Transactional
    public Plugin upsertWebPage(String url, String fallbackName) {
        Plugin existing = pluginRepository.findFirstByUrlOrderByIdAsc(url).orElse(null);
        if (existing != null) {
            existing.setLastCheckedAt(OffsetDateTime.now());
            existing.setLastError("");
            return pluginRepository.save(existing);
        }
        Plugin plugin = new Plugin();
        plugin.setUrl(url);
        plugin.setName(StringUtils.defaultIfBlank(fallbackName, deriveSourceName(url)));
        plugin.setSourceName(plugin.getName());
        plugin.setEnabled(true);
        plugin.setSortOrder(subscriptionSourceService.nextSortOrder());
        plugin.setLastCheckedAt(OffsetDateTime.now());
        plugin.setLastError("");
        Plugin saved = pluginRepository.save(plugin);
        // 新网页源插到插件区最前(内置源之后、其它插件之前),不沉底;重扫已有条目不重排
        subscriptionSourceService.moveToFrontOfPlugins("plugin-" + saved.getId());
        return saved;
    }

    /** 是否为文件-backed 自定义网页源(区别于 spider 插件,站点走 csp_WebHome 形态)。 */
    public static boolean isWebPagePlugin(Plugin plugin) {
        return plugin != null && plugin.getUrl() != null && plugin.getUrl().startsWith(WEB_PAGE_URL_PREFIX);
    }

    /** 网页源站点 key:web_ + 文件路径 sanitized(非 ASCII/特殊字符折叠为 _,空则回落插件 id)。 */
    public static String webPageSiteKey(Plugin plugin) {
        String name = StringUtils.removeStart(plugin.getUrl(), WEB_PAGE_URL_PREFIX);
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        String key = StringUtils.strip(name.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("_+", "_"), "_");
        return "web_" + (key.isEmpty() ? String.valueOf(plugin.getId()) : key);
    }

    /** 网页源页面访问地址:文件身份 /static/webhome/pages/x.html → 访问 /webhome/pages/x.html(no-cache)。 */
    public static String webPageUrl(Plugin plugin) {
        return "/webhome/" + StringUtils.removeStart(plugin.getUrl(), STATIC_URL_PREFIX + "webhome/");
    }

    @Transactional
    public Plugin update(Integer id, Plugin input) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        boolean urlChanged = !StringUtils.equals(plugin.getUrl(), input.getUrl());
        if (urlChanged) {
            validateUrlUniqueness(input.getUrl(), id);
            plugin.setUrl(input.getUrl());
            applyDownloadedPlugin(plugin, downloadPluginData(input.getUrl()), null, shouldUpdateName(plugin));
            validateExternalIdUniqueness(plugin.getExternalId(), id);
            plugin.setLastCheckedAt(OffsetDateTime.now());
            plugin.setLastError("");
        }
        plugin.setName(StringUtils.defaultIfBlank(input.getName(), plugin.getSourceName()));
        plugin.setEnabled(input.isEnabled());
        plugin.setExtend(input.getExtend());
        Plugin saved = pluginRepository.save(plugin);
        applyConfigSchema(saved);
        return saved;
    }

    @Transactional
    public Plugin refresh(Integer id) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        // 文件-backed 插件直接从磁盘读取，不发起 HTTP 下载
        if (StringUtils.startsWith(plugin.getUrl(), FILE_PLUGIN_URL_PREFIX)) {
            return refresh(plugin, readFileBackedPlugin(plugin));
        }
        return refresh(plugin, null);
    }

    public ImportResult importFromSource(String url) {
        return importFromSource(url, null);
    }

    /**
     * 导入仓库清单。selected 为空/未传 → 全量导入(订阅对齐/兼容旧调用);
     * 传入则只导入勾选的插件地址(导入前预览 UI 勾选后提交)。漫画类条目无论是否勾选一律跳过。
     */
    public ImportResult importFromSource(String url, List<String> selected) {
        String sourceUrl = resolveImportSource(url);
        String payload = downloadText(sourceUrl, "清单文件不可访问");
        List<ImportEntry> pluginUrls = readPluginUrls(payload, sourceUrl);
        Set<String> selectedUrls = selected == null ? null : new LinkedHashSet<>(selected);
        List<String> created = new ArrayList<>();
        List<String> refreshed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (ImportEntry entry : pluginUrls) {
            String normalizedPluginUrl = StringUtils.trimToNull(entry.url());
            if (normalizedPluginUrl == null) {
                continue;
            }
            // 漫画源仅 atv-player 支持渲染, TVBox 系宿主跳过不导入
            if (entry.hasUnsupportedTag()) {
                skipped.add(normalizedPluginUrl);
                continue;
            }
            // 预览勾选导入: 未勾选的条目跳过
            if (selectedUrls != null && !selectedUrls.contains(normalizedPluginUrl)) {
                skipped.add(normalizedPluginUrl);
                continue;
            }
            String dedupeKey = StringUtils.trimToNull(entry.externalId());
            if (dedupeKey == null) {
                dedupeKey = normalizedPluginUrl;
            }
            if (!seen.add(dedupeKey)) {
                skipped.add(normalizedPluginUrl);
                continue;
            }

            try {
                Plugin existing = findExistingPlugin(normalizedPluginUrl, entry.externalId());
                // 用户本地维护的插件(上传的 py / 自定义网页源)即使与仓库条目同 id 也不改写，保持本地版本
                if (existing != null && isUserManagedPlugin(existing)) {
                    skipped.add(normalizedPluginUrl);
                    continue;
                }
                boolean samePluginType = existing != null
                        && isPythonPluginUrl(existing.getUrl()) == isPythonPluginUrl(normalizedPluginUrl);
                if (existing != null && samePluginType
                        && entry.version() != null && entry.version().equals(existing.getVersion())) {
                    backfillImportMetadata(existing, normalizedPluginUrl, entry.externalId());
                    skipped.add(normalizedPluginUrl);
                    continue;
                }

                DownloadedPlugin downloadedPlugin;
                try {
                    downloadedPlugin = downloadPluginData(normalizedPluginUrl);
                } catch (RuntimeException e) {
                    if (existing != null) {
                        transactionTemplate.execute(status -> markRefreshFailure(existing.getId(), e.getMessage()));
                    }
                    throw e;
                }
                if (existing != null) {
                    Plugin plugin = transactionTemplate.execute(status -> {
                        Plugin current = pluginRepository.findById(existing.getId()).orElseThrow(NotFoundException::new);
                        current.setUrl(normalizedPluginUrl);
                        return refresh(current, downloadedPlugin, entry.externalId());
                    });
                    if (plugin != null && StringUtils.isBlank(plugin.getLastError())) {
                        refreshed.add(plugin.getName());
                    } else {
                        failed.add(normalizedPluginUrl + ": " + (plugin == null ? "刷新失败" : plugin.getLastError()));
                    }
                } else {
                    Plugin saved = transactionTemplate.execute(status -> createImportedPlugin(normalizedPluginUrl, downloadedPlugin, entry.externalId(), entry.valid()));
                    if (saved != null) {
                        created.add(saved.getName());
                    }
                }
            } catch (RuntimeException e) {
                failed.add(normalizedPluginUrl + ": " + e.getMessage());
            }
        }

        return new ImportResult(
                sourceUrl,
                created.size(),
                refreshed.size(),
                skipped.size(),
                failed.size(),
                created,
                refreshed,
                skipped,
                failed
        );
    }

    /**
     * 导入前预览: 解析清单但不下载插件本体、不落库, 返回每个爬虫的名称/分类/版本/安装状态,
     * 供前端搜索、筛选、勾选后再按勾选导入(importFromSource(url, selected))。
     */
    public PluginPreviewResult previewFromSource(String url) {
        String sourceUrl = resolveImportSource(url);
        String payload = downloadText(sourceUrl, "清单文件不可访问");
        List<ImportEntry> pluginUrls = readPluginUrls(payload, sourceUrl);
        List<PluginPreviewEntry> entries = new ArrayList<>();
        for (ImportEntry entry : pluginUrls) {
            String normalizedPluginUrl = StringUtils.trimToNull(entry.url());
            if (normalizedPluginUrl == null) {
                continue;
            }
            boolean supported = !entry.hasUnsupportedTag();
            Plugin existing = findExistingPlugin(normalizedPluginUrl, entry.externalId());
            boolean installed = existing != null;
            entries.add(new PluginPreviewEntry(
                    normalizedPluginUrl,
                    entry.file(),
                    resolveDisplayName(entry),
                    entry.externalId(),
                    entry.version(),
                    entry.tags(),
                    entry.valid(),
                    supported,
                    installed,
                    installed ? existing.getVersion() : null,
                    resolvePreviewStatus(entry, supported, existing)
            ));
        }
        return new PluginPreviewResult(sourceUrl, entries);
    }

    // 预览状态优先级: unsupported > local > invalid > new / latest / update
    private String resolvePreviewStatus(ImportEntry entry, boolean supported, Plugin existing) {
        if (!supported) {
            return "unsupported";
        }
        if (existing != null && isUserManagedPlugin(existing)) {
            return "local";
        }
        if (!entry.valid()) {
            return "invalid";
        }
        if (existing == null) {
            return "new";
        }
        if (entry.version() != null && entry.version().equals(existing.getVersion())) {
            return "latest";
        }
        return "update";
    }

    /** 展示名: 清单 name(v3) 优先, v1/v2 无 name 时回退文件名去扩展名(URL 解码)。 */
    private String resolveDisplayName(ImportEntry entry) {
        String name = StringUtils.trimToNull(entry.name());
        if (name != null) {
            return name;
        }
        String raw = StringUtils.defaultIfBlank(entry.file(), entry.url());
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        if (slash >= 0) {
            raw = raw.substring(slash + 1);
        }
        int query = raw.indexOf('?');
        if (query >= 0) {
            raw = raw.substring(0, query);
        }
        int dot = raw.lastIndexOf('.');
        if (dot > 0) {
            raw = raw.substring(0, dot);
        }
        try {
            // URLDecoder 是 query 语义会把 + 解成空格, 先转义保住字面 +
            return URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return raw;
        }
    }

    /**
     * 每日自动对齐入口：按用户在订阅源管理中保存的仓库地址重新执行仓库导入。
     * 无内置默认源——未开启或未配置地址时静默跳过；供定时任务调用，异常只记日志不抛出。
     */
    public void autoSyncFromConfiguredSource() {
        boolean enabled = Boolean.parseBoolean(readSettingValue(AUTO_UPDATE_ENABLED_SETTING));
        String url = readSettingValue(AUTO_UPDATE_URL_SETTING);
        if (!enabled || url.isBlank()) {
            log.debug("plugin auto-sync skipped: enabled={} urlConfigured={}", enabled, !url.isBlank());
            return;
        }
        try {
            ImportResult result = importFromSource(url);
            if (result.failedCount() > 0) {
                log.warn("plugin auto-sync from [{}]: created {} refreshed {} skipped {} failed {} - {}",
                        url, result.createdCount(), result.refreshedCount(), result.skippedCount(), result.failedCount(), result.failed());
            } else {
                log.info("plugin auto-sync from [{}]: created {} refreshed {} skipped {}",
                        url, result.createdCount(), result.refreshedCount(), result.skippedCount());
            }
        } catch (Exception e) {
            log.warn("plugin auto-sync from [{}] failed: {}", url, e.getMessage());
        }
    }

    private String readSettingValue(String name) {
        return settingRepository.findById(name)
                .map(Setting::getValue)
                .map(String::trim)
                .orElse("");
    }

    /** url 落在静态目录(/static/plugins/ 上传、/static/webhome/pages/ 网页源)的插件由本地文件双向同步管理。 */
    private static boolean isUserManagedPlugin(Plugin plugin) {
        String url = plugin.getUrl();
        return url != null && (url.startsWith(FILE_PLUGIN_URL_PREFIX) || url.startsWith(WEB_PAGE_URL_PREFIX));
    }

    @Transactional
    public void reorder(List<Integer> ids) {
        List<Plugin> plugins = new ArrayList<>();
        int order = 1;
        for (Integer id : ids) {
            Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
            plugin.setSortOrder(order++);
            plugins.add(plugin);
        }
        pluginRepository.saveAll(plugins);
    }

    @Transactional
    public void delete(Integer id) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        pluginRepository.delete(plugin);
        subscriptionSourceService.normalizeSortOrders();
    }

    @Transactional
    public int deleteBatch(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        List<Plugin> plugins = pluginRepository.findAllById(ids);
        pluginRepository.deleteAll(plugins);
        subscriptionSourceService.normalizeSortOrders();
        return plugins.size();
    }

    private Plugin createImportedPlugin(String url, DownloadedPlugin downloadedPlugin, String entryExternalId, boolean enabled) {
        Plugin plugin = new Plugin();
        plugin.setUrl(url);
        validateUrlUniqueness(url, null);
        applyDownloadedPlugin(plugin, downloadedPlugin, entryExternalId, false);
        validateExternalIdUniqueness(plugin.getExternalId(), null);
        plugin.setEnabled(enabled);
        plugin.setSortOrder(subscriptionSourceService.nextSortOrder());
        plugin.setLastCheckedAt(OffsetDateTime.now());
        plugin.setLastError("");
        return pluginRepository.save(plugin);
    }

    private Plugin refresh(Plugin plugin, DownloadedPlugin downloadedPlugin) {
        return refresh(plugin, downloadedPlugin, null);
    }

    private Plugin refresh(Plugin plugin, DownloadedPlugin downloadedPlugin, String entryExternalId) {
        try {
            applyDownloadedPlugin(plugin, downloadedPlugin == null ? downloadPluginData(plugin.getUrl()) : downloadedPlugin, entryExternalId, shouldUpdateName(plugin));
            validateExternalIdUniqueness(plugin.getExternalId(), plugin.getId());
            plugin.setLastError("");
        } catch (RuntimeException e) {
            plugin.setLastError(e.getMessage());
        }
        plugin.setLastCheckedAt(OffsetDateTime.now());
        return pluginRepository.save(plugin);
    }

    private Plugin markRefreshFailure(Integer id, String message) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        plugin.setLastError(message);
        plugin.setLastCheckedAt(OffsetDateTime.now());
        return pluginRepository.save(plugin);
    }

    private void backfillImportMetadata(Plugin existing, String url, String externalId) {
        String id = StringUtils.trimToNull(externalId);
        boolean urlChanged = !StringUtils.equals(existing.getUrl(), url);
        boolean externalIdChanged = id != null && !StringUtils.equals(existing.getExternalId(), id);
        if (!urlChanged && !externalIdChanged) {
            return;
        }
        transactionTemplate.execute(status -> {
            Plugin plugin = pluginRepository.findById(existing.getId()).orElseThrow(NotFoundException::new);
            if (urlChanged) {
                plugin.setUrl(url);
            }
            if (externalIdChanged) {
                plugin.setExternalId(id);
                validateExternalIdUniqueness(plugin.getExternalId(), plugin.getId());
            }
            pluginRepository.save(plugin);
            return null;
        });
    }

    private boolean shouldUpdateName(Plugin plugin) {
        return StringUtils.isBlank(plugin.getName()) || StringUtils.equals(plugin.getName(), plugin.getSourceName());
    }

    private void validateUrlUniqueness(String url, Integer currentId) {
        pluginRepository.findFirstByUrlOrderByIdAsc(url).ifPresent(other -> {
            if (currentId == null || !other.getId().equals(currentId)) {
                throw new BadRequestException("插件地址重复");
            }
        });
    }

    private void validateExternalIdUniqueness(String externalId, Integer currentId) {
        String id = StringUtils.trimToNull(externalId);
        if (id == null) {
            return;
        }
        pluginRepository.findFirstByExternalIdOrderByIdAsc(id).ifPresent(other -> {
            if (currentId == null || !other.getId().equals(currentId)) {
                throw new BadRequestException("插件ID重复");
            }
        });
    }

    private Plugin findExistingPlugin(String url, String externalId) {
        String id = StringUtils.trimToNull(externalId);
        if (id != null) {
            Plugin existing = pluginRepository.findFirstByExternalIdOrderByIdAsc(id).orElse(null);
            if (existing != null) {
                return existing;
            }
        }
        return pluginRepository.findFirstByUrlOrderByIdAsc(url).orElse(null);
    }

    private String resolveImportSource(String url) {
        List<String> candidates = resolveImportCandidates(url);
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        for (String candidate : candidates) {
            try {
                String body = restTemplate.getForObject(URI.create(candidate), String.class);
                if (StringUtils.isNotBlank(body)) {
                    return candidate;
                }
            } catch (Exception ignored) {
                // try next candidate
            }
        }
        throw new BadRequestException(PLUGIN_INDEX_FILE + " 不可访问");
    }

    private List<String> resolveImportCandidates(String url) {
        String source = Utils.toAsciiUrl(StringUtils.trimToEmpty(url));
        if (source.isBlank()) {
            throw new BadRequestException("仓库地址不能为空");
        }
        URI uri;
        try {
            uri = URI.create(source);
        } catch (Exception e) {
            throw new BadRequestException("仓库地址不正确", e);
        }
        String matchedIndex = PLUGIN_INDEX_FILES.stream()
                .filter(index -> StringUtils.endsWith(uri.getPath(), "/" + index))
                .findFirst()
                .orElse(null);
        if (!"github.com".equalsIgnoreCase(uri.getHost())) {
            if (matchedIndex != null) {
                return List.of(uri.toString());
            }
            throw new BadRequestException("不支持的仓库地址");
        }
        String[] segments = StringUtils.strip(uri.getPath(), "/").split("/");
        if (segments.length < 2) {
            throw new BadRequestException("GitHub 仓库地址不正确");
        }
        String owner = segments[0];
        String repo = segments[1];
        if (segments.length >= 5 && "raw".equals(segments[2]) && "refs".equals(segments[3]) && matchedIndex != null) {
            return List.of(uri.toString());
        }
        if (segments.length >= 4 && ("blob".equals(segments[2]) || "tree".equals(segments[2]))) {
            return resolveBranchCandidates(owner, repo, segments[3]);
        }
        List<String> candidates = new ArrayList<>();
        for (String branch : List.of("master", "main")) {
            candidates.addAll(resolveBranchCandidates(owner, repo, branch));
        }
        return candidates;
    }

    /** 指定分支的清单候选: v3 优先于 v2。 */
    private List<String> resolveBranchCandidates(String owner, String repo, String branch) {
        return PLUGIN_INDEX_FILES.stream()
                .map(index -> "https://github.com/" + owner + "/" + repo + "/raw/refs/heads/" + branch + "/" + index)
                .toList();
    }

    private String downloadPlugin(String url) {
        return downloadText(url, "插件地址不可访问");
    }

    private DownloadedPlugin downloadPluginData(String url) {
        url = Utils.toAsciiUrl(url);
        String body = downloadPlugin(url);
        String name = extractPluginName(body);
        if (StringUtils.isBlank(name)) {
            name = deriveSourceName(url);
        }
        return new DownloadedPlugin(body, name, extractPluginId(body), extractPluginVersion(body));
    }

    private String downloadText(String url, String message) {
        url = Utils.toAsciiUrl(url);
        // Validate URL to prevent SSRF attacks
        if (!isValidUrl(url)) {
            throw new BadRequestException("Invalid or unsafe URL: " + url);
        }

        // 如果不是 GitHub URL，直接下载
        if (!StringUtils.startsWith(url, "https://github.com/")) {
            try {
                String body = restTemplate.getForObject(URI.create(url), String.class);
                if (StringUtils.isBlank(body)) {
                    throw new BadRequestException(message);
                }
                return body;
            } catch (Exception e) {
                throw new BadRequestException(message, e);
            }
        }

        // GitHub URL - 使用多代理 fallback
        List<String> proxyList = gitHubProxyService.readProxyListFromFile();
        Exception lastException = null;

        if (proxyList.isEmpty()) {
            // 没有配置代理，使用旧逻辑（读取单个代理配置）
            String proxy = settingRepository.findById(GITHUB_PROXY)
                    .map(e -> StringUtils.trimToEmpty(e.getValue()))
                    .orElse("");
            String finalUrl = proxy.isBlank() ? url : StringUtils.appendIfMissing(proxy, "/") + url;
            try {
                String body = restTemplate.getForObject(URI.create(finalUrl), String.class);
                if (StringUtils.isBlank(body)) {
                    throw new BadRequestException(message);
                }
                return body;
            } catch (Exception e) {
                throw new BadRequestException(message, e);
            }
        }

        // 使用配置的多代理列表，逐个尝试（最多 5 个）
        for (int i = 0; i < Math.min(proxyList.size(), 5); i++) {
            String proxy = proxyList.get(i);
            String finalUrl;

            if (proxy == null || proxy.trim().isEmpty()) {
                // 空字符串表示直连
                finalUrl = url;
            } else {
                finalUrl = StringUtils.appendIfMissing(proxy, "/") + url;
            }

            try {
                String body = restTemplate.getForObject(URI.create(finalUrl), String.class);
                if (StringUtils.isNotBlank(body)) {
                    return body;
                }
            } catch (Exception e) {
                lastException = e;
                // 继续尝试下一个代理
            }
        }

        // 所有代理都失败
        throw new BadRequestException(message + " (所有代理均失败)", lastException);
    }

    /**
     * Validate URL to prevent SSRF attacks
     * - Only allow HTTP/HTTPS protocols
     * - Block private IP ranges and localhost
     * - Block special hostnames
     */
    /**
     * Validate URL to prevent access to obviously dangerous endpoints.
     * Simplified for private network deployments - only blocks localhost and metadata endpoints.
     */
    private boolean isValidUrl(String url) {
        return Utils.isSafeExternalUrl(url);
    }

    private DownloadedPlugin readFileBackedPlugin(Plugin plugin) {
        String body = readFileBackedContent(plugin.getUrl());
        String name = extractPluginName(body);
        if (StringUtils.isBlank(name)) {
            name = deriveSourceName(plugin.getUrl());
        }
        return new DownloadedPlugin(body, name, extractPluginId(body), extractPluginVersion(body));
    }

    private String readFileBackedContent(String url) {
        String relative = StringUtils.removeStart(url, STATIC_URL_PREFIX);
        Path base = Utils.getWebPath("static");
        Path file = base.resolve(relative).normalize();
        // plugin.url 来自 DB,导入外部分享的备份可写入 /static/../../ 形态 —— 目录包含校验,
        // 否则 refresh + 公开端点 /plugins/{token}/{id}.txt 组成任意文件读外传链
        if (!file.startsWith(base)) {
            throw new BadRequestException("插件路径越界: " + relative);
        }
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new BadRequestException("插件文件读取失败: " + file, e);
        }
    }

    public String readContent(Integer id) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        if (StringUtils.isBlank(plugin.getContent())) {
            throw new BadRequestException("插件内容为空");
        }
        return plugin.getContent();
    }

    String deriveSourceName(String url) {
        String source = url;
        try {
            String path = URI.create(url).getRawPath();
            if (StringUtils.isNotBlank(path)) {
                source = path;
            }
        } catch (Exception ignored) {
        }
        String raw = source.substring(source.lastIndexOf('/') + 1);
        // URLDecoder 是 query 语义会把 + 解成空格,path 段的 + 是字面字符 —— 先转义保住
        String decoded = URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
        int dot = decoded.lastIndexOf('.');
        return dot > 0 ? decoded.substring(0, dot) : decoded;
    }

    private List<ImportEntry> readPluginUrls(String payload, String sourceUrl) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            // 双形状: v3 信封 {version, generated_at, entries:[...]} 或 v2 顶层数组(兼容第三方仓库)
            JsonNode items;
            if (root.isArray()) {
                items = root;
            } else if (root.isObject() && root.path("entries").isArray()) {
                items = root.path("entries");
            } else {
                throw new BadRequestException("清单文件格式不正确");
            }
            List<ImportEntry> urls = new ArrayList<>();
            for (JsonNode node : items) {
                if (node.isTextual()) {
                    String file = node.asText();
                    urls.add(new ImportEntry(resolvePluginUrl(sourceUrl, file), file, null, null, null, true, List.of()));
                    continue;
                }
                if (node.isObject()) {
                    String file = StringUtils.trimToNull(node.path("file").asText(null));
                    if (file == null) {
                        throw new BadRequestException("清单文件格式不正确");
                    }
                    String name = StringUtils.trimToNull(node.path("name").asText(null));
                    String externalId = StringUtils.trimToNull(node.path("id").asText(null));
                    Integer version = node.path("version").canConvertToInt() ? node.path("version").intValue() : null;
                    boolean valid = !node.has("valid") || node.path("valid").asBoolean(true);
                    urls.add(new ImportEntry(resolvePluginUrl(sourceUrl, file), file, name, externalId, version, valid, readTags(node)));
                    continue;
                }
                throw new BadRequestException("清单文件格式不正确");
            }
            return urls;
        } catch (Exception e) {
            if (e instanceof BadRequestException badRequestException) {
                throw badRequestException;
            }
            throw new BadRequestException("清单文件格式不正确", e);
        }
    }

    /** 清单条目 tags 字段: 数组 ["漫画"] 或逗号串 "漫画,影视"(与加密包 //@tags: 头同构), 缺省空表。 */
    private List<String> readTags(JsonNode node) {
        JsonNode tags = node.path("tags");
        if (tags.isArray()) {
            List<String> result = new ArrayList<>();
            for (JsonNode tag : tags) {
                String value = StringUtils.trimToNull(tag.asText(null));
                if (value != null) {
                    result.add(value);
                }
            }
            return result;
        }
        String text = StringUtils.trimToNull(tags.asText(null));
        if (text == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String tag : text.split(",")) {
            String value = StringUtils.trimToNull(tag);
            if (value != null) {
                result.add(value);
            }
        }
        return result;
    }

    private String resolvePluginUrl(String sourceUrl, String path) {
        String candidate = Utils.toAsciiUrl(StringUtils.trimToEmpty(path));
        if (candidate.isBlank()) {
            throw new BadRequestException(PLUGIN_INDEX_FILE + " 格式不正确");
        }
        return URI.create(sourceUrl).resolve(candidate).toString();
    }

    private Integer extractPluginVersion(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        Matcher matcher = PLUGIN_VERSION.matcher(body);
        if (!matcher.find()) {
            return null;
        }
        return Integer.parseInt(matcher.group(1));
    }

    private String extractPluginId(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        Matcher matcher = PLUGIN_ID.matcher(body);
        if (matcher.find()) {
            return StringUtils.trimToNull(matcher.group(1));
        }
        matcher = PYTHON_PLUGIN_ID.matcher(body);
        return matcher.find() ? StringUtils.trimToNull(matcher.group(1)) : null;
    }

    private String extractPluginName(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        Matcher matcher = PLUGIN_NAME.matcher(body);
        if (!matcher.find()) {
            return null;
        }
        return StringUtils.trimToNull(matcher.group(1));
    }

    private String buildRemoteUrl(String url) {
        if (!StringUtils.startsWith(url, "https://github.com/")) {
            return url;
        }
        String proxy = settingRepository.findById(GITHUB_PROXY)
                .map(e -> StringUtils.trimToEmpty(e.getValue()))
                .orElse("");
        if (proxy.isBlank()) {
            return url;
        }
        return StringUtils.appendIfMissing(proxy, "/") + url;
    }

    static boolean isPythonPluginUrl(String url) {
        String trimmed = StringUtils.trimToEmpty(url);
        try {
            return StringUtils.endsWithIgnoreCase(URI.create(trimmed).getPath(), ".py");
        } catch (IllegalArgumentException e) {
            // 文件名含 []、空格等 URI 非法字符时 URI.create 抛异常(static/plugins/ 扫描出的 url 不编码),
            // 回退字符串判定:误判 false 会让明文 .py 按加密 .txt 下发,客户端解密失败搜索无结果 (#1081)
            String path = trimmed.split("[?#]", 2)[0];
            return StringUtils.endsWithIgnoreCase(path.substring(path.lastIndexOf('/') + 1), ".py");
        }
    }

    private void applyDownloadedPlugin(Plugin plugin, DownloadedPlugin downloadedPlugin, String entryExternalId, boolean updateName) {
        plugin.setSourceName(downloadedPlugin.sourceName());
        if (updateName) {
            plugin.setName(downloadedPlugin.sourceName());
        } else {
            plugin.setName(StringUtils.defaultIfBlank(plugin.getName(), downloadedPlugin.sourceName()));
        }
        plugin.setExternalId(StringUtils.defaultIfBlank(downloadedPlugin.externalId(), entryExternalId));
        plugin.setContent(downloadedPlugin.body());
        plugin.setVersion(downloadedPlugin.version());
        applyConfigSchema(plugin);
    }

    // 从插件脚本内容解析自声明的配置结构并挂到运行时 transient 字段，供前端渲染可视化配置表单。
    private void applyConfigSchema(Plugin plugin) {
        if (plugin == null) {
            return;
        }
        plugin.setConfigSchema(buildConfigSchema(plugin.getContent()));
    }

    private PluginFilterConfigSchema buildConfigSchema(String content) {
        PluginFilterConfigSchema declared = ConfigSchemaParser.parse(content, PLUGIN_CONFIG_CONST);
        if (declared != null) {
            if (StringUtils.isBlank(declared.getDescription())) {
                declared.setDescription("来自插件脚本内声明");
            }
            if (StringUtils.isBlank(declared.getSource())) {
                declared.setSource("declared");
            }
            return declared;
        }
        PluginFilterConfigSchema schema = new PluginFilterConfigSchema();
        schema.setSource("none");
        schema.setDescription("插件未声明配置结构，可直接输入 JSON");
        return schema;
    }

    public PluginFilterConfigSchema readConfigSchema(Integer id) {
        Plugin plugin = pluginRepository.findById(id).orElseThrow(NotFoundException::new);
        return buildConfigSchema(plugin.getContent());
    }
}
