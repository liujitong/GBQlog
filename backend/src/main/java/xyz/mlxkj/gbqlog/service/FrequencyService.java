package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.FrequencyPreset;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.mapper.FrequencyPresetMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FrequencyService {

    private final FrequencyPresetMapper mapper;
    private final AuditService auditService;

    public List<FrequencyPreset> list(AuthUser user) {
        return mapper.selectList(Wrappers.<FrequencyPreset>lambdaQuery()
                .eq(!user.isAdmin(), FrequencyPreset::getOwnerUserId, user.id())
                .orderByAsc(FrequencyPreset::getName));
    }

    @Transactional
    public FrequencyPreset create(DomainDtos.FrequencyRequest req, AuthUser user) {
        FrequencyPreset preset = new FrequencyPreset();
        preset.setOwnerUserId(user.id());
        apply(preset, req);
        mapper.insert(preset);
        auditService.log("FREQUENCY_CREATE", "frequency_preset", preset.getId(), preset.getName());
        return preset;
    }

    @Transactional
    public FrequencyPreset update(Long id, DomainDtos.FrequencyRequest req, AuthUser user) {
        FrequencyPreset preset = require(id, user);
        apply(preset, req);
        mapper.updateById(preset);
        auditService.log("FREQUENCY_UPDATE", "frequency_preset", id, preset.getName());
        return preset;
    }

    @Transactional
    public void delete(Long id, AuthUser user) {
        FrequencyPreset preset = require(id, user);
        mapper.deleteById(preset.getId());
        auditService.log("FREQUENCY_DELETE", "frequency_preset", id, preset.getName());
    }

    private void apply(FrequencyPreset preset, DomainDtos.FrequencyRequest req) {
        preset.setName(req.name().trim());
        preset.setFreqTx(req.freqTx());
        preset.setFreqRx(req.freqRx());
        preset.setMode(req.mode());
        preset.setNote(req.note());
    }

    private FrequencyPreset require(Long id, AuthUser user) {
        FrequencyPreset preset = mapper.selectById(id);
        if (preset == null) {
            throw BizException.notFound("频率预设");
        }
        if (!user.isAdmin() && !preset.getOwnerUserId().equals(user.id())) {
            throw BizException.forbidden("无权操作该频率预设");
        }
        return preset;
    }
}
