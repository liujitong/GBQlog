package xyz.mlxkj.gbqlog.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DXCC 实体名的中英文对照（数据来自 {@code dxcc/entity-names-zh.tsv}，346 个实体）。
 *
 * <p>库内 {@code qso.country} / {@code station.country} 由 {@code cty.dat} 派生，
 * 历史上是「英文为主、港澳台与南海诸岛写中文」的混合形态。展示层统一在这里换成
 * 标准中文名（中国香港 / 中国澳门 / 中国台湾 / 中国 / 黄岩岛 …），
 * 需要与 ADIF、Wavelog 互操作时再用 {@link #en(String)} 换回英文。</p>
 *
 * <p>查不到的实体原样返回，不抛异常、不写「未知」——老数据里可能有已删除实体
 * 或用户手填的名称，展示成原文比静默替换更可信。</p>
 */
@Slf4j
@Component
public class DxccNames {

    private static final String RESOURCE = "dxcc/entity-names-zh.tsv";

    /** 英文名（小写）→ 中文名 */
    private final Map<String, String> enToZh = new HashMap<>();
    /** 中文名 → 英文名 */
    private final Map<String, String> zhToEn = new HashMap<>();
    /** DXCC 编号 → 中文 / 英文 */
    private final Map<Integer, String> codeToZh = new HashMap<>();
    private final Map<Integer, String> codeToEn = new HashMap<>();

    /** 构造时即加载：这样单测里 {@code new DxccNames()} 也能直接用，不依赖 Spring 生命周期。 */
    public DxccNames() {
        load();
    }

    void load() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource(RESOURCE).getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\t", -1);
                if (f.length < 3) {
                    continue;
                }
                int code;
                try {
                    code = Integer.parseInt(f[0].trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                String en = f[1].trim();
                String zh = f[2].trim();
                if (en.isEmpty() || zh.isEmpty()) {
                    continue;
                }
                enToZh.putIfAbsent(en.toLowerCase(Locale.ROOT), zh);
                zhToEn.putIfAbsent(zh, en);
                // 已删除实体与继承实体共用编号：编号反查保留第一个（当前实体）
                codeToEn.putIfAbsent(code, en);
                codeToZh.putIfAbsent(code, zh);
            }
            log.info("已加载 {} 个 DXCC 实体中文名", enToZh.size());
        } catch (Exception e) {
            log.warn("加载 DXCC 中文名失败：{}", e.toString());
        }
    }

    /** 任意写法（英文 / 中文）→ 标准中文名；未知返回原值。 */
    public String zh(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        String s = name.trim();
        String direct = enToZh.get(s.toLowerCase(Locale.ROOT));
        if (direct != null) {
            return direct;
        }
        if (zhToEn.containsKey(s)) {
            return s;
        }
        return s;
    }

    /** 任意写法（英文 / 中文）→ 英文名；未知返回原值。用于 ADIF / Wavelog 互换。 */
    public String en(String name) {
        if (name == null || name.isBlank()) {
            return name;
        }
        String s = name.trim();
        String direct = zhToEn.get(s);
        if (direct != null) {
            return direct;
        }
        return s;
    }

    /** DXCC 编号 → 中文名；未知返回 {@code null}。 */
    public String zhOfCode(Integer code) {
        return code == null ? null : codeToZh.get(code);
    }

    /** DXCC 编号 → 英文名；未知返回 {@code null}。 */
    public String enOfCode(Integer code) {
        return code == null ? null : codeToEn.get(code);
    }

    public int size() {
        return enToZh.size();
    }
}