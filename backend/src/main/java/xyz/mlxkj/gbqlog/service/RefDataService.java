package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.RefBand;
import xyz.mlxkj.gbqlog.domain.entity.RefMode;
import xyz.mlxkj.gbqlog.mapper.RefBandMapper;
import xyz.mlxkj.gbqlog.mapper.RefModeMapper;

import java.math.BigDecimal;
import java.util.List;

/**
 * 波段/模式参考数据，带 60 秒本地缓存，避免批量导入时反复查库。
 */
@Service
@RequiredArgsConstructor
public class RefDataService {

    private final RefBandMapper bandMapper;
    private final RefModeMapper modeMapper;

    private volatile List<RefBand> bands;
    private volatile List<RefMode> modes;
    private volatile long loadedAt;

    public List<RefBand> bands() {
        ensure();
        return bands;
    }

    public List<RefMode> modes() {
        ensure();
        return modes;
    }

    private void ensure() {
        if (bands == null || modes == null || System.currentTimeMillis() - loadedAt > 60_000) {
            synchronized (this) {
                if (bands == null || modes == null || System.currentTimeMillis() - loadedAt > 60_000) {
                    bands = bandMapper.selectList(Wrappers.<RefBand>lambdaQuery().orderByAsc(RefBand::getStartMhz));
                    modes = modeMapper.selectList(Wrappers.<RefMode>lambdaQuery().orderByAsc(RefMode::getId));
                    loadedAt = System.currentTimeMillis();
                }
            }
        }
    }

    public String bandOf(BigDecimal freqMhz) {
        if (freqMhz == null) {
            return null;
        }
        double mhz = freqMhz.doubleValue();
        for (RefBand band : bands()) {
            if (band.getStartMhz() == null || band.getEndMhz() == null) {
                continue;
            }
            if (mhz >= band.getStartMhz().doubleValue() && mhz <= band.getEndMhz().doubleValue()) {
                return band.getName();
            }
        }
        return null;
    }

    public String defaultRst(String mode) {
        if (mode == null) {
            return "59";
        }
        return modes().stream()
                .filter(m -> m.getName().equalsIgnoreCase(mode))
                .map(RefMode::getDefaultRst)
                .filter(v -> v != null && !v.isBlank())
                .findFirst()
                .orElse(mode.equalsIgnoreCase("CW") ? "599" : "59");
    }

    public void invalidate() {
        loadedAt = 0;
    }
}
