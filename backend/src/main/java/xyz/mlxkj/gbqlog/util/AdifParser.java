package xyz.mlxkj.gbqlog.util;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ADIF 解析器（纯函数，无状态、无依赖，便于单测）。
 *
 * <p>产出按出现顺序排列的记录列表，每个记录是 {@code 标签 -> 值} 的有序 Map，
 * 标签统一大写。表头（{@code <EOH>} 之前）会被跳过。</p>
 *
 * <h3>为什么不能只信长度</h3>
 * <p>ADIF 规范要求 {@code <TAG:len>} 的 len 等于值实际占用的字节数，但现实里
 * 有大量导出器写错。典型例子是 TX-5DR：它把频率 {@code 21.074}（6 字节）
 * 声明成 {@code <FREQ:9>21.074}，紧随其后就是 {@code <BAND:3>15m}。
 * 若严格按 9 字节截取，会得到 {@code "21.074<BA"}，既解析不出频率，
 * 又让 {@code <BAND>} 标签被吃掉，整列波段丢失。</p>
 *
 * <p>因此这里采取与 Log4OM、wavelog 一致的容错策略：以声明长度为准，
 * 但一旦声明区间内出现 {@code '<'}（标签起始符），就判定长度不可信，
 * 回退为「截到下一个标签起点」。真实 ADIF 值里极少出现 {@code '<'}，
 * 这个取舍在实践中总是划算的。</p>
 */
public final class AdifParser {

    private AdifParser() {
    }

    public static List<Map<String, String>> parse(String content) {
        List<Map<String, String>> records = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return records;
        }
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        boolean inHeader = true;
        Map<String, String> current = null;
        // 表头字段也先收着：有些客户端（含手写的 curl 调用）不发 <EOH>，
        // 直接甩一串 <TAG:len> 就以 <EOR> 结尾。若把 <EOR> 之前的字段一律当表头丢弃，
        // 这种输入会解析出 0 条记录 —— 外部看就是「导入成功但一条没进来」。
        Map<String, String> header = new LinkedHashMap<>();
        int i = 0;
        while (i < data.length) {
            if (data[i] != '<') {
                i++;
                continue;
            }
            int gt = -1;
            for (int j = i + 1; j < data.length && j < i + 64; j++) {
                if (data[j] == '>') {
                    gt = j;
                    break;
                }
            }
            if (gt < 0) {
                break;
            }
            String spec = new String(data, i + 1, gt - i - 1, StandardCharsets.US_ASCII).trim();
            i = gt + 1;
            String tag;
            int len = -1;
            int colon = spec.indexOf(':');
            if (colon > 0) {
                tag = spec.substring(0, colon).trim().toUpperCase(Locale.ROOT);
                String[] parts = spec.substring(colon + 1).split(":");
                try {
                    len = Integer.parseInt(parts[0].trim());
                } catch (NumberFormatException e) {
                    len = -1;
                }
            } else {
                tag = spec.toUpperCase(Locale.ROOT);
            }
            if (len < 0) {
                if ("EOH".equals(tag)) {
                    inHeader = false;
                    header.clear();
                } else if ("EOR".equals(tag)) {
                    if (inHeader && !header.isEmpty()) {
                        // 没有 <EOH> 的裸记录：这批字段本身就是第一条记录
                        records.add(header);
                        header = new LinkedHashMap<>();
                        inHeader = false;
                    }
                    current = null;
                }
                continue;
            }
            int start = i;
            int declaredEnd = (int) Math.min((long) start + len, data.length);
            int lt = -1;
            for (int j = start; j < declaredEnd; j++) {
                if (data[j] == '<') {
                    lt = j;
                    break;
                }
            }
            int end = lt >= 0 ? lt : declaredEnd;
            String value = new String(data, start, end - start, StandardCharsets.UTF_8);
            i = end;
            if (inHeader) {
                header.put(tag, value.trim());
                continue;
            }
            if (current == null) {
                current = new LinkedHashMap<>();
                records.add(current);
            }
            current.put(tag, value.trim());
        }
        return records;
    }
}
