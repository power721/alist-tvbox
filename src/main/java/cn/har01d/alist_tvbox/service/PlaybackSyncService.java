package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.auth.TokenService;
import cn.har01d.alist_tvbox.config.AppProperties;
import cn.har01d.alist_tvbox.dto.playback.PlaybackDeleteInput;
import cn.har01d.alist_tvbox.dto.playback.PlaybackScopeDto;
import cn.har01d.alist_tvbox.dto.playback.PlaybackSyncInput;
import cn.har01d.alist_tvbox.dto.playback.PlaybackSyncPage;
import cn.har01d.alist_tvbox.dto.playback.PlaybackTokenDto;
import cn.har01d.alist_tvbox.entity.History;
import cn.har01d.alist_tvbox.entity.HistoryRepository;
import cn.har01d.alist_tvbox.entity.PlaybackChangeSequence;
import cn.har01d.alist_tvbox.entity.PlaybackChangeSequenceRepository;
import cn.har01d.alist_tvbox.entity.PlaybackToken;
import cn.har01d.alist_tvbox.entity.PlaybackTokenRepository;
import cn.har01d.alist_tvbox.entity.PlaybackTombstone;
import cn.har01d.alist_tvbox.entity.PlaybackTombstoneRepository;
import cn.har01d.alist_tvbox.entity.Subscription;
import cn.har01d.alist_tvbox.entity.SubscriptionRepository;
import cn.har01d.alist_tvbox.exception.UserUnauthorizedException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static cn.har01d.alist_tvbox.util.Constants.USER_TOKEN_PREFIX;

