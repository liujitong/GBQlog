package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.AppSetting;
import xyz.mlxkj.gbqlog.mapper.AppSettingMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 系统级键值配置（{@code app_setting}）的读写。
 *
 * <p>目前用于 SMTP 邮件设置、站点外观等：在「系统管理」界面改完立即生效，无需重启；
 * 没有配置的键回落到环境变量（见 {@link MailService}），再没有就视为未配置。</p>
 *
 * <p>读多写少：每次页面加载都会读取多项配置，这里加一层 60 秒的进程内缓存，
 * 写入/删除时立即失效，避免每次请求都打数据库。</p>
 */
@Service
@RequiredArgsConstructor
public class AppSettingService {

    private static final long CACHE_TTL_MS = 60_000L;

    private record CacheEntry(String value, long at) {}

    private final AppSettingMapper mapper;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /** 读取一个配置值；不存在或为空返回 null。 */
    public String get(String key) {
        if (key == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        CacheEntry cached = cache.get(key);
        if (cached != null && now - cached.at() < CACHE_TTL_MS) {
            return cached.value();
        }
        AppSetting row = mapper.selectById(key);
        String v = row == null ? null : row.getSettingValue();
        v = v == null || v.isBlank() ? null : v.trim();
        cache.put(key, new CacheEntry(v, now));
        return v;
    }

    /** 清空配置缓存（批量改库或迁移后调用）。 */
    public void clearCache() {
        cache.clear();
    }

    /** 读取一个配置值；不存在返回默认值。 */
    public String get(String key, String defaultValue) {
        String v = get(key);
        return v == null ? defaultValue : v;
    }

    /** 写入一个配置值；value 为空表示删除该键。 */
    public void put(String key, String value) {
        cache.remove(key);
        if (value == null || value.isBlank()) {
            mapper.deleteById(key);
            return;
        }
        AppSetting row = new AppSetting();
        row.setSettingKey(key);
        row.setSettingValue(value.trim());
        row.setUpdatedAt(LocalDateTime.now());
        if (mapper.selectById(key) == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
    }

    /** 批量写入；value 为 null 的键跳过（不清除），空串表示删除。 */
    public void putAll(Map<String, String> kv) {
        kv.forEach(this::put);
    }

    /** 读出一批键，未配置的键不出现在结果里。 */
    public Map<String, String> getAll(Iterable<String> keys) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String k : keys) {
            String v = get(k);
            if (v != null) {
                out.put(k, v);
            }
        }
        return out;
    }

    /** 删除一个配置键（忽略不存在的）。 */
    public void remove(String key) {
        cache.remove(key);
        mapper.delete(Wrappers.<AppSetting>lambdaQuery().eq(AppSetting::getSettingKey, key));
    }
}
