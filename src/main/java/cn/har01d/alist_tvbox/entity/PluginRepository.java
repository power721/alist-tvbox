package cn.har01d.alist_tvbox.entity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PluginRepository extends JpaRepository<Plugin, Integer> {
    // url/external_id 无唯一约束, 历史库可能同值多行; findFirst(SQL LIMIT 1)防 IncorrectResultSize
    Optional<Plugin> findFirstByUrlOrderByIdAsc(String url);

    Optional<Plugin> findFirstByExternalIdOrderByIdAsc(String externalId);

    List<Plugin> findAllByOrderBySortOrderAscIdAsc();

    List<Plugin> findByEnabledTrueOrderBySortOrderAscIdAsc();

    // 文件-backed 插件：url 以 /static/plugins/ 开头，用于目录双向同步
    List<Plugin> findByUrlStartingWithOrderBySortOrderAscIdAsc(String prefix);
}