/**
 * 多端播放记录同步核心服务。
 * <p>
 * 本服务**显式接收 uid**(由 controller 从令牌解析),不读取 {@code SecurityContextHolder},
 * 故可在 {@code permitAll} 的令牌端点安全调用。
 * <p>
 * 身份 = (uid, sourceKind, sourceKey, vodId);冲突 = updatedAt LWW;删除 = 90 天墓碑。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlaybackSyncService {
    private static final long TOMBSTONE_TTL_MS = 90L * 24 * 60 * 60 * 1000;
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;
    private static final int SYNC_HISTORY_LIMIT = 100;
    private static final String SCOPE_ALL = "all";
    private static final String SCOPE_SITE = "site";
    private static final String SCOPE_ITEM = "item";
    private static final String KIND_SITE = "site";
    private static final String KIND_SPIDER_PLUGIN = "spider_plugin";
    private static final Set<String> TELEGRAM_SITE_KEYS = Set.of(
            "csp_TgDouBan", "csp_TgSearch", "csp_TgWeb", "csp_FishPanSou", "csp_FishPanSouGroup");
    private static final Set<String> BROWSE_SITE_KEYS = Set.of("csp_AList", "csp_XiaoYa");
    // 网页端可直接播放的站点 key:电报系 + 浏览系 + 追剧媒体库 + atv-player(TvBox)/电报频道。供「网页播放」筛选。
    private static final Set<String> WEB_PLAYABLE_SITE_KEYS;
    static {
        Set<String> keys = new HashSet<>(TELEGRAM_SITE_KEYS);
        keys.addAll(BROWSE_SITE_KEYS);
        keys.add("TvBox");
        keys.add("csp_TgChannel");
        keys.add("csp_Media");
        WEB_PLAYABLE_SITE_KEYS = Set.copyOf(keys);
    }

    private final HistoryRepository historyRepository;
    private final PlaybackTokenRepository tokenRepository;
    private final PlaybackTombstoneRepository tombstoneRepository;
    private final PlaybackChangeSequenceRepository changeSequenceRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final TokenService tokenService;
    private final AppProperties appProperties;
    private final ProxyService proxyService;
    // 启动触发须走代理开启事务:@Transactional 经自调用不生效,悲观锁 nextChangeSeq
    // 在无事务下抛 TransactionRequiredException。ObjectProvider 延迟解析避免自环
    // (native 下不用 @Lazy 具体类代理)。
    private final ObjectProvider<PlaybackSyncService> self;

    private final Cache<String, Boolean> idempotency = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofHours(24))
            .maximumSize(50_000)
            .build();

    // 网盘播放 id 的 proxyId → 规范文件路径(含未命中缓存),进度 tick 高频 upsert 不应每次查库
    private final Cache<Integer, Optional<String>> drivePathById = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(10_000)
            .build();

    // ── 令牌解析(双源:playback_token 表 ∪ session) ──────────────────────────

    /** 令牌解析结果:uid + 订阅分区(空=uid 级,所有订阅互通;非空=按 vod token 分区)。 */
    public record TokenIdentity(int uid, String syncScope) {
    }

    public TokenIdentity resolveIdentity(String token) {
        if (token == null || token.isBlank()) {
            throw new UserUnauthorizedException("缺少播放同步令牌", 40100);
        }
        PlaybackToken pt = tokenRepository.findByToken(token).orElse(null);
        if (pt != null) {
            // 采样写 lastUsedAt:进度 tick 秒级高频,每次校验都 UPDATE 是写放大;5 分钟一跳足够观测活性
            long now = System.currentTimeMillis();
            if (now - pt.getLastUsedAt() > 300_000) {
                pt.setLastUsedAt(now);
                tokenRepository.save(pt);
            }
            return new TokenIdentity(pt.getUid(), pt.getSyncScope());
        }
        try {
            // session 令牌(网页/atv-player 未带 vod token 时):无分区归属,按 uid 级处理。
            // 客户端带上具体 vod token 时走上面的 playback_token 路径,拿到该订阅的分区。
            return new TokenIdentity(tokenService.extractToken(token).getUserId(), null);
        } catch (Exception e) {
            throw new UserUnauthorizedException("播放同步令牌无效", 40100, e);
        }
    }

    public int resolveUid(String token) {
        return resolveIdentity(token).uid();
    }

    // ── PUSH:upsert / delete ───────────────────────────────────────────────

    @Transactional
    public void apply(TokenIdentity id, Map<String, Object> record, String eventId, String dedupeKey) {
        // PUSH 始终落库:网页端自身的续看进度不应受跨端同步开关影响。
        // 跨端分发(PULL)仍由 playbackSyncEnabled 在 pull() 门控;令牌派发由 SubscriptionService 门控。
        applyRecord(id, record, eventId, dedupeKey);
        trimHistory(id.uid(), id.syncScope());
    }

    @Transactional
    public void applyAll(TokenIdentity id, List<Map<String, Object>> records) {
        if (records != null) {
            for (Map<String, Object> record : records) {
                applyRecord(id, record, null, null);
            }
        }
        // 每 tick 全量拉取看着重,但 trim 恒把表压在 ~SYNC_HISTORY_LIMIT 量级,扫描有界;
        // 计数触发会让「单批灌 151 条裁到 100」的窗口语义破坏(测试即契约),保持逐次 trim
        trimHistory(id.uid(), id.syncScope());
    }

    private void applyRecord(TokenIdentity id, Map<String, Object> record, String eventId, String dedupeKey) {
        if (record == null || record.isEmpty()) {
            return;
        }
        if (isDelete(record)) {
            delete(id.uid(), id.syncScope(), PlaybackDeleteInput.fromMap(record));
            return;
        }
        upsert(id.uid(), id.syncScope(), PlaybackSyncInput.fromMap(record), eventId, dedupeKey);
    }

    /** 同步数据每个分区按播放时间排序只保留最新 100 条；窗口外记录直接丢弃。 */
    private void trimHistory(int uid, String syncScope) {
        List<History> rows = new ArrayList<>(
                findAllSync(uid, syncScope, Sort.unsorted()));
        rows.sort(Comparator.comparingLong(this::timeOf).reversed());
        // 去重身份必须带 syncScope:uid 级 trim 覆盖全部分区,同一剧集在不同分区是两条独立记录,
        // 按 (kind,key,vodId) 去重会把 scoped 分区的行误删
        Set<TrimIdentity> identities = new HashSet<>();
        List<History> removed = new ArrayList<>();
        for (History row : rows) {
            if (!identities.add(new TrimIdentity(row.getSyncScope(), row.getSourceKind(), row.getSourceKey(), row.getVodId()))
                    || identities.size() > SYNC_HISTORY_LIMIT) {
                removed.add(row);
            }
        }
        if (!removed.isEmpty()) {
            historyRepository.deleteAll(removed);
            log.debug("trimmed playback sync history: uid={} scope={} removed={}", uid, syncScope, removed.size());
        }
    }

    private record TrimIdentity(String syncScope, String sourceKind, String sourceKey, String vodId) {
    }

    private void upsert(int uid, String syncScope, PlaybackSyncInput in, String eventId, String dedupeKey) {
        if (in.getVodId() == null || in.getVodId().isBlank()) {
            log.debug("skip upsert: missing vodId (uid={})", uid);
            return;
        }
        normalizeSource(in);
        canonicalizeDrivePath(in);
        String sourceKind = in.getSourceKind() != null ? in.getSourceKind() : KIND_SITE;
        String dedupe = dedupeKey != null && !dedupeKey.isBlank() ? dedupeKey
                : (eventId != null && !eventId.isBlank() ? eventId : null);
        if (dedupe != null) {
            String cacheKey = uid + ":" + syncScope + ":" + dedupe;
            if (idempotency.getIfPresent(cacheKey) != null) {
                return;
            }
            markIdempotentAfterCommit(cacheKey);
        }

        long now = System.currentTimeMillis();
        long updatedAt = in.getUpdatedAt() > 0 ? in.getUpdatedAt() : now;
        // 序列表既分配游标也充当同步写入的全局互斥锁。必须先加锁再读墓碑/历史:
        // 否则两个事务都可能先读到“不存在”,随后各建一行;DELETE 与 UPSERT 也可能交错复活旧数据。
        long changeSeq = nextChangeSeq();

        long deletedAt = tombstoneWatermark(uid, syncScope, sourceKind, in.getSourceKey(), in.getVodId());
        if (updatedAt <= deletedAt) {
            log.debug("skip resurrect (tombstone newer): uid={} site={} vodId={}", uid, in.getSiteKey(), in.getVodId());
            return;
        }

        List<History> matches = findByIdentity(uid, syncScope, sourceKind, in.getSourceKey(), in.getVodId());
        // ── site/spider_plugin 孪生折叠 ──
        // 安卓宿主 syncer 对未注册的插件源(externalId 非 32 位纯 hex,如 UUID/自定义串)会把
        // atv-player 上报的 spider_plugin 记录误判为 site 身份回灌。存在另一身份的孪生行时
        // 统一收敛到 spider_plugin(真实来源端身份),避免同 (sourceKey, vodId) 出现重复条目。
        if (KIND_SITE.equals(sourceKind)) {
            List<History> pluginTwins = findByIdentity(uid, syncScope, KIND_SPIDER_PLUGIN, in.getSourceKey(), in.getVodId());
            if (!pluginTwins.isEmpty()) {
                sourceKind = KIND_SPIDER_PLUGIN;
                matches = pluginTwins;
            }
        } else if (KIND_SPIDER_PLUGIN.equals(sourceKind)) {
            List<History> siteTwins = findByIdentity(uid, syncScope, KIND_SITE, in.getSourceKey(), in.getVodId());
            History newestTwin = newestHistory(siteTwins);
            if (newestTwin != null && updatedAt >= timeOf(newestTwin)) {
                historyRepository.deleteAll(siteTwins);
            }
        }
        History exist = newestHistory(matches);
        deleteDuplicateHistories(matches, exist);
        // csp_Media 的选集 id 有两种并存形态:webhtv 原生播放写入 msubep-{sub}-{ep}@{线路}@{序号},
        // spider 详情播放写入 msubep-{sub}-{ep}。占位动作 id(msubstat-/msubinspect-/msubinfo-
        // 等)不是真实播放,整体拒收,不再落成播放记录。
        if (KIND_SITE.equals(sourceKind) && "csp_Media".equals(in.getSourceKey())
                && mediaEpisodeNumberOf(in.getEpisodeUrl()) == null) {
            log.debug("skip media non-episode url: uid={} vodId={} url={}",
                    uid, in.getVodId(), in.getEpisodeUrl());
            return;
        }
        if (exist != null) {
            long existTime = timeOf(exist);
            if (updatedAt < existTime) {
                log.debug("skip not newer: uid={} site={} vodId={} remote={} local={}", uid, in.getSiteKey(), in.getVodId(), updatedAt, existTime);
                return;
            }
            if (updatedAt == existTime) {
                String sourceName = in.getSourceName() == null ? null : clamp(in.getSourceName(), 255);
                if (sourceName != null && !sourceName.isBlank() && !sourceName.equals(exist.getSourceName())) {
                    exist.setSourceName(sourceName);
                    exist.setChangeSeq(changeSeq);
                    historyRepository.save(exist);
                    log.debug("repaired source name: uid={} site={} vodId={} sourceName={}",
                            uid, in.getSiteKey(), in.getVodId(), sourceName);
                } else {
                    log.debug("skip not newer: uid={} site={} vodId={} remote={} local={}",
                            uid, in.getSiteKey(), in.getVodId(), updatedAt, existTime);
                }
                return;
            }
            if (isMediaEpisodeRegression(in, exist)) {
                // jar 同步通道(clientKey 为空)的本地行可能是别的端进度同步前的残留:宿主按它
                // 续播会刷新 createTime,带着新时间戳的旧行会赢下 LWW,把其他端已推进的集数
                // 整体回退(86 集被残留的第 1 集推回)。集数落后且来自 jar 通道时拒收;
                // webhtv 原生通道(clientKey 有值)是用户当下真实操作(含主动重看),放行。
                log.info("skip media episode regression: uid={} vodId={} remote={}({}) local={}({})",
                        uid, in.getVodId(),
                        in.getEpisodeUrl(), in.getEpisode(), exist.getEpisodeUrl(), exist.getEpisode());
                return;
            }
        }

        History h = exist != null ? exist : new History();
        if (exist == null) {
            h.setUid(uid);
            h.setSyncScope(syncScope);
            h.setSourceKind(sourceKind);
            h.setSourceKey(in.getSourceKey());
            h.setVodId(in.getVodId());
            h.setKey(buildKey(sourceKind, in.getSourceKey(), in.getVodId()));
        } else {
            // 旧行还没有规范路径时按其 episodeUrl 惰性回填,供下面的同文件比较使用
            if (exist.getDrivePath() == null) {
                DriveRef existRef = resolveDriveRef(exist.getEpisodeUrl());
                if (existRef != null) {
                    exist.setDriveShareKey(existRef.shareKey());
                    exist.setDrivePath(existRef.path());
                }
            }
            // 上报端(FongMi 宿主)看不见这些导航坐标,且播放内容已切换到别的资源;
            // 保留旧值会把"夸克S02的坐标 + 百度S01的内容"拼进同一条记录,误导其他端续播。
            if (in.getSourceGroupIndex() == null && in.getSourceIndex() == null && in.getDriveDirId() == null
                    && isDifferentContent(in, exist)) {
                h.setSourceGroupIndex(null);
                h.setSourceIndex(null);
                h.setDriveDirId(null);
            }
        }
        if (in.getVodName() != null) {
            h.setVodName(clamp(in.getVodName(), 255));
        }
        if (in.getSourceName() != null) {
            h.setSourceName(clamp(in.getSourceName(), 255));
        }
        // 图片是 URL:截断只会得到坏链接,超长干脆不写
        if (in.getVodPic() != null && in.getVodPic().length() <= 255) {
            h.setVodPic(in.getVodPic());
        }
        if (in.getVodFlag() != null) {
            h.setVodFlag(clamp(in.getVodFlag(), 255));
        }
        if (in.getEpisodeName() != null) {
            h.setVodRemarks(clamp(in.getEpisodeName(), 255));
        }
        if (in.getEpisode() != null) {
            h.setEpisode(in.getEpisode());
        }
        if (in.getEpisodeUrl() != null) {
            h.setEpisodeUrl(in.getEpisodeUrl());
        }
        if (in.getSpeed() > 0) {
            h.setSpeed(in.getSpeed());
        }
        // 跳过点仅在非零时更新:避免每个播放 tick 用 0 覆盖已设置的片头/片尾
        if (in.getOpeningMs() > 0) {
            h.setOpening(in.getOpeningMs());
        }
        if (in.getEndingMs() > 0) {
            h.setEnding(in.getEndingMs());
        }
        // completed:夹紧到结尾
        if (in.isCompleted() && in.getDurationMs() > 0) {
            h.setPosition(in.getDurationMs());
        } else {
            h.setPosition(in.getPositionMs());
        }
        h.setDuration(in.getDurationMs());
        h.setClientKey(clamp(in.getClientKey(), 64));
        if (in.getPlaylistIndex() != null) {
            h.setPlaylistIndex(in.getPlaylistIndex());
        }
        if (in.getSourceGroupIndex() != null) {
            h.setSourceGroupIndex(in.getSourceGroupIndex());
        }
        if (in.getSourceIndex() != null) {
            h.setSourceIndex(in.getSourceIndex());
        }
        if (in.getSourceSubgroupIndex() != null) {
            h.setSourceSubgroupIndex(in.getSourceSubgroupIndex());
        }
        if (in.getSourceSubgroupName() != null) {
            h.setSourceSubgroupName(clamp(in.getSourceSubgroupName(), 255));
        }
        if (in.getDriveDirId() != null) {
            h.setDriveDirId(in.getDriveDirId());
        }
        if (in.getDriveShareKey() != null) {
            h.setDriveShareKey(clamp(in.getDriveShareKey(), 255));
        }
        if (in.getDrivePath() != null) {
            h.setDrivePath(in.getDrivePath());
        }
        h.setUpdatedAt(updatedAt);
        h.setChangeSeq(changeSeq);
        h.setCreateTime(updatedAt);
        historyRepository.save(h);
    }

    /**
     * 删除事件。scope 决定作用域,不是所有 scope 都带条目身份:
     * all 清空该用户全部记录、site 清空某来源、item(默认)按 (kind,key,vodId) 删单条。
     */
    @Transactional
    public void delete(int uid, String syncScope, PlaybackDeleteInput in) {
        normalizeSource(in);
        String sourceKind = in.getSourceKind() != null ? in.getSourceKind() : KIND_SITE;
        long deletedAt = in.getDeletedAt() > 0 ? in.getDeletedAt() : System.currentTimeMillis();
        String scope = in.getScope() == null ? SCOPE_ITEM : in.getScope().trim().toLowerCase();
        long changeSeq = nextChangeSeq();
        switch (scope) {
            case SCOPE_ALL -> deleteAll(uid, syncScope, deletedAt, changeSeq);
            case SCOPE_SITE -> deleteSite(uid, syncScope, sourceKind, in.getSourceKey(), deletedAt, changeSeq);
            default -> deleteItem(uid, syncScope, sourceKind, in, deletedAt, changeSeq);
        }
    }

    private void deleteAll(int uid, String syncScope, long deletedAt, long changeSeq) {
        PlaybackTombstone tomb = findAllTomb(uid, syncScope);
        if (tomb == null) {
            tomb = new PlaybackTombstone();
            tomb.setUid(uid);
            tomb.setSyncScope(syncScope);
            tomb.setScope(SCOPE_ALL);
        }
        forceUidGlobalScope(tomb, syncScope);
        saveTombstone(tomb, deletedAt, changeSeq);
        removeHistory(findAllSync(uid, syncScope, Sort.unsorted()), deletedAt);
    }

    private void deleteSite(int uid, String syncScope, String sourceKind, String sourceKey, long deletedAt, long changeSeq) {
        if (sourceKey == null || sourceKey.isBlank()) {
            log.debug("skip site delete: missing sourceKey (uid={})", uid);
            return;
        }
        PlaybackTombstone tomb = findSiteTomb(uid, syncScope, sourceKind, sourceKey);
        if (tomb == null) {
            tomb = new PlaybackTombstone();
            tomb.setUid(uid);
            tomb.setSyncScope(syncScope);
            tomb.setScope(SCOPE_SITE);
            tomb.setSourceKind(sourceKind);
            tomb.setSourceKey(sourceKey);
        }
        forceUidGlobalScope(tomb, syncScope);
        saveTombstone(tomb, deletedAt, changeSeq);
        removeHistory(findBySite(uid, syncScope, sourceKind, sourceKey), deletedAt);
    }

    private void deleteItem(int uid, String syncScope, String sourceKind, PlaybackDeleteInput in, long deletedAt, long changeSeq) {
        if (in.getVodId() == null || in.getVodId().isBlank()) {
            log.debug("skip item delete: missing vodId (uid={})", uid);
            return;
        }
        List<History> histories = findByIdentity(uid, syncScope, sourceKind, in.getSourceKey(), in.getVodId());
        // ── 孪生重定向(与 upsert 折叠对称)──
        // 未注册的自定义形态 externalId(如 kkdy-…)在安卓 syncer 端判不出插件身份,删除以
        // site 身份上报:site 墓碑挡不住 spider_plugin 的后续上报 → 记录被 atv-player 复活。
        // site 删除遇到同身份插件行时重定向到插件身份;反向删除顺带清掉 site 孪生残留,
        // 避免只删一半留下幽灵重复条目。
        if (KIND_SITE.equals(sourceKind)) {
            List<History> pluginTwins = findByIdentity(uid, syncScope, KIND_SPIDER_PLUGIN, in.getSourceKey(), in.getVodId());
            if (!pluginTwins.isEmpty()) {
                sourceKind = KIND_SPIDER_PLUGIN;
                histories = mergeTwins(histories, pluginTwins);
            }
        } else if (KIND_SPIDER_PLUGIN.equals(sourceKind)) {
            List<History> siteTwins = findByIdentity(uid, syncScope, KIND_SITE, in.getSourceKey(), in.getVodId());
            if (!siteTwins.isEmpty()) {
                histories = mergeTwins(histories, siteTwins);
            }
        }
        List<PlaybackTombstone> tombstones = findTombsByIdentity(uid, syncScope, sourceKind, in.getSourceKey(), in.getVodId());
        PlaybackTombstone tomb = newestTombstone(tombstones);
        if (isDeleteEcho(tomb)) {
            log.info("skip delete echo: uid={} kind={} key={} vodId={} lastEffectiveMs={}",
                    uid, sourceKind, in.getSourceKey(), in.getVodId(),
                    tomb.getChangeSeq() == null ? -1L : System.currentTimeMillis() - tomb.getChangeSeq());
            return;
        }
        if (tomb == null) {
            tomb = new PlaybackTombstone();
            tomb.setUid(uid);
            tomb.setSyncScope(syncScope);
            tomb.setScope(SCOPE_ITEM);
            tomb.setSourceKind(sourceKind);
            tomb.setSourceKey(in.getSourceKey());
            tomb.setVodId(in.getVodId());
        }
        forceUidGlobalScope(tomb, syncScope);
        String historyKey = portableHistoryKey(sourceKind, in.getSourceKey(), in.getVodId(), in.getHistoryKey());
        if (historyKey != null) {
            tomb.setHistoryKey(historyKey);
        }
        saveTombstone(tomb, deletedAt, changeSeq);
        if (tombstones.size() > 1) {
            PlaybackTombstone keep = tomb;
            tombstoneRepository.deleteAll(tombstones.stream().filter(row -> row != keep).toList());
        }
        removeHistory(histories, deletedAt);
    }

    private void saveTombstone(PlaybackTombstone tomb, long deletedAt, long changeSeq) {
        if (deletedAt > tomb.getDeletedAt()) {
            tomb.setDeletedAt(deletedAt);
            tomb.setChangeSeq(changeSeq);
        } else if (tomb.getChangeSeq() == null) {
            tomb.setChangeSeq(changeSeq);
        }
        tomb.setExpireAt(tomb.getDeletedAt() + TOMBSTONE_TTL_MS);
        tombstoneRepository.save(tomb);
    }

    /**
     * uid 级删除(management/网页,syncScope=null)复用到一个 scoped 墓碑时,必须把它降级回 uid 全局分区
     * (sync_scope=NULL),否则该删除只对原分区可见,其他 scoped 客户端收不到 → 记录被下次 PUSH 复活。
     * scoped 调用不动墓碑既有分区,避免把全局墓碑“俘获”进某个分区。
     */
    private void forceUidGlobalScope(PlaybackTombstone tomb, String syncScope) {
        if (syncScope == null) {
            tomb.setSyncScope(null);
        }
    }

    /**
     * LWW:只删不比该删除事件更新的记录。墓碑仅能挡住后续的过期 upsert,
     * 无法还原已被删掉的行,所以迟到的删除必须在此让位于更新的本地记录。
     */
    private void removeHistory(List<History> rows, long deletedAt) {
        List<History> stale = new ArrayList<>();
        for (History h : rows) {
            if (timeOf(h) <= deletedAt) {
                stale.add(h);
            } else {
                log.debug("keep newer history: uid={} vodId={} local={} delete={}",
                        h.getUid(), h.getVodId(), timeOf(h), deletedAt);
            }
        }
        if (!stale.isEmpty()) {
            historyRepository.deleteAll(stale);
        }
    }

    /** 删除路径的孪生合并:两类身份的行一并进入删除候选。 */
    private List<History> mergeTwins(List<History> rows, List<History> twins) {
        if (rows.isEmpty()) {
            return twins;
        }
        List<History> merged = new ArrayList<>(rows);
        merged.addAll(twins);
        return merged;
    }

    /**
     * 同一身份的重复 item 删除按回声丢弃:异常/旧版客户端会把同一条删除事件每分钟重发,
     * 且每次携带新的 deletedAt,把其他端刚复活的记录再杀掉。墓碑的 changeSeq 由
     * nextChangeSeq() 分配(与墙钟同源、单调递增),可视为该身份上次删除生效的时间;
     * 窗口内的重复删除不落墓碑、不删行。真实用户几乎不会在窗口内反复删除同一部剧,
     * 确需再次删除时等窗口过后自然生效。
     */
    private boolean isDeleteEcho(PlaybackTombstone tomb) {
        long throttle = appProperties.getPlaybackDeleteThrottleMs();
        if (throttle <= 0 || tomb == null || tomb.getChangeSeq() == null) {
            return false;
        }
        return System.currentTimeMillis() - tomb.getChangeSeq() < throttle;
    }

    /** 覆盖某条目的最新删除时间:item ∪ site ∪ all 三种作用域取最大值(同分区内)。 */
    private long tombstoneWatermark(int uid, String syncScope, String sourceKind, String sourceKey, String vodId) {
        long watermark = 0;
        PlaybackTombstone item = newestTombstone(findTombsByIdentity(uid, syncScope, sourceKind, sourceKey, vodId));
        if (item != null) {
            watermark = item.getDeletedAt();
        }
        if (sourceKey != null) {
            PlaybackTombstone site = findSiteTomb(uid, syncScope, sourceKind, sourceKey);
            if (site != null && site.getDeletedAt() > watermark) {
                watermark = site.getDeletedAt();
            }
        }
        PlaybackTombstone all = findAllTomb(uid, syncScope);
        if (all != null && all.getDeletedAt() > watermark) {
            watermark = all.getDeletedAt();
        }
        return watermark;
    }

    // ── PULL:游标增量下发 ─────────────────────────────────────────────────

    /**
     * 游标增量下发。items 与 tombstones 必须作为**同一条按时间排序的变更流**截断:
     * 两边各自截断、游标取两边最大值时,较新的墓碑会把未下发的 history 尾巴推过游标,
     * 而后续查询用的是 GreaterThan,那些记录将被永久跳过。
     * 同一时间戳的变更整组下发(组内无法用 GreaterThan 断点续传),故允许轻微超出 limit。
     */
    public PlaybackSyncPage pull(int uid, long since, int limit, String sourceKind) {
        return pull(uid, null, since, limit, sourceKind, null, false);
    }

    /** 返回该用户数据库中的全部同步记录，仅供诊断；不应用同步窗口和分页限制。 */
    @Transactional(readOnly = true)
    public List<PlaybackSyncInput> listAll(int uid) {
        return historyRepository.findAllByUidAndSourceKindIsNotNull(
                        uid, Sort.by(Sort.Direction.DESC, "updatedAt", "id"))
                .stream()
                .map(this::toInput)
                .toList();
    }

    /** 分页返回该用户数据库中的同步记录，页码从 0 开始。 */
    @Transactional(readOnly = true)
    public Page<PlaybackSyncInput> list(int uid, int page, int pageSize) {
        return list(uid, page, pageSize, false, null);
    }

    /** 分页返回该用户数据库中的同步记录，页码从 0 开始。 */
    @Transactional(readOnly = true)
    public Page<PlaybackSyncInput> list(int uid, int page, int pageSize, boolean webPlayable) {
        return list(uid, page, pageSize, webPlayable, null);
    }

    /**
     * 分页返回该用户数据库中的同步记录，页码从 0 开始。
     *
     * @param webPlayable true = 仅返回网页端可播放的来源(「网页播放」tab);false = 全部(「多端同步」tab)
     * @param scope 同步分区筛选:null/空白 = 全部;"-" = uid 级(syncScope 为空,全局互通);其它 = 精确匹配
     */
    @Transactional(readOnly = true)
    public Page<PlaybackSyncInput> list(int uid, int page, int pageSize, boolean webPlayable, String scope) {
        int safePage = Math.max(page, 0);
        int safePageSize = pageSize > 0 && pageSize <= MAX_LIMIT ? pageSize : DEFAULT_LIMIT;
        PageRequest pageable = PageRequest.of(safePage, safePageSize,
                Sort.by(Sort.Direction.DESC, "updatedAt", "id"));
        Page<History> rows;
        if (scope != null && !scope.isBlank()) {
            String trimmed = scope.trim();
            rows = "-".equals(trimmed)
                    ? historyRepository.findPageByUidAndSourceKindIsNotNullAndSyncScopeIsNull(uid, pageable)
                    : historyRepository.findPageByUidAndSourceKindIsNotNullAndSyncScope(uid, trimmed, pageable);
        } else if (webPlayable) {
            rows = historyRepository.findPageByUidAndSourceKeyIn(uid, WEB_PLAYABLE_SITE_KEYS, pageable);
        } else {
            rows = historyRepository.findPageByUidAndSourceKindIsNotNull(uid, pageable);
        }
        return rows.map(this::toInput);
    }

    /** 播放记录页「按安全 Token 筛选」的分区选项:来自该用户现存记录的 distinct syncScope。 */
    @Transactional(readOnly = true)
    public List<PlaybackScopeDto> listScopes(int uid) {
        List<PlaybackScopeDto> result = new ArrayList<>();
        for (String scope : historyRepository.findDistinctSyncScope(uid)) {
            PlaybackScopeDto dto = new PlaybackScopeDto();
            dto.setScope(scope);
            dto.setLabel(scope == null ? "全局互通" : scopeLabel(scope));
            result.add(dto);
        }
        result.sort(Comparator.comparing(PlaybackScopeDto::getScope,
                Comparator.nullsFirst(Comparator.naturalOrder())));
        return result;
    }

    /** 按跨端身份返回单条记录，供网页播放器恢复其他设备上报的进度。 */
    @Transactional(readOnly = true)
    public PlaybackSyncInput getRecord(int uid, String sourceKind, String sourceKey, String vodId) {
        PlaybackSyncInput input = new PlaybackSyncInput();
        input.setSourceKind(sourceKind);
        input.setSourceKey(sourceKey);
        input.setVodId(vodId);
        normalizeSource(input);
        String normalizedKind = input.getSourceKind() != null ? input.getSourceKind() : KIND_SITE;
        return historyRepository.findAllByUidAndSourceKindAndSourceKeyAndVodId(
                        uid, normalizedKind, input.getSourceKey(), vodId)
                .stream()
                .max(Comparator.comparingLong(this::timeOf))
                .map(this::toInput)
                .orElse(null);
    }

    /** 管理页面按身份删除同步记录并生成墓碑，确保离线客户端不会重新上传。 */
    @Transactional
    public void deleteRecords(int uid, List<PlaybackDeleteInput> records) {
        if (records == null) {
            return;
        }
        long deletedAt = System.currentTimeMillis();
        for (PlaybackDeleteInput record : records) {
            if (record == null) {
                continue;
            }
            record.setScope(SCOPE_ITEM);
            record.setDeletedAt(deletedAt);
            delete(uid, null, record);
        }
    }

    /** 管理页面清空该用户的全部同步记录并生成全局墓碑。 */
    @Transactional
    public void deleteAllRecords(int uid) {
        PlaybackDeleteInput input = new PlaybackDeleteInput();
        input.setScope(SCOPE_ALL);
        input.setDeletedAt(System.currentTimeMillis());
        delete(uid, null, input);
    }

    /**
     * 管理端按身份清除墓碑:客户端 bug 产生的误报墓碑会在 TTL(90 天)内持续压制
     * 同身份记录的复活(每次 upsert 都被"skip resurrect"挡掉),需要手动清理。
     * 匹配忽略 sync_scope,item/site/all 三种作用域;只清删除水位,不动现存播放记录。
     *
     * @return 实际删除的墓碑行数
     */
    @Transactional
    public int deleteTombstones(int uid, List<PlaybackDeleteInput> records) {
        if (records == null) {
            return 0;
        }
        int removed = 0;
        for (PlaybackDeleteInput record : records) {
            if (record == null || record.getSourceKey() == null || record.getSourceKey().isBlank()) {
                continue;
            }
            normalizeSource(record);
            String sourceKind = record.getSourceKind() != null ? record.getSourceKind() : KIND_SITE;
            String scope = record.getScope() == null ? SCOPE_ITEM : record.getScope().trim().toLowerCase();
            List<PlaybackTombstone> matches = switch (scope) {
                case SCOPE_ALL -> tombstoneRepository.findAllAnyScope(uid);
                case SCOPE_SITE -> tombstoneRepository.findSiteAnyScope(uid, sourceKind, record.getSourceKey());
                default -> {
                    if (record.getVodId() == null || record.getVodId().isBlank()) {
                        yield List.<PlaybackTombstone>of();
                    }
                    yield tombstoneRepository.findItemAnyScope(uid, sourceKind, record.getSourceKey(), record.getVodId());
                }
            };
            if (matches.isEmpty()) {
                continue;
            }
            tombstoneRepository.deleteAll(matches);
            removed += matches.size();
            log.info("purged playback tombstones: uid={} scope={} kind={} key={} vodId={} count={}",
                    uid, scope, sourceKind, record.getSourceKey(), record.getVodId(), matches.size());
        }
        return removed;
    }

    public PlaybackSyncPage pull(int uid, long since, int limit, String sourceKind, boolean latest) {
        return pull(uid, null, since, limit, sourceKind, null, latest);
    }

    public PlaybackSyncPage pull(int uid, long since, int limit, String sourceKind,
                                 String siteKeyHeader, boolean latest) {
        return pull(uid, null, since, limit, sourceKind, siteKeyHeader, latest);
    }

    @Transactional(readOnly = true)
    public PlaybackSyncPage pull(int uid, String syncScope, long since, int limit, String sourceKind,
                                 String siteKeyHeader, boolean latest) {
        if (!appProperties.isPlaybackSyncEnabled()) {
            // 同步关闭时返回空页;游标推进到当前水位,避免 webhtv 客户端因 nextSince 不前进而死循环重试
            return emptySyncPage(currentHighWater(since));
        }
        int cap = limit > 0 && limit <= MAX_LIMIT ? limit : DEFAULT_LIMIT;
        List<String> sourceKinds = sourceKinds(sourceKind);
        Set<String> siteKeys = new HashSet<>(csvValues(siteKeyHeader));
        Sort sort = Sort.by("changeSeq").ascending();
        List<History> rows;
        if (sourceKinds.isEmpty()) {
            rows = findHistoryCursor(uid, syncScope, since, sort);
        } else if (sourceKinds.size() == 1) {
            rows = findHistoryCursorKind(uid, syncScope, sourceKinds.getFirst(), since, sort);
        } else {
            rows = findHistoryCursorKinds(uid, syncScope, sourceKinds, since, sort);
        }
        List<PlaybackTombstone> tombs = tombstones(uid, syncScope, since, sourceKinds);
        if (latest && since <= 0) {
            return latestPage(rows, tombs, cap, since, siteKeys);
        }

        PlaybackSyncPage page = new PlaybackSyncPage();
        long highWater = since;
        int i = 0;
        int j = 0;
        int sent = 0;
        while (i < rows.size() || j < tombs.size()) {
            boolean takeHistory = j >= tombs.size()
                    || (i < rows.size() && changeSeqOf(rows.get(i)) <= changeSeqOf(tombs.get(j)));
            long time = takeHistory ? changeSeqOf(rows.get(i)) : changeSeqOf(tombs.get(j));
            boolean selected = takeHistory
                    ? selectedForSiteKeys(rows.get(i), siteKeys)
                    : selectedForSiteKeys(tombs.get(j), siteKeys);
            if (selected && sent >= cap && time != highWater) {
                break;
            }
            if (takeHistory) {
                History row = rows.get(i++);
                if (selected) {
                    page.getItems().add(toInput(row));
                }
            } else {
                PlaybackTombstone tomb = tombs.get(j++);
                if (selected) {
                    page.getDeleted().add(toDelete(tomb));
                }
            }
            highWater = time;
            if (selected) {
                sent++;
            }
        }

        page.setNextSince(String.valueOf(highWater));
        return page;
    }

    private PlaybackSyncPage emptySyncPage(long highWater) {
        PlaybackSyncPage page = new PlaybackSyncPage();
        page.setNextSince(String.valueOf(highWater));
        return page;
    }

    /** 当前变更流水位(已分配的最大 change_seq);用作空响应的游标,让客户端游标前进。 */
    private long currentHighWater(long fallback) {
        return changeSequenceRepository.findById(1)
                .map(PlaybackChangeSequence::getNextVal)
                .orElse(fallback);
    }

    /** 首次同步只下发按实际播放时间排序的最新记录，并把游标推进到当前变更流水位。 */
    private PlaybackSyncPage latestPage(List<History> rows, List<PlaybackTombstone> tombs, int cap,
                                        long since, Set<String> siteKeys) {
        long highWater = since;
        for (History row : rows) {
            highWater = Math.max(highWater, changeSeqOf(row));
        }
        for (PlaybackTombstone tomb : tombs) {
            highWater = Math.max(highWater, changeSeqOf(tomb));
        }

        rows = new ArrayList<>(rows);
        rows.sort(Comparator.comparingLong(this::timeOf).reversed());
        PlaybackSyncPage page = new PlaybackSyncPage();
        Set<PlaybackIdentity> identities = new HashSet<>();
        for (History row : rows) {
            if (selectedForSiteKeys(row, siteKeys) && identities.add(identityOf(row))) {
                page.getItems().add(toInput(row));
                if (page.getItems().size() >= cap) {
                    break;
                }
            }
        }
        page.setNextSince(String.valueOf(highWater));
        return page;
    }

    /** 分源拉取时墓碑同样要按 sourceKind 过滤,否则会把别的来源的删除下发给该客户端。 */
    private List<PlaybackTombstone> tombstones(int uid, String syncScope, long since, List<String> sourceKinds) {
        Sort sort = Sort.by("changeSeq").ascending();
        if (sourceKinds.isEmpty()) {
            return findTombsCursor(uid, syncScope, since, sort);
        }
        List<PlaybackTombstone> list = new ArrayList<>(sourceKinds.size() == 1
                ? findTombsCursorKind(uid, syncScope, sourceKinds.getFirst(), since, sort)
                : findTombsCursorKinds(uid, syncScope, sourceKinds, since, sort));
        // all 作用域的墓碑不带 sourceKind,但对所有来源都生效,必须一并下发
        list.addAll(findTombsAllBreadth(uid, syncScope, since, sort));
        list.sort(Comparator.comparingLong(this::changeSeqOf));
        return list;
    }

    // ── 令牌 CRUD(session 用户调用) ────────────────────────────────────────

    public PlaybackTokenDto createToken(int uid, String name) {
        PlaybackToken t = new PlaybackToken();
        t.setUid(uid);
        t.setName(name);
        t.setToken(UUID.randomUUID().toString().replace("-", ""));
        long now = System.currentTimeMillis();
        t.setCreatedTime(now);
        t.setLastUsedAt(now);
        return toDto(tokenRepository.save(t), false);
    }

    public List<PlaybackTokenDto> listTokens(int uid) {
        return tokenRepository.findByUid(uid).stream().map(t -> toDto(t, true)).toList();
    }

    @Transactional
    public void deleteToken(int uid, int id) {
        tokenRepository.deleteByIdAndUid(id, uid);
    }

    // ── 墓碑清理 ────────────────────────────────────────────────────────────

    @Transactional
    @Scheduled(cron = "7 0 6 * * *")
    public void cleanTombstones() {
        long now = System.currentTimeMillis();
        tombstoneRepository.deleteByExpireAtBefore(now);
        log.info("cleaned playback tombstones expired before {}", now);
    }

    // ── 孪生行折叠(安卓 syncer 回灌防御) ──────────────────────────────────

    /** 同步记录身份(不含 sourceKind):用于发现 site 与 spider_plugin 的孪生行。 */
    private record TwinKey(Integer uid, String syncScope, String sourceKey, String vodId) {
    }

    /** 同来源分组键:@@@ 截断孪生在同一 (uid, 分区, kind, sourceKey) 内做前缀配对。 */
    private record SourceKey(Integer uid, String syncScope, String sourceKind, String sourceKey) {
    }

    /**
     * 折叠安卓宿主 syncer 回灌产生的重复播放记录,启动时与每日 06:05 各跑一次:
     * <ul>
     * <li>site/spider_plugin 孪生:老版 syncer 识别不了 UUID/自定义形态的插件 externalId,
     *     把 atv-player 上报的记录以 site 身份原样回灌,同 (sourceKey, vodId) 双行并存;
     *     统一折叠到 spider_plugin(真实来源端身份),site 行较新时转换其身份保留进度。</li>
     * <li>@@@ 截断孪生:宿主 History key 以 @@@ 分段,vodId 内含 @@@ 的记录(音乐插件
     *     sg@@ 形态)导入即被切碎,回读以截断 vodId 回灌;删除被长行前缀包含、episodeUrl
     *     相同且不更新的短行。</li>
     * </ul>
     * 不写墓碑:折叠删除的是回灌行,客户端本地各有自己的身份副本,不会重复上报;
     * 被转换身份的行 bump changeSeq 重新下发即可对齐。
     */
    @Transactional
    @Scheduled(cron = "23 5 6 * * *")
    public void foldDuplicateHistories() {
        List<History> rows = historyRepository.findBySourceKindIn(List.of(KIND_SITE, KIND_SPIDER_PLUGIN));
        Set<History> removed = new HashSet<>();
        List<History> converted = new ArrayList<>();
        int truncated = 0;
        Map<TwinKey, List<History>> byIdentity = new HashMap<>();
        Map<SourceKey, List<History>> bySource = new HashMap<>();
        for (History row : rows) {
            byIdentity.computeIfAbsent(new TwinKey(row.getUid(), row.getSyncScope(), row.getSourceKey(), row.getVodId()),
                    k -> new ArrayList<>()).add(row);
        }
        for (List<History> group : byIdentity.values()) {
            History site = newestOfKind(group, KIND_SITE);
            History plugin = newestOfKind(group, KIND_SPIDER_PLUGIN);
            if (site == null || plugin == null) {
                continue;
            }
            if (timeOf(plugin) >= timeOf(site)) {
                // 常态:孪生是回灌回声,时间戳与来源端一致,保留 spider_plugin 行
                group.stream().filter(row -> row != plugin).forEach(removed::add);
            } else {
                // site 行较新(老版宿主续播刷新过时间):转为规范身份保留最新进度
                site.setSourceKind(KIND_SPIDER_PLUGIN);
                site.setKey(buildKey(KIND_SPIDER_PLUGIN, site.getSourceKey(), site.getVodId()));
                site.setChangeSeq(nextChangeSeq());
                converted.add(site);
                group.stream().filter(row -> row != site).forEach(removed::add);
            }
        }
        // @@@ 截断孪生:同来源内短 vodId + "@@@" 是长 vodId 前缀,episodeUrl 相同(回灌
        // 原样拷贝)且不比长行新 → 是宿主 key 分段切碎的回灌行,删除。
        for (History row : rows) {
            if (removed.contains(row)) {
                continue;
            }
            bySource.computeIfAbsent(new SourceKey(row.getUid(), row.getSyncScope(), row.getSourceKind(), row.getSourceKey()),
                    k -> new ArrayList<>()).add(row);
        }
        for (List<History> group : bySource.values()) {
            for (History shorter : group) {
                if (removed.contains(shorter)) {
                    continue;
                }
                String prefix = shorter.getVodId() + "@@@";
                for (History longer : group) {
                    if (longer == shorter || removed.contains(longer)
                            || !longer.getVodId().startsWith(prefix)
                            || !Objects.equals(longer.getEpisodeUrl(), shorter.getEpisodeUrl())
                            || timeOf(shorter) > timeOf(longer)) {
                        continue;
                    }
                    removed.add(shorter);
                    truncated++;
                    log.info("fold truncated playback history: uid={} kind={} source={} vodId={}",
                            shorter.getUid(), shorter.getSourceKind(), shorter.getSourceKey(), shorter.getVodId());
                    break;
                }
            }
        }
        if (!converted.isEmpty()) {
            historyRepository.saveAll(converted);
        }
        if (!removed.isEmpty()) {
            historyRepository.deleteAll(removed);
        }
        if (!converted.isEmpty() || !removed.isEmpty()) {
            log.info("folded duplicate playback histories: rows={} removed={} truncated={} converted={}",
                    rows.size(), removed.size(), truncated, converted.size());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        try {
            self.getObject().foldDuplicateHistories();
        } catch (Exception e) {
            // 启动兜底:折叠是幂等清理且每日 6:05 定时会重跑,失败不应炸启动
            log.error("fold duplicate playback histories on startup failed, waiting for next scheduled run", e);
        }
    }

    private History newestOfKind(List<History> rows, String kind) {
        return rows.stream()
                .filter(row -> kind.equals(row.getSourceKind()))
                .max(Comparator.comparingLong(this::timeOf))
                .orElse(null);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private boolean isDelete(Map<String, Object> record) {
        String event = record.get("event") == null ? null : String.valueOf(record.get("event")).trim();
        if ("playback.deleted".equals(event)) {
            return true;
        }
        String action = record.get("action") == null ? null : String.valueOf(record.get("action")).trim();
        if ("delete".equalsIgnoreCase(action)) {
            return true;
        }
        return record.containsKey("deletedAt") || record.containsKey("deleted_at");
    }

    /** atv-player 来源名与 TvBox 站点 key 归并到同一个规范身份。 */
    private void normalizeSource(PlaybackSyncInput input) {
        String siteKey = tvBoxSiteKey(input.getSourceKind(), input.getSourceKey());
        if (siteKey != null) {
            input.setSourceKind(KIND_SITE);
            input.setSourceKey(siteKey);
        }
    }

    // ── 网盘播放内容的规范标识 ─────────────────────────────────────────────

    /** 规范内容指针:分享身份(盘类型@分享ID@提取码)+ 资源内相对路径(含文件名)。 */
    private record DriveRef(String shareKey, String path) {
    }

    /**
     * 网盘播放 id 形如 {@code siteId@proxyId@folderId@fileId},其中 proxyId 由
     * 完整文件路径注册(见 TvBoxService.buildPlayUrl),可解回规范路径。
     * 分享挂载段为 {@code /temp/<盘类型>@<分享ID>@<提取码>/...}(见 ShareService.add)。
     */
    private void canonicalizeDrivePath(PlaybackSyncInput in) {
        DriveRef ref = resolveDriveRef(in.getEpisodeUrl());
        if (ref != null) {
            in.setDriveShareKey(ref.shareKey());
            in.setDrivePath(ref.path());
        }
    }

    private DriveRef resolveDriveRef(String episodeUrl) {
        if (!isDrivePlayId(episodeUrl)) {
            return null;
        }
        int proxyId = Integer.parseInt(episodeUrl.split("@", -1)[1]);
        return drivePathById.get(proxyId, id -> {
            try {
                return Optional.ofNullable(proxyService.getPath(id));
            } catch (Exception e) {
                return Optional.empty();
            }
        }).flatMap(path -> {
            int index = path.indexOf("/temp/");
            if (index < 0) {
                return Optional.empty();
            }
            String rest = path.substring(index + "/temp/".length());
            int slash = rest.indexOf('/');
            if (slash <= 0) {
                return Optional.empty();
            }
            return Optional.of(new DriveRef(rest.substring(0, slash), rest.substring(slash)));
        }).orElse(null);
    }

    private static boolean isDrivePlayId(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String[] parts = url.split("@", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty()) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** csp_Media 选集 id 前缀:msubep-{subId}-{episode}(原生客户端还会追加 @{线路}@{序号})。 */
    private static final java.util.regex.Pattern MEDIA_EPISODE_NUMBER =
            java.util.regex.Pattern.compile("msubep-\\d+-(\\d{1,5})");

    /** 从选集 URL 解析逻辑集号;非选集 id(占位动作/空值)返回 null。 */
    static Integer mediaEpisodeNumberOf(String episodeUrl) {
        if (episodeUrl == null || episodeUrl.isEmpty()) {
            return null;
        }
        java.util.regex.Matcher matcher = MEDIA_EPISODE_NUMBER.matcher(episodeUrl);
        if (!matcher.find()) {
            return null;
        }
        try {
            int episode = Integer.parseInt(matcher.group(1));
            return episode > 0 ? episode : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * csp_Media 集数回归判定:上报集数(按选集 URL 解析)落后于在库记录,且上报来自 jar
     * 同步通道(clientKey 为空)。webhtv 原生通道带 clientKey,是用户当下的真实操作
     * (包括主动从头重看),不作限制。URL 形态不参与判定——原生(@后缀)与 spider(无后缀)
     * 两种格式并存且都会产生正常进度,只有集数倒退+jar 通道才是残留行回灌。
     */
    static boolean isMediaEpisodeRegression(PlaybackSyncInput in, History exist) {
        if (!"csp_Media".equals(in.getSourceKey())) {
            return false;
        }
        if (in.getClientKey() != null && !in.getClientKey().isBlank()) {
            return false;
        }
        Integer incoming = mediaEpisodeNumberOf(in.getEpisodeUrl());
        Integer existing = mediaEpisodeNumberOf(exist.getEpisodeUrl());
        return incoming != null && existing != null && incoming < existing;
    }

    /**
     * 判断本次上报是否切换到了别的播放内容。优先比较规范网盘路径 —— 同一文件重新解析后
     * proxyId 会变,episodeUrl 字符串不可比;任一侧解析不到规范路径时退回字符串比较。
     */
    private boolean isDifferentContent(PlaybackSyncInput in, History exist) {
        if (in.getEpisodeUrl() == null) {
            return false;
        }
        if (in.getDrivePath() != null && exist.getDrivePath() != null) {
            return !in.getDrivePath().equals(exist.getDrivePath())
                    || !Objects.equals(in.getDriveShareKey(), exist.getDriveShareKey());
        }
        return !in.getEpisodeUrl().equals(exist.getEpisodeUrl());
    }

    private void normalizeSource(PlaybackDeleteInput input) {
        String siteKey = tvBoxSiteKey(input.getSourceKind(), input.getSourceKey());
        if (siteKey != null) {
            input.setSourceKind(KIND_SITE);
            input.setSourceKey(siteKey);
        }
    }

    private String tvBoxSiteKey(String sourceKind, String sourceKey) {
        if (sourceKind == null || KIND_SITE.equals(sourceKind) || KIND_SPIDER_PLUGIN.equals(sourceKind)) {
            return null;
        }
        return switch (sourceKind) {
            case "telegram" -> sourceKey != null && TELEGRAM_SITE_KEYS.contains(sourceKey)
                    ? sourceKey : "csp_TgDouBan";
            case "telegram_channel" -> "csp_TgChannel";
            case "browse" -> sourceKey != null && BROWSE_SITE_KEYS.contains(sourceKey)
                    ? sourceKey : "csp_AList";
            case "bilibili" -> "csp_BiliBili";
            case "emby" -> "csp_Emby";
            case "feiniu" -> "csp_FeiNiu";
            case "jellyfin" -> "csp_Jellyfin";
            default -> null;
        };
    }

    private String buildKey(String sourceKind, String sourceKey, String vodId) {
        if (KIND_SITE.equals(sourceKind) && sourceKey != null) {
            return sourceKey + "@@@" + vodId + "@@@0";
        }
        return vodId;
    }

    private String portableHistoryKey(String sourceKind, String sourceKey, String vodId,
                                      String suppliedHistoryKey) {
        if (suppliedHistoryKey != null && !suppliedHistoryKey.isBlank()) {
            return suppliedHistoryKey;
        }
        if ((KIND_SITE.equals(sourceKind) || KIND_SPIDER_PLUGIN.equals(sourceKind))
                && sourceKey != null && !sourceKey.isBlank()) {
            return buildKey(KIND_SITE, sourceKey, vodId);
        }
        return null;
    }

    private List<String> sourceKinds(String header) {
        return csvValues(header);
    }

    private List<String> csvValues(String header) {
        if (header == null || header.isBlank()) {
            return List.of();
        }
        return Arrays.stream(header.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private boolean selectedForSiteKeys(History history, Set<String> siteKeys) {
        return siteKeys.isEmpty()
                || (!KIND_SITE.equals(history.getSourceKind())
                && !KIND_SPIDER_PLUGIN.equals(history.getSourceKind()))
                || siteKeys.contains(history.getSourceKey());
    }

    private boolean selectedForSiteKeys(PlaybackTombstone tombstone, Set<String> siteKeys) {
        return siteKeys.isEmpty() || tombstone.getSourceKind() == null
                || (!KIND_SITE.equals(tombstone.getSourceKind())
                && !KIND_SPIDER_PLUGIN.equals(tombstone.getSourceKind()))
                || siteKeys.contains(tombstone.getSourceKey());
    }

    /** 记录的有效时钟:新协议写 updatedAt,历史遗留行只有 createTime。 */
    private long timeOf(History h) {
        return h.getUpdatedAt() != null ? h.getUpdatedAt() : h.getCreateTime();
    }

    private History newestHistory(List<History> rows) {
        return rows.stream().max(Comparator.comparingLong(this::timeOf)).orElse(null);
    }

    private PlaybackIdentity identityOf(History history) {
        return new PlaybackIdentity(history.getSourceKind(), history.getSourceKey(), history.getVodId());
    }

    private void deleteDuplicateHistories(List<History> rows, History keep) {
        if (rows.size() > 1) {
            historyRepository.deleteAll(rows.stream().filter(row -> row != keep).toList());
        }
    }

    private PlaybackTombstone newestTombstone(List<PlaybackTombstone> rows) {
        return rows.stream().max(Comparator.comparingLong(PlaybackTombstone::getDeletedAt)).orElse(null);
    }

    // ── 分区查询封装 ─────────────────────────────────────────────────────────
    // syncScope 为空 = uid 级(旧语义,所有订阅互通):走无分区谓词的派生查询,跨所有分区。
    // 非空 = 该分区:history 仅本分区(进度不串台);tombstone 还含 uid 全局墓碑
    //      (管理端/网页删除须下达 scoped 客户端,谓词见 PlaybackTombstoneRepository 的 scoped @Query)。

    private List<History> findByIdentity(int uid, String syncScope, String kind, String key, String vodId) {
        return syncScope == null
                ? historyRepository.findAllByUidAndSourceKindAndSourceKeyAndVodId(uid, kind, key, vodId)
                : historyRepository.findSyncByIdentity(uid, syncScope, kind, key, vodId);
    }

    private List<History> findHistoryCursor(int uid, String syncScope, long since, Sort sort) {
        return syncScope == null
                ? historyRepository.findByUidAndSourceKindIsNotNullAndChangeSeqGreaterThan(uid, since, sort)
                : historyRepository.findSyncByCursor(uid, syncScope, since, sort);
    }

    private List<History> findHistoryCursorKind(int uid, String syncScope, String kind, long since, Sort sort) {
        return syncScope == null
                ? historyRepository.findByUidAndSourceKindAndChangeSeqGreaterThan(uid, kind, since, sort)
                : historyRepository.findSyncByCursorAndKind(uid, syncScope, kind, since, sort);
    }

    private List<History> findHistoryCursorKinds(int uid, String syncScope, List<String> kinds, long since, Sort sort) {
        return syncScope == null
                ? historyRepository.findByUidAndSourceKindInAndChangeSeqGreaterThan(uid, kinds, since, sort)
                : historyRepository.findSyncByCursorAndKinds(uid, syncScope, kinds, since, sort);
    }

    private List<History> findAllSync(int uid, String syncScope, Sort sort) {
        return syncScope == null
                ? historyRepository.findAllByUidAndSourceKindIsNotNull(uid, sort)
                : historyRepository.findSyncAll(uid, syncScope, sort);
    }

    private List<History> findBySite(int uid, String syncScope, String kind, String key) {
        return syncScope == null
                ? historyRepository.findByUidAndSourceKindAndSourceKey(uid, kind, key)
                : historyRepository.findSyncBySite(uid, syncScope, kind, key);
    }

    private List<PlaybackTombstone> findTombsByIdentity(int uid, String syncScope, String kind, String key, String vodId) {
        return syncScope == null
                ? tombstoneRepository.findAllByUidAndSourceKindAndSourceKeyAndVodId(uid, kind, key, vodId)
                : tombstoneRepository.findSyncByIdentity(uid, syncScope, kind, key, vodId);
    }

    private PlaybackTombstone findSiteTomb(int uid, String syncScope, String kind, String key) {
        return syncScope == null
                ? tombstoneRepository.findFirstByUidAndScopeAndSourceKindAndSourceKeyOrderByDeletedAtDesc(uid, SCOPE_SITE, kind, key)
                : newestTombstone(tombstoneRepository.findSyncSite(uid, syncScope, SCOPE_SITE, kind, key));
    }

    private PlaybackTombstone findAllTomb(int uid, String syncScope) {
        return syncScope == null
                ? tombstoneRepository.findFirstByUidAndScopeOrderByDeletedAtDesc(uid, SCOPE_ALL)
                : newestTombstone(tombstoneRepository.findSyncAllScope(uid, syncScope, SCOPE_ALL));
    }

    private List<PlaybackTombstone> findTombsCursor(int uid, String syncScope, long since, Sort sort) {
        return syncScope == null
                ? tombstoneRepository.findByUidAndChangeSeqGreaterThan(uid, since, sort)
                : tombstoneRepository.findSyncByCursor(uid, syncScope, since, sort);
    }

    private List<PlaybackTombstone> findTombsCursorKind(int uid, String syncScope, String kind, long since, Sort sort) {
        return syncScope == null
                ? tombstoneRepository.findByUidAndSourceKindAndChangeSeqGreaterThan(uid, kind, since, sort)
                : tombstoneRepository.findSyncByCursorAndKind(uid, syncScope, kind, since, sort);
    }

    private List<PlaybackTombstone> findTombsCursorKinds(int uid, String syncScope, List<String> kinds, long since, Sort sort) {
        return syncScope == null
                ? tombstoneRepository.findByUidAndSourceKindInAndChangeSeqGreaterThan(uid, kinds, since, sort)
                : tombstoneRepository.findSyncByCursorAndKinds(uid, syncScope, kinds, since, sort);
    }

    private List<PlaybackTombstone> findTombsAllBreadth(int uid, String syncScope, long since, Sort sort) {
        return syncScope == null
                ? tombstoneRepository.findByUidAndSourceKindIsNullAndChangeSeqGreaterThan(uid, since, sort)
                : tombstoneRepository.findSyncAllBreadth(uid, syncScope, since, sort);
    }

    private record PlaybackIdentity(String sourceKind, String sourceKey, String vodId) {
    }

    /**
     * 展示类字段按列宽截断:它们只影响显示,截断远好过整条上报以 22001(Value too long)失败丢记录。
     * 身份字段(source_key/vod_id)绝不走这里 —— 截断会把不同条目并成同一条,vod_id 已放宽为 TEXT。
     */
    private String clamp(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private long changeSeqOf(History h) {
        return h.getChangeSeq() != null ? h.getChangeSeq() : timeOf(h);
    }

    private long changeSeqOf(PlaybackTombstone tombstone) {
        return tombstone.getChangeSeq() != null ? tombstone.getChangeSeq() : tombstone.getDeletedAt();
    }

    private long nextChangeSeq() {
        PlaybackChangeSequence sequence = changeSequenceRepository.findByIdForUpdate(1)
                .orElseThrow(() -> new IllegalStateException("playback change sequence is not initialized"));
        long next = Math.max(sequence.getNextVal() + 1, System.currentTimeMillis());
        sequence.setNextVal(next);
        return next;
    }

    private void markIdempotentAfterCommit(String cacheKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            idempotency.put(cacheKey, Boolean.TRUE);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                idempotency.put(cacheKey, Boolean.TRUE);
            }
        });
    }

    private PlaybackSyncInput toInput(History h) {
        PlaybackSyncInput in = new PlaybackSyncInput();
        in.setSourceKind(h.getSourceKind() != null ? h.getSourceKind() : KIND_SITE);
        in.setSourceKey(h.getSourceKey());
        in.setSourceName(h.getSourceName());
        in.setVodId(h.getVodId());
        in.setVodName(h.getVodName());
        in.setVodPic(h.getVodPic());
        in.setVodFlag(h.getVodFlag());
        in.setEpisodeName(h.getVodRemarks());
        in.setEpisode(h.getEpisode());
        in.setEpisodeUrl(h.getEpisodeUrl());
        in.setPositionMs(h.getPosition());
        in.setDurationMs(h.getDuration());
        in.setSpeed(h.getSpeed());
        in.setOpeningMs(h.getOpening());
        in.setEndingMs(h.getEnding());
        in.setCompleted(h.getDuration() > 0 && h.getPosition() >= h.getDuration());
        in.setUpdatedAt(timeOf(h));
        in.setClientKey(h.getClientKey());
        in.setPlaylistIndex(h.getPlaylistIndex());
        in.setSourceGroupIndex(h.getSourceGroupIndex());
        in.setSourceIndex(h.getSourceIndex());
        in.setSourceSubgroupIndex(h.getSourceSubgroupIndex());
        in.setSourceSubgroupName(h.getSourceSubgroupName());
        in.setDriveDirId(h.getDriveDirId());
        in.setDriveShareKey(h.getDriveShareKey());
        in.setDrivePath(h.getDrivePath());
        in.setSyncScope(h.getSyncScope());
        return in;
    }

    private PlaybackDeleteInput toDelete(PlaybackTombstone t) {
        PlaybackDeleteInput d = new PlaybackDeleteInput();
        d.setScope(t.getScope());
        d.setSourceKind(t.getSourceKind());
        d.setSourceKey(t.getSourceKey());
        d.setVodId(t.getVodId());
        d.setHistoryKey(t.getHistoryKey());
        d.setDeletedAt(t.getDeletedAt());
        return d;
    }

    private PlaybackTokenDto toDto(PlaybackToken t, boolean mask) {
        PlaybackTokenDto dto = new PlaybackTokenDto();
        dto.setId(t.getId());
        dto.setName(t.getName());
        dto.setToken(mask ? maskToken(t.getToken()) : t.getToken());
        dto.setSyncScope(t.getSyncScope());
        dto.setSyncScopeLabel(scopeLabel(t.getSyncScope()));
        dto.setCreatedTime(t.getCreatedTime());
        dto.setLastUsedAt(t.getLastUsedAt());
        return dto;
    }

    /**
     * 同步分区展示名:u-{username} → 「用户 {username}」(用户名禁含 '-',凭证形态按首个 '-' 截取);
     * {token}/{订阅id} → 基础名 + 「 · 订阅 {名称|#id}」;共享 token 等其它形态 → 脱敏原值。
     * uid 级(null)返回 null,由前端显示「全局互通」。
     */
    private String scopeLabel(String syncScope) {
        if (syncScope == null || syncScope.isBlank()) {
            return null;
        }
        String scope = syncScope.trim();
        String suffix = "";
        int slash = scope.indexOf('/');
        if (slash >= 0) {
            suffix = " · " + subscriptionLabel(scope.substring(slash + 1));
            scope = scope.substring(0, slash);
        }
        if (scope.startsWith(USER_TOKEN_PREFIX)) {
            String rest = scope.substring(USER_TOKEN_PREFIX.length());
            int dash = rest.indexOf('-');
            String username = dash >= 0 ? rest.substring(0, dash) : rest;
            if (!username.isBlank()) {
                return "用户 " + username + suffix;
            }
        }
        return maskScope(scope) + suffix;
    }

    /**
     * 分区展示脱敏:默认共享 token 恰为 8 字符(Utils.generateUsername),
     * 走 maskToken 会被全遮成 "****" 失去区分度(即 #1080 要解决的区分)。
     * 短 token 完整显示——共享分区只归 ADMIN(播放令牌按用户回落建主),本人界面上
     * 本就可见完整 token;长者保留前4后4。
     */
    private String maskScope(String scope) {
        if (scope.length() <= 8) {
            return scope;
        }
        return maskToken(scope);
    }

    /** 订阅分区后缀(id)的展示:能查到订阅用名称,否则回落「订阅 #id」。 */
    private String subscriptionLabel(String id) {
        String raw = id.trim();
        try {
            Subscription sub = subscriptionRepository.findById(Integer.parseInt(raw)).orElse(null);
            if (sub != null && sub.getName() != null && !sub.getName().isBlank()) {
                return "订阅 " + clamp(sub.getName(), 40);
            }
        } catch (NumberFormatException ignored) {
            // 非数字后缀(异常数据):按原值展示
        }
        return "订阅 #" + raw;
    }

    private String maskToken(String token) {
        if (token == null || token.length() <= 8) {
            return "****";
        }
        return token.substring(0, 4) + "..." + token.substring(token.length() - 4);
    }
}
