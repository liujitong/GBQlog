package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;


import java.util.List;
import java.util.Locale;

/**
 * 呼号所有权管理。
 *
 * <p><b>没有审批流程</b>：GBQlog 是单呼号独立使用的系统，系统管理员就是这个呼号的所有者，
 * 需要用的呼号由管理员事先配置好即可。此前那套「普通用户申请 → 管理员审核」的流程
 * 对单人使用的场景纯属负担，已随 {@code callsign_application} 表一并下线。</p>
 *
 * <p>呼号转让 / 换绑走 {@link #transfer}，一次事务里把呼号、台站、日志簿成员一起搬过去。</p>
 */
@Service
@RequiredArgsConstructor
public class CallsignService {

    private final CallsignMapper callsignMapper;
    private final LogbookMapper logbookMapper;
    private final StationMapper stationMapper;
    private final AppUserMapper userMapper;
    private final StationService stationService;
    private final LogbookService logbookService;
    private final AccessService accessService;
    private final AuditService auditService;

    /** 我的呼号；管理员看全部。管理员列表里包含归属账号，便于核对。 */
    public List<Callsign> listMine(Long userId) {
        return callsignMapper.selectList(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getUserId, userId)
                .orderByAsc(Callsign::getCallsign));
    }

    public List<Callsign> listAll() {
        return callsignMapper.selectList(Wrappers.<Callsign>lambdaQuery()
                .orderByAsc(Callsign::getCallsign));
    }

    /**
     * 系统管理员预先配置一个呼号。
     *
     * @param req 含呼号与归属账号；{@code userId} 留空时归属当前管理员本人
     */
    @Transactional
    public Callsign create(DomainDtos.CallsignRequest req, AuthUser user) {
        String call = normalize(req.callsign());
        Callsign bound = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, call));
        if (bound != null) {
            throw new BizException(400, bound.getUserId().equals(user.id())
                    ? "该呼号已配置到你的账号" : "该呼号已被其他账号占用");
        }
        Callsign cs = new Callsign();
        cs.setCallsign(call);
        cs.setUserId(req.userId() == null ? user.id() : req.userId());
        cs.setVerified(true);
        cs.setCreatedAt(Times.now());
        applyAddress(cs, req);
        callsignMapper.insert(cs);
        auditService.log("CALLSIGN_CREATE", "callsign", cs.getId(), call);
        return cs;
    }

    /**
     * 呼号所有权转移（换绑）。
     *
     * <p>老系统的 {@code callsignlink.update} 就是这个动作：呼号转让、登记错人、
     * 换账号使用，以前只能「删了重建」，而删除被台站占用时会被直接拒绝，等于没有出路。</p>
     *
     * <p>一个事务里做四件事：① 改 {@code callsign.user_id}；② 该呼号下所有台站
     * {@code owner_user_id} 改到新账号；③ {@code logbook_operator} 新账号 OWNER、
     * 原账号（若原本是 OWNER）降为 OPERATOR —— <b>成员行与令牌都不删</b>；
     * ④ 写审计 {@code CALLSIGN_TRANSFER}。</p>
     *
     * @param targetUserId 目标账号
     * @param operator     操作者（控制器已限定为系统管理员）
     */
    @Transactional
    public Callsign transfer(Long id, Long targetUserId, AuthUser operator) {
        Callsign cs = callsignMapper.selectById(id);
        if (cs == null) {
            throw BizException.notFound("呼号");
        }
        if (targetUserId == null) {
            throw new BizException(400, "请选择目标账号");
        }
        if (operator != null && targetUserId.equals(operator.id())) {
            throw new BizException(400, "不能把呼号转移给自己");
        }
        if (targetUserId.equals(cs.getUserId())) {
            throw new BizException(400, "该呼号已归属这个账号，无需转移");
        }
        AppUser target = userMapper.selectById(targetUserId);
        if (target == null) {
            throw new BizException(400, "目标账号不存在");
        }
        if (!"ACTIVE".equalsIgnoreCase(target.getStatus() == null ? "" : target.getStatus())) {
            throw new BizException(400, "目标账号已停用，无法接收呼号");
        }

        Long oldUserId = cs.getUserId();
        cs.setUserId(targetUserId);
        callsignMapper.updateById(cs);

        long stations = stationService.transferOwner(cs.getId(), cs.getCallsign(), targetUserId);
        int logbooks = logbookService.transferMembers(cs.getCallsign(), targetUserId, oldUserId);

        auditService.log("CALLSIGN_TRANSFER", "callsign", id, cs.getCallsign()
                + " 归属 " + (oldUserId == null ? "（空）" : oldUserId) + " → " + targetUserId
                + "（台站 " + stations + " 个，日志簿 " + logbooks + " 本）");
        return cs;
    }

    /** 呼号 QSL 地址：管理员、呼号归属人、该呼号日志簿超级管理员可改。 */
    @Transactional
    public Callsign updateQslAddress(Long id, DomainDtos.CallsignAddressRequest req, AuthUser user) {
        Callsign cs = callsignMapper.selectById(id);
        if (cs == null) {
            throw BizException.notFound("呼号");
        }
        boolean allowed = user.isAdmin() || user.id().equals(cs.getUserId());
        if (!allowed) {
            Logbook lb = logbookMapper.selectOne(Wrappers.<Logbook>lambdaQuery()
                    .eq(Logbook::getCallsign, cs.getCallsign()).last("LIMIT 1"));
            allowed = lb != null && accessService.canManage(lb.getId(), user);
        }
        if (!allowed) {
            throw BizException.forbidden("无权维护该呼号的 QSL 地址");
        }
        cs.setQslName(trimTo(req.name(), 64));
        cs.setQslAddress(trimTo(req.address(), 255));
        cs.setQslTelephone(trimTo(req.telephone(), 64));
        cs.setQslZipCode(trimTo(req.zipCode(), 16));
        cs.setQslCountry(trimTo(req.country(), 64));
        cs.setQslProvince(trimTo(req.province(), 64));
        cs.setQslCity(trimTo(req.city(), 64));
        callsignMapper.updateById(cs);
        auditService.log("CALLSIGN_QSL_ADDRESS_UPDATE", "callsign", id, cs.getCallsign());
        return cs;
    }

    private void applyAddress(Callsign cs, DomainDtos.CallsignRequest req) {
        cs.setQslName(trimTo(req.qslName(), 64));
        cs.setQslAddress(trimTo(req.qslAddress(), 255));
        cs.setQslTelephone(trimTo(req.qslTelephone(), 64));
        cs.setQslZipCode(trimTo(req.qslZipCode(), 16));
        cs.setQslCountry(trimTo(req.qslCountry(), 64));
        cs.setQslProvince(trimTo(req.qslProvince(), 64));
        cs.setQslCity(trimTo(req.qslCity(), 64));
    }

    private static String trimTo(String v, int max) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty()) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    @Transactional
    public void deleteMine(Long id, AuthUser user) {
        Callsign cs = callsignMapper.selectById(id);
        if (cs == null) {
            return;
        }
        if (!user.isAdmin() && !cs.getUserId().equals(user.id())) {
            throw BizException.forbidden("无权删除该呼号");
        }
        long stations = stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                .eq(Station::getBaseCallsign, cs.getCallsign()));
        if (stations == 0) {
            // 老数据可能还没拆出 base_callsign，退回按完整呼号前缀匹配
            stations = stationMapper.selectCount(Wrappers.<Station>lambdaQuery()
                    .likeRight(Station::getCallsign, cs.getCallsign()));
        }
        if (stations > 0) {
            throw new BizException(400, "该呼号已被台站使用，无法解绑");
        }
        callsignMapper.deleteById(id);
        auditService.log("CALLSIGN_DELETE", "callsign", id, cs.getCallsign());
    }

    private String normalize(String callsign) {
        if (callsign == null || !callsign.trim().toUpperCase(Locale.ROOT).matches("[A-Z0-9]{3,20}")) {
            throw new BizException(400, "呼号只能包含字母与数字（前后缀请在台站上配置）");
        }
        return callsign.trim().toUpperCase(Locale.ROOT);
    }
}
