package cn.har01d.alist_tvbox.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import cn.har01d.alist_tvbox.entity.Plugin;
import cn.har01d.alist_tvbox.entity.PluginRepository;
import cn.har01d.alist_tvbox.entity.Setting;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PluginServiceTest {
    @Mock
    private PluginRepository pluginRepository;
    @Mock
    private SettingRepository settingRepository;
    @Mock
    private RestTemplate restTemplate;
    @Mock
    private RestTemplateBuilder builder;
    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private SubscriptionSourceService subscriptionSourceService;
    @Mock
    private GitHubProxyService gitHubProxyService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private PluginService pluginService;

    @BeforeEach
    void setUp() {
        when(builder.build()).thenReturn(restTemplate);
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        lenient().when(subscriptionSourceService.nextSortOrder()).thenReturn(1);
        lenient().when(gitHubProxyService.readProxyListFromFile()).thenReturn(List.of());
        pluginService = new PluginService(pluginRepository, settingRepository, builder, objectMapper, new TransactionTemplate(transactionManager), subscriptionSourceService, gitHubProxyService);
    }

    @Test
    void createShouldStoreDownloadedPluginContentAndDefaultNameFromEncodedFilename() {
        Plugin plugin = new Plugin();
        plugin.setUrl("https://github.com/har01d5/tvbox/raw/refs/heads/master/py/4K%E6%8C%87%E5%8D%97.txt");

        when(pluginRepository.findFirstByUrlOrderByIdAsc(plugin.getUrl())).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("c7070ad448464ec681f205fc849cf8a46621")).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(plugin.getUrl()), String.class)).thenReturn("//@id:c7070ad448464ec681f205fc849cf8a46621\n//@version:4\nplugin-body");
        when(subscriptionSourceService.nextSortOrder()).thenReturn(1);
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> {
            Plugin saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(12);
            }
            return saved;
        });

        Plugin saved = pluginService.create(plugin);

        assertThat(saved.getName()).isEqualTo("4K指南");
        assertThat(saved.getSourceName()).isEqualTo("4K指南");
        assertThat(saved.getExternalId()).isEqualTo("c7070ad448464ec681f205fc849cf8a46621");
        assertThat(saved.getContent()).isEqualTo("//@id:c7070ad448464ec681f205fc849cf8a46621\n//@version:4\nplugin-body");
        assertThat(saved.getVersion()).isEqualTo(4);
        assertThat(saved.isEnabled()).isTrue();
        assertThat(saved.getSortOrder()).isEqualTo(1);
        assertThat(saved.getLastError()).isBlank();
        assertThat(saved.getLastCheckedAt()).isNotNull();
    }

    @Test
    void createShouldStoreRawPythonContentAndClassifyUrlPathWithQuery() {
        String url = "https://example.com/plugins/Demo.PY?raw=1";
        String stableId = "02544b320a6d45de997bc0bd3975d0c060b8";
        String content = "PLUGIN_ID = \"" + stableId + "\"\nclass Spider:\n    pass\n";
        Plugin plugin = new Plugin();
        plugin.setUrl(url);

        when(pluginRepository.findFirstByUrlOrderByIdAsc(url)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc(stableId)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(url), String.class)).thenReturn(content);
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin saved = pluginService.create(plugin);

        assertThat(PluginService.isPythonPluginUrl(url)).isTrue();
        assertThat(saved.getName()).isEqualTo("Demo");
        assertThat(saved.getExternalId()).isEqualTo(stableId);
        assertThat(saved.getContent()).isEqualTo(content);
    }

    @Test
    void createShouldRejectUnreachableUrl() {
        Plugin plugin = new Plugin();
        plugin.setUrl("https://example.com/missing.txt");

        when(pluginRepository.findFirstByUrlOrderByIdAsc(plugin.getUrl())).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(plugin.getUrl()), String.class)).thenThrow(new RuntimeException("404"));

        assertThatThrownBy(() -> pluginService.create(plugin))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("插件地址不可访问");
    }

    @Test
    void refreshShouldOverwriteContentAndKeepCustomName() {
        Plugin plugin = new Plugin();
        plugin.setId(9);
        plugin.setName("我的4K源");
        plugin.setSourceName("4K指南");
        plugin.setUrl("https://example.com/4K%E6%8C%87%E5%8D%97.txt");
        plugin.setContent("old-body");
        plugin.setVersion(4);

        when(pluginRepository.findById(9)).thenReturn(Optional.of(plugin));
        when(restTemplate.getForObject(URI.create(plugin.getUrl()), String.class)).thenReturn("//@version:5\nnew-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin refreshed = pluginService.refresh(9);

        assertThat(refreshed.getName()).isEqualTo("我的4K源");
        assertThat(refreshed.getSourceName()).isEqualTo("4K指南");
        assertThat(refreshed.getContent()).isEqualTo("//@version:5\nnew-body");
        assertThat(refreshed.getVersion()).isEqualTo(5);
        assertThat(refreshed.getLastError()).isBlank();
        assertThat(refreshed.getLastCheckedAt()).isNotNull();
    }

    @Test
    void refreshShouldKeepExistingContentWhenDownloadFails() {
        Plugin plugin = new Plugin();
        plugin.setId(9);
        plugin.setName("4K指南");
        plugin.setSourceName("4K指南");
        plugin.setUrl("https://example.com/4k.txt");
        plugin.setContent("stable-body");

        when(pluginRepository.findById(9)).thenReturn(Optional.of(plugin));
        when(restTemplate.getForObject(URI.create(plugin.getUrl()), String.class)).thenThrow(new RuntimeException("404"));
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin refreshed = pluginService.refresh(9);

        assertThat(refreshed.getContent()).isEqualTo("stable-body");
        assertThat(refreshed.getLastError()).contains("插件地址不可访问");
    }

    @Test
    void refreshShouldReplaceRawPythonContent() {
        Plugin plugin = new Plugin();
        plugin.setId(21);
        plugin.setName("Demo");
        plugin.setSourceName("Demo");
        plugin.setUrl("https://example.com/plugins/demo.py");
        plugin.setContent("old");

        when(pluginRepository.findById(21)).thenReturn(Optional.of(plugin));
        when(restTemplate.getForObject(URI.create(plugin.getUrl()), String.class)).thenReturn("new");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin refreshed = pluginService.refresh(21);

        assertThat(PluginService.isPythonPluginUrl(plugin.getUrl())).isTrue();
        assertThat(refreshed.getContent()).isEqualTo("new");
    }

    @Test
    void deriveSourceNameShouldIgnoreQueryDots() {
        assertThat(pluginService.deriveSourceName(
                "https://example.com/plugins/demo.py?download=release.v1#source"))
                .isEqualTo("demo");
    }

    @Test
    void pythonPluginClassifierShouldRejectTxtAndInvalidUrls() {
        assertThat(PluginService.isPythonPluginUrl("https://example.com/demo.txt")).isFalse();
        assertThat(PluginService.isPythonPluginUrl("not a url")).isFalse();
        assertThat(PluginService.isPythonPluginUrl(null)).isFalse();
    }

    @Test
    void pythonPluginClassifierShouldAcceptUriIllegalCharactersInFileName() {
        // 文件名含 URI 非法字符时 URI.create 抛 Illegal character in path,须回退字符串判定 (#1081)
        assertThat(PluginService.isPythonPluginUrl("/static/plugins/[短]红豆短剧.py")).isTrue();
        assertThat(PluginService.isPythonPluginUrl("/static/plugins/红豆 短剧.py")).isTrue();
        assertThat(PluginService.isPythonPluginUrl("https://example.com/a[b].py?raw=1")).isTrue();
        assertThat(PluginService.isPythonPluginUrl("/static/plugins/[短]红豆短剧.txt")).isFalse();
        assertThat(PluginService.isPythonPluginUrl("/static/plugins/[短]红豆短剧.py.bak")).isFalse();
    }

    @Test
    void updateShouldRedownloadWhenUrlChangesAndReplaceContent() {
        Plugin plugin = new Plugin();
        plugin.setId(15);
        plugin.setName("old");
        plugin.setSourceName("old");
        plugin.setUrl("https://example.com/old.txt");
        plugin.setContent("old-body");

        Plugin input = new Plugin();
        input.setName("");
        input.setUrl("https://example.com/new.txt");
        input.setEnabled(true);
        input.setExtend("token=1");

        when(pluginRepository.findById(15)).thenReturn(Optional.of(plugin));
        when(pluginRepository.findFirstByUrlOrderByIdAsc(input.getUrl())).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(input.getUrl()), String.class)).thenReturn("new-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin updated = pluginService.update(15, input);

        assertThat(updated.getUrl()).isEqualTo("https://example.com/new.txt");
        assertThat(updated.getSourceName()).isEqualTo("new");
        assertThat(updated.getName()).isEqualTo("new");
        assertThat(updated.getContent()).isEqualTo("new-body");
    }

    @Test
    void readContentShouldReturnStoredPluginText() {
        Plugin plugin = new Plugin();
        plugin.setId(21);
        plugin.setContent("plugin-body");

        when(pluginRepository.findById(21)).thenReturn(Optional.of(plugin));

        assertThat(pluginService.readContent(21)).isEqualTo("plugin-body");
    }

    @Test
    void deleteShouldRemovePluginRowWithoutFilesystemCleanup() {
        Plugin plugin = new Plugin();
        plugin.setId(22);

        when(pluginRepository.findById(22)).thenReturn(Optional.of(plugin));

        pluginService.delete(22);

        verify(pluginRepository).delete(plugin);
    }

    @Test
    void deleteShouldRenumberRemainingPlugins() {
        Plugin deleted = new Plugin();
        deleted.setId(22);
        deleted.setSortOrder(2);
        Plugin first = new Plugin();
        first.setId(11);
        first.setSortOrder(1);
        Plugin third = new Plugin();
        third.setId(33);
        third.setSortOrder(3);

        when(pluginRepository.findById(22)).thenReturn(Optional.of(deleted));
        pluginService.delete(22);

        assertThat(first.getSortOrder()).isEqualTo(1);
        verify(subscriptionSourceService).normalizeSortOrders();
    }

    @Test
    void deleteBatchShouldRemoveSelectedPluginsOnly() {
        Plugin first = new Plugin();
        first.setId(1);
        Plugin second = new Plugin();
        second.setId(2);

        when(pluginRepository.findAllById(List.of(1, 2))).thenReturn(List.of(first, second));

        int deleted = pluginService.deleteBatch(List.of(1, 2));

        assertThat(deleted).isEqualTo(2);
        verify(pluginRepository).deleteAll(List.of(first, second));
    }

    @Test
    void deleteBatchShouldRenumberRemainingPlugins() {
        Plugin first = new Plugin();
        first.setId(1);
        Plugin second = new Plugin();
        second.setId(2);
        Plugin remainingFirst = new Plugin();
        remainingFirst.setId(4);
        remainingFirst.setSortOrder(4);
        Plugin remainingSecond = new Plugin();
        remainingSecond.setId(6);
        remainingSecond.setSortOrder(6);

        when(pluginRepository.findAllById(List.of(1, 2))).thenReturn(List.of(first, second));
        int deleted = pluginService.deleteBatch(List.of(1, 2));

        assertThat(deleted).isEqualTo(2);
        verify(subscriptionSourceService).normalizeSortOrders();
    }

    @Test
    void reorderShouldRewriteSortOrderUsingIncomingIds() {
        Plugin first = new Plugin();
        first.setId(1);
        first.setSortOrder(1);
        Plugin second = new Plugin();
        second.setId(2);
        second.setSortOrder(2);

        when(pluginRepository.findById(2)).thenReturn(Optional.of(second));
        when(pluginRepository.findById(1)).thenReturn(Optional.of(first));
        when(pluginRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        pluginService.reorder(List.of(2, 1));

        assertThat(second.getSortOrder()).isEqualTo(1);
        assertThat(first.getSortOrder()).isEqualTo(2);
    }

    @Test
    void importFromSpidersJsonShouldRefreshExistingPluginsAndCreateNewOnes() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String firstPlugin = "https://example.com/a.txt";
        String secondPlugin = "https://example.com/b.txt";
        String payload = """
                [
                  "https://example.com/a.txt",
                  "https://example.com/a.txt",
                  "https://example.com/b.txt"
                ]
                """;
        Plugin existing = new Plugin();
        existing.setId(7);
        existing.setName("a");
        existing.setSourceName("a");
        existing.setUrl(firstPlugin);
        existing.setContent("old-a");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByUrlOrderByIdAsc(firstPlugin)).thenReturn(Optional.of(existing));
        when(pluginRepository.findFirstByUrlOrderByIdAsc(secondPlugin)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(firstPlugin), String.class)).thenReturn("new-a");
        when(restTemplate.getForObject(URI.create(secondPlugin), String.class)).thenReturn("body-b");
        when(pluginRepository.findById(7)).thenReturn(Optional.of(existing));
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.sourceUrl()).isEqualTo(sourceUrl);
        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.refreshedCount()).isEqualTo(1);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(result.failedCount()).isEqualTo(0);
        assertThat(result.created()).containsExactly("b");
        assertThat(result.refreshed()).containsExactly("a");
        assertThat(result.skipped()).containsExactly(firstPlugin);
        assertThat(existing.getContent()).isEqualTo("new-a");
    }

    @Test
    void importFromSpidersJsonShouldSkipComicTaggedEntries() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String baseUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/";
        String comicPlugin = baseUrl + "comic.txt";
        String comicStringTagPlugin = baseUrl + "comic-str.txt";
        String videoPlugin = baseUrl + "video.txt";
        String legacyPlugin = baseUrl + "legacy.txt";
        String payload = """
                [
                  {"id": "id-comic", "version": 1, "file": "comic.txt", "valid": true, "tags": ["漫画"]},
                  {"id": "id-comic-str", "version": 1, "file": "comic-str.txt", "valid": true, "tags": "漫画,影视"},
                  {"id": "id-video", "version": 1, "file": "video.txt", "valid": true, "tags": ["影视"]},
                  {"id": "id-legacy", "version": 1, "file": "legacy.txt", "valid": true}
                ]
                """;

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-video")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-legacy")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(videoPlugin)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(legacyPlugin)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(videoPlugin), String.class)).thenReturn("body-video");
        when(restTemplate.getForObject(URI.create(legacyPlugin), String.class)).thenReturn("body-legacy");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.createdCount()).isEqualTo(2);
        assertThat(result.skippedCount()).isEqualTo(2);
        assertThat(result.failedCount()).isEqualTo(0);
        assertThat(result.created()).containsExactly("video", "legacy");
        assertThat(result.skipped()).containsExactly(comicPlugin, comicStringTagPlugin);
        // 漫画条目不发起任何下载
        verify(restTemplate, never()).getForObject(URI.create(comicPlugin), String.class);
        verify(restTemplate, never()).getForObject(URI.create(comicStringTagPlugin), String.class);
    }

    @Test
    void importFromRepositoryUrlShouldPreferV3ManifestWhenAvailable() {
        String repositoryUrl = "https://github.com/har01d5/tvbox";
        String v3Url = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v3.json";
        String v2Url = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.txt";

        when(restTemplate.getForObject(URI.create(v3Url), String.class)).thenReturn(
                "{\"version\":3,\"generated_at\":\"2026-12-16T12:00:00+08:00\",\"entries\":["
                        + "{\"id\":\"id-demo\",\"version\":1,\"file\":\"py/demo.txt\",\"valid\":true,\"tags\":[\"影视\"],\"name\":\"示例\"}]}");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(repositoryUrl);

        assertThat(result.sourceUrl()).isEqualTo(v3Url);
        assertThat(result.created()).containsExactly("demo");
        // v3 命中后不再回退 v2
        verify(restTemplate, never()).getForObject(URI.create(v2Url), String.class);
    }

    @Test
    void importFromRepositoryUrlShouldFallBackToV2WhenV3Missing() {
        String repositoryUrl = "https://github.com/har01d5/tvbox";
        String v3Url = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v3.json";
        String v2Url = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://example.com/demo.txt";

        when(restTemplate.getForObject(URI.create(v3Url), String.class)).thenThrow(new RuntimeException("404"));
        when(restTemplate.getForObject(URI.create(v2Url), String.class)).thenReturn("[\"" + pluginUrl + "\"]");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(repositoryUrl);

        assertThat(result.sourceUrl()).isEqualTo(v2Url);
        assertThat(result.created()).containsExactly("demo");
    }

    @Test
    void previewFromSourceShouldReturnEntriesWithStatusNameAndTags() {
        String sourceUrl = "https://example.com/repo/spiders_v3.json";
        String newPlugin = "https://example.com/repo/py/new.txt";
        String updatePlugin = "https://example.com/repo/py/update.txt";
        String latestPlugin = "https://example.com/repo/py/latest.txt";
        String comicPlugin = "https://example.com/repo/py/comic.txt";
        String invalidPlugin = "https://example.com/repo/py/invalid.txt";
        String localPlugin = "https://example.com/repo/py/local.txt";
        String legacyPlugin = "https://example.com/repo/py/%E5%BD%B1%E8%A7%86.txt";
        // v3 结构性信封: {version, generated_at, entries}
        String payload = """
                {
                  "version": 3,
                  "generated_at": "2026-12-16T12:00:00+08:00",
                  "entries": [
                    {"id": "id-new", "version": 1, "file": "py/new.txt", "valid": true, "tags": ["影视"], "name": "新影视"},
                    {"id": "id-update", "version": 2, "file": "py/update.txt", "valid": true, "tags": ["网盘"]},
                    {"id": "id-latest", "version": 2, "file": "py/latest.txt", "valid": true, "tags": ["音乐"]},
                    {"id": "id-comic", "version": 1, "file": "py/comic.txt", "valid": true, "tags": ["漫画"], "name": "漫画源"},
                    {"id": "id-invalid", "version": 1, "file": "py/invalid.txt", "valid": false, "tags": ["影视"]},
                    {"id": "id-local", "version": 3, "file": "py/local.txt", "valid": true, "tags": ["影视"]},
                    "py/影视.txt"
                  ]
                }
                """;

        Plugin installedUpdate = new Plugin();
        installedUpdate.setId(11);
        installedUpdate.setUrl(updatePlugin);
        installedUpdate.setVersion(1);
        Plugin installedLatest = new Plugin();
        installedLatest.setId(12);
        installedLatest.setUrl(latestPlugin);
        installedLatest.setVersion(2);
        Plugin installedLocal = new Plugin();
        installedLocal.setId(13);
        installedLocal.setUrl(localPlugin);
        installedLocal.setVersion(3);
        Plugin userManaged = new Plugin();
        userManaged.setId(14);
        userManaged.setUrl("/static/plugins/local.py");
        userManaged.setVersion(1);

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-new")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-update")).thenReturn(Optional.of(installedUpdate));
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-latest")).thenReturn(Optional.of(installedLatest));
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-comic")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-invalid")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("id-local")).thenReturn(Optional.of(userManaged));
        when(pluginRepository.findFirstByUrlOrderByIdAsc(newPlugin)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(comicPlugin)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(invalidPlugin)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(legacyPlugin)).thenReturn(Optional.empty());

        PluginService.PluginPreviewResult result = pluginService.previewFromSource(sourceUrl);

        assertThat(result.sourceUrl()).isEqualTo(sourceUrl);
        assertThat(result.entries()).hasSize(7);
        List<String> statuses = result.entries().stream().map(PluginService.PluginPreviewEntry::status).toList();
        assertThat(statuses).containsExactly("new", "update", "latest", "unsupported", "invalid", "local", "new");
        List<Boolean> supportedFlags = result.entries().stream().map(PluginService.PluginPreviewEntry::supported).toList();
        assertThat(supportedFlags).containsExactly(true, true, true, false, true, true, true);

        PluginService.PluginPreviewEntry first = result.entries().get(0);
        assertThat(first.url()).isEqualTo(newPlugin);
        assertThat(first.name()).isEqualTo("新影视");
        assertThat(first.tags()).containsExactly("影视");
        assertThat(first.valid()).isTrue();
        assertThat(first.installed()).isFalse();
        assertThat(first.installedVersion()).isNull();

        PluginService.PluginPreviewEntry update = result.entries().get(1);
        assertThat(update.installed()).isTrue();
        assertThat(update.installedVersion()).isEqualTo(1);
        assertThat(update.version()).isEqualTo(2);

        // v2 条目无 name → 文件名去扩展; v1 纯字符串条目 → URL 解码后的文件名
        assertThat(result.entries().get(1).name()).isEqualTo("update");
        assertThat(result.entries().get(6).name()).isEqualTo("影视");
        assertThat(result.entries().get(6).externalId()).isNull();
    }

    @Test
    void importFromSourceShouldImportOnlySelectedUrls() {
        String sourceUrl = "https://example.com/repo/spiders_v3.json";
        String firstPlugin = "https://example.com/repo/py/a.txt";
        String secondPlugin = "https://example.com/repo/py/b.txt";
        String thirdPlugin = "https://example.com/repo/py/c.txt";
        // v3 信封形状
        String payload = """
                {
                  "version": 3,
                  "generated_at": "2026-12-16T12:00:00+08:00",
                  "entries": [
                    {"id": "id-a", "version": 1, "file": "py/a.txt", "valid": true, "tags": ["影视"]},
                    {"id": "id-b", "version": 1, "file": "py/b.txt", "valid": true, "tags": ["影视"]},
                    {"id": "id-c", "version": 1, "file": "py/c.txt", "valid": true, "tags": ["影视"]}
                  ]
                }
                """;

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        for (String pluginUrl : List.of(firstPlugin, secondPlugin)) {
            when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        }
        // 未勾选的 c 条目在查询前即被跳过, 勿 stub findByUrl(否则 UnnecessaryStubbing)
        when(restTemplate.getForObject(URI.create(firstPlugin), String.class)).thenReturn("body-a");
        when(restTemplate.getForObject(URI.create(secondPlugin), String.class)).thenReturn("body-b");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl, List.of(firstPlugin, secondPlugin));

        assertThat(result.createdCount()).isEqualTo(2);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(result.created()).containsExactly("a", "b");
        assertThat(result.skipped()).containsExactly(thirdPlugin);
        // 未勾选条目不下载
        verify(restTemplate, never()).getForObject(URI.create(thirdPlugin), String.class);
    }

    @Test
    void importFromRepositoryUrlShouldResolveRootSpidersJson() {
        String repositoryUrl = "https://github.com/har01d5/tvbox";
        String resolvedUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://example.com/demo.txt";

        when(restTemplate.getForObject(URI.create(resolvedUrl), String.class)).thenReturn("[\"" + pluginUrl + "\"]");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(repositoryUrl);

        assertThat(result.sourceUrl()).isEqualTo(resolvedUrl);
        assertThat(result.created()).containsExactly("demo");
    }

    @Test
    void importFromSourceShouldAcceptChineseCharactersInUrl() {
        String sourceUrl = "https://example.com/我的仓库/spiders_v2.json";
        String encodedSourceUrl = "https://example.com/%E6%88%91%E7%9A%84%E4%BB%93%E5%BA%93/spiders_v2.json";
        String pluginUrl = "https://example.com/demo.txt";

        when(restTemplate.getForObject(URI.create(encodedSourceUrl), String.class)).thenReturn("[\"" + pluginUrl + "\"]");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.created()).containsExactly("demo");
    }

    @Test
    void createShouldUseGithubProxyForGithubUrlsWithoutChangingStoredUrl() {
        String url = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.txt";
        String proxiedUrl = "https://gh-proxy.org/" + url;
        Plugin plugin = new Plugin();
        plugin.setUrl(url);

        when(settingRepository.findById("github_proxy")).thenReturn(Optional.of(new Setting("github_proxy", "https://gh-proxy.org/")));
        when(pluginRepository.findFirstByUrlOrderByIdAsc(url)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(proxiedUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Plugin saved = pluginService.create(plugin);

        assertThat(saved.getUrl()).isEqualTo(url);
        verify(restTemplate).getForObject(URI.create(proxiedUrl), String.class);
        verify(restTemplate, never()).getForObject(URI.create(url), String.class);
    }

    @Test
    void importFromStringSpidersJsonShouldResolveRelativePathsAgainstRepositoryRoot() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.txt";

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn("[\"py/demo.txt\"]");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.created()).containsExactly("demo");
    }

    @Test
    void importFromObjectSpidersJsonShouldUseFileFieldAndResolveRelativePaths() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String relativePluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/relative.txt";
        String absolutePluginUrl = "https://example.com/absolute.txt";
        String payload = """
                [
                  {"version": 1, "file": "py/relative.txt"},
                  {"version": 2, "file": "https://example.com/absolute.txt"}
                ]
                """;

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByUrlOrderByIdAsc(relativePluginUrl)).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(absolutePluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(relativePluginUrl), String.class)).thenReturn("//@version:1\nrelative-body");
        when(restTemplate.getForObject(URI.create(absolutePluginUrl), String.class)).thenReturn("//@version:2\nabsolute-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.created()).containsExactly("relative", "absolute");
    }

    @Test
    void importFromObjectSpidersJsonShouldRefreshExistingPluginByExternalId() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String oldPluginUrl = "https://example.com/old.txt";
        String newPluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/new.txt";
        String payload = """
                [
                  {"id": "c7070ad448464ec681f205fc849cf8a46621", "version": 2, "file": "py/new.txt"}
                ]
                """;
        Plugin existing = new Plugin();
        existing.setId(17);
        existing.setExternalId("c7070ad448464ec681f205fc849cf8a46621");
        existing.setName("old");
        existing.setSourceName("old");
        existing.setUrl(oldPluginUrl);
        existing.setVersion(1);
        existing.setContent("old-body");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("c7070ad448464ec681f205fc849cf8a46621")).thenReturn(Optional.of(existing));
        when(pluginRepository.findById(17)).thenReturn(Optional.of(existing));
        when(restTemplate.getForObject(URI.create(newPluginUrl), String.class)).thenReturn("//@id:c7070ad448464ec681f205fc849cf8a46621\n//@version:2\nnew-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.createdCount()).isEqualTo(0);
        assertThat(result.refreshed()).containsExactly("new");
        assertThat(existing.getUrl()).isEqualTo(newPluginUrl);
        assertThat(existing.getExternalId()).isEqualTo("c7070ad448464ec681f205fc849cf8a46621");
        assertThat(existing.getContent()).contains("new-body");
    }

    @Test
    void importFromObjectSpidersJsonShouldDeduplicateEntriesByExternalId() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String firstPluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/first.txt";
        String secondPluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/second.txt";
        String payload = """
                [
                  {"id": "c7070ad448464ec681f205fc849cf8a46621", "version": 1, "file": "py/first.txt"},
                  {"id": "c7070ad448464ec681f205fc849cf8a46621", "version": 1, "file": "py/second.txt"}
                ]
                """;

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("c7070ad448464ec681f205fc849cf8a46621")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(firstPluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(firstPluginUrl), String.class)).thenReturn("//@id:c7070ad448464ec681f205fc849cf8a46621\n//@version:1\nfirst-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.created()).containsExactly("first");
        assertThat(result.skipped()).containsExactly(secondPluginUrl);
        verify(restTemplate, never()).getForObject(URI.create(secondPluginUrl), String.class);
    }

    @Test
    void importFromObjectSpidersJsonShouldCreateInvalidPluginAsDisabled() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/invalid.txt";
        String payload = """
                [
                  {"version": 1, "valid": false, "file": "py/invalid.txt"}
                ]
                """;

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("//@version:1\ninvalid-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.created()).containsExactly("invalid");
        assertThat(result.failedCount()).isEqualTo(0);
        verify(pluginRepository).save(argThat(plugin ->
                plugin.getUrl().equals(pluginUrl)
                        && !plugin.isEnabled()
                        && Integer.valueOf(1).equals(plugin.getVersion())));
    }

    @Test
    void importFromObjectSpidersJsonShouldKeepExistingEnabledStateWhenRefreshing() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/existing.txt";
        String payload = """
                [
                  {"version": 2, "valid": false, "file": "py/existing.txt"}
                ]
                """;
        Plugin existing = new Plugin();
        existing.setId(13);
        existing.setName("existing");
        existing.setSourceName("existing");
        existing.setUrl(pluginUrl);
        existing.setVersion(1);
        existing.setEnabled(true);
        existing.setContent("old");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.of(existing));
        when(pluginRepository.findById(13)).thenReturn(Optional.of(existing));
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("//@version:2\nnew-body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.refreshed()).containsExactly("existing");
        assertThat(existing.isEnabled()).isTrue();
        assertThat(existing.getVersion()).isEqualTo(2);
    }

    @Test
    void importFromObjectSpidersJsonShouldSkipRefreshWhenVersionMatches() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/relative.txt";
        String payload = """
                [
                  {"version": 4, "file": "py/relative.txt"}
                ]
                """;
        Plugin existing = new Plugin();
        existing.setId(11);
        existing.setName("relative");
        existing.setSourceName("relative");
        existing.setUrl(pluginUrl);
        existing.setVersion(4);
        existing.setContent("stable");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.of(existing));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.createdCount()).isEqualTo(0);
        assertThat(result.refreshedCount()).isEqualTo(0);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(result.failedCount()).isEqualTo(0);
        assertThat(existing.getContent()).isEqualTo("stable");
        verify(restTemplate, never()).getForObject(URI.create(pluginUrl), String.class);
    }

    @Test
    void importShouldRefreshWhenSameVersionChangesBetweenTxtAndPython() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String oldPluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.txt";
        String newPluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.py";
        String externalId = "demo-id";
        String payload = "[{\"id\":\"" + externalId + "\",\"version\":1,\"file\":\"py/demo.py\"}]";
        Plugin existing = new Plugin();
        existing.setId(12);
        existing.setName("demo");
        existing.setSourceName("demo");
        existing.setExternalId(externalId);
        existing.setUrl(oldPluginUrl);
        existing.setVersion(1);
        existing.setContent("encrypted-text");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc(externalId)).thenReturn(Optional.of(existing));
        when(restTemplate.getForObject(URI.create(newPluginUrl), String.class)).thenReturn("class Spider: pass");
        when(pluginRepository.findById(12)).thenReturn(Optional.of(existing));
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.refreshed()).containsExactly("demo");
        assertThat(existing.getUrl()).isEqualTo(newPluginUrl);
        assertThat(existing.getContent()).isEqualTo("class Spider: pass");
    }

    @Test
    void importFromObjectSpidersJsonShouldBackfillExternalIdWhenVersionMatchesExistingUrl() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/relative.txt";
        String payload = """
                [
                  {"id": "c7070ad448464ec681f205fc849cf8a46621", "version": 4, "file": "py/relative.txt"}
                ]
                """;
        Plugin existing = new Plugin();
        existing.setId(11);
        existing.setName("relative");
        existing.setSourceName("relative");
        existing.setUrl(pluginUrl);
        existing.setVersion(4);
        existing.setContent("stable");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("c7070ad448464ec681f205fc849cf8a46621")).thenReturn(Optional.empty());
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.of(existing));
        when(pluginRepository.findById(11)).thenReturn(Optional.of(existing));
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(existing.getExternalId()).isEqualTo("c7070ad448464ec681f205fc849cf8a46621");
        assertThat(existing.getContent()).isEqualTo("stable");
        verify(restTemplate, never()).getForObject(URI.create(pluginUrl), String.class);
    }

    @Test
    void importFromSourceShouldRejectUnsupportedUrl() {
        assertThatThrownBy(() -> pluginService.importFromSource("https://example.com/spiders.json"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("不支持");
    }

    @Test
    void importFromSpidersJsonShouldReportFailedRefreshes() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://example.com/a.txt";
        Plugin existing = new Plugin();
        existing.setId(8);
        existing.setName("a");
        existing.setSourceName("a");
        existing.setUrl(pluginUrl);
        existing.setContent("stable");

        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.of(existing));
        when(pluginRepository.findById(8)).thenReturn(Optional.of(existing));
        when(restTemplate.getForObject(any(URI.class), eq(String.class))).thenAnswer(invocation -> {
            URI uri = invocation.getArgument(0);
            if (URI.create(sourceUrl).equals(uri)) {
                return "[\"" + pluginUrl + "\"]";
            }
            if (URI.create(pluginUrl).equals(uri)) {
                throw new RuntimeException("404");
            }
            return null;
        });
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        assertThat(result.createdCount()).isEqualTo(0);
        assertThat(result.refreshedCount()).isEqualTo(0);
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(result.failed().getFirst()).contains(pluginUrl);
        assertThat(existing.getContent()).isEqualTo("stable");
        assertThat(existing.getLastError()).contains("插件地址不可访问");
    }

    @Test
    void upsertWebPageInsertsNewRowAtFrontOfPlugins() {
        when(pluginRepository.findFirstByUrlOrderByIdAsc("/static/webhome/pages/emby.html")).thenReturn(Optional.empty());
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> {
            Plugin saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(5);
            }
            return saved;
        });

        Plugin result = pluginService.upsertWebPage("/static/webhome/pages/emby.html", "emby");

        assertThat(result.getUrl()).isEqualTo("/static/webhome/pages/emby.html");
        assertThat(result.getName()).isEqualTo("emby");
        // 新建落插件区最前(内置源之后、其它插件之前),不沉底
        verify(subscriptionSourceService).moveToFrontOfPlugins("plugin-5");
    }

    @Test
    void upsertWebPageRescanKeepsPosition() {
        Plugin existing = new Plugin();
        existing.setId(5);
        existing.setUrl("/static/webhome/pages/emby.html");
        existing.setName("emby");
        when(pluginRepository.findFirstByUrlOrderByIdAsc("/static/webhome/pages/emby.html")).thenReturn(Optional.of(existing));
        when(pluginRepository.save(existing)).thenReturn(existing);

        pluginService.upsertWebPage("/static/webhome/pages/emby.html", "emby");

        // 重扫只刷新检查时间,不重排用户调过的顺序
        verify(subscriptionSourceService, never()).moveToFrontOfPlugins(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void importShouldNotRepointUserManagedFilePlugins() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/new.txt";
        String payload = """
                [
                  {"id": "abc123", "version": 2, "file": "py/new.txt"}
                ]
                """;
        Plugin local = new Plugin();
        local.setId(9);
        local.setExternalId("abc123");
        local.setName("local");
        local.setSourceName("local");
        local.setUrl("/static/plugins/local.py");
        local.setVersion(1);
        local.setContent("local-body");

        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn(payload);
        when(pluginRepository.findFirstByExternalIdOrderByIdAsc("abc123")).thenReturn(Optional.of(local));

        PluginService.ImportResult result = pluginService.importFromSource(sourceUrl);

        // 用户上传的 file-backed 插件即使与仓库条目同 id 也不被改写/下载
        assertThat(result.skipped()).containsExactly(pluginUrl);
        assertThat(result.createdCount()).isZero();
        assertThat(result.refreshedCount()).isZero();
        assertThat(local.getUrl()).isEqualTo("/static/plugins/local.py");
        assertThat(local.getContent()).isEqualTo("local-body");
        verify(restTemplate, never()).getForObject(URI.create(pluginUrl), String.class);
    }

    @Test
    void autoSyncShouldImportFromConfiguredSource() {
        String sourceUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/spiders_v2.json";
        String pluginUrl = "https://github.com/har01d5/tvbox/raw/refs/heads/master/py/demo.txt";
        when(settingRepository.findById(PluginService.AUTO_UPDATE_ENABLED_SETTING))
                .thenReturn(Optional.of(new Setting(PluginService.AUTO_UPDATE_ENABLED_SETTING, "true")));
        when(settingRepository.findById(PluginService.AUTO_UPDATE_URL_SETTING))
                .thenReturn(Optional.of(new Setting(PluginService.AUTO_UPDATE_URL_SETTING, sourceUrl)));
        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenReturn("[\"py/demo.txt\"]");
        when(pluginRepository.findFirstByUrlOrderByIdAsc(pluginUrl)).thenReturn(Optional.empty());
        when(restTemplate.getForObject(URI.create(pluginUrl), String.class)).thenReturn("body");
        when(pluginRepository.save(any(Plugin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        pluginService.autoSyncFromConfiguredSource();

        verify(pluginRepository).save(any(Plugin.class));
    }

    @Test
    void autoSyncShouldSkipWhenDisabledOrMissingUrl() {
        when(settingRepository.findById(PluginService.AUTO_UPDATE_ENABLED_SETTING))
                .thenReturn(Optional.of(new Setting(PluginService.AUTO_UPDATE_ENABLED_SETTING, "false")));

        pluginService.autoSyncFromConfiguredSource();

        verify(restTemplate, never()).getForObject(any(URI.class), eq(String.class));
    }

    @Test
    void autoSyncShouldSwallowImportFailure() {
        String sourceUrl = "https://example.com/repo/spiders_v2.json";
        when(settingRepository.findById(PluginService.AUTO_UPDATE_ENABLED_SETTING))
                .thenReturn(Optional.of(new Setting(PluginService.AUTO_UPDATE_ENABLED_SETTING, "true")));
        when(settingRepository.findById(PluginService.AUTO_UPDATE_URL_SETTING))
                .thenReturn(Optional.of(new Setting(PluginService.AUTO_UPDATE_URL_SETTING, sourceUrl)));
        when(restTemplate.getForObject(URI.create(sourceUrl), String.class)).thenThrow(new RuntimeException("boom"));

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> pluginService.autoSyncFromConfiguredSource());
    }
}
