package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.Device;
import xyz.mlxkj.gbqlog.dto.DomainDtos;
import xyz.mlxkj.gbqlog.mapper.DeviceMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DeviceService {

    private final DeviceMapper deviceMapper;
    private final QsoMapper qsoMapper;
    private final AuditService auditService;

    public List<Device> list(AuthUser user) {
        return list(user, false);
    }

    public List<Device> list(AuthUser user, boolean includeArchived) {
        var query = Wrappers.<Device>lambdaQuery()
                .eq(!user.isAdmin(), Device::getOwnerUserId, user.id())
                .orderByAsc(Device::getDno);
        if (!includeArchived) {
            query.and(w -> w.isNull(Device::getArchived).or().eq(Device::getArchived, false));
        }
        return deviceMapper.selectList(query);
    }

    @Transactional
    public Device create(DomainDtos.DeviceRequest req, AuthUser user) {
        long exists = deviceMapper.selectCount(Wrappers.<Device>lambdaQuery()
                .eq(Device::getOwnerUserId, user.id())
                .eq(Device::getDno, req.dno().trim()));
        if (exists > 0) {
            throw new BizException(400, "设备编号已存在");
        }
        Device device = new Device();
        device.setOwnerUserId(user.id());
        apply(device, req);
        deviceMapper.insert(device);
        auditService.log("DEVICE_CREATE", "device", device.getId(), device.getDno() + " " + device.getName());
        return device;
    }

    @Transactional
    public Device update(Long id, DomainDtos.DeviceRequest req, AuthUser user) {
        Device device = require(id, user);
        apply(device, req);
        deviceMapper.updateById(device);
        auditService.log("DEVICE_UPDATE", "device", id, device.getDno() + " " + device.getName());
        return device;
    }

    @Transactional
    public Device setArchived(Long id, boolean archived, AuthUser user) {
        Device device = require(id, user);
        device.setArchived(archived);
        deviceMapper.updateById(device);
        auditService.log(archived ? "DEVICE_ARCHIVE" : "DEVICE_UNARCHIVE", "device", id, device.getDno());
        return device;
    }

    @Transactional
    public void delete(Long id, AuthUser user) {
        Device device = require(id, user);
        long qsos = qsoMapper.selectCount(Wrappers.<xyz.mlxkj.gbqlog.domain.entity.Qso>lambdaQuery()
                .eq(xyz.mlxkj.gbqlog.domain.entity.Qso::getDeviceId, id));
        if (qsos > 0) {
            throw new BizException(400, "该设备下仍有 " + qsos + " 条 QSO，请使用折叠而不是删除");
        }
        deviceMapper.deleteById(device.getId());
        auditService.log("DEVICE_DELETE", "device", id, device.getDno() + " " + device.getName());
    }

    private void apply(Device device, DomainDtos.DeviceRequest req) {
        device.setDno(req.dno().trim());
        device.setName(req.name().trim());
        device.setSerialNo(req.serialNo());
        device.setDeviceType(req.deviceType());
        device.setAntenna(req.antenna());
        device.setPowerWatts(req.powerWatts());
        device.setNote(req.note());
    }

    private Device require(Long id, AuthUser user) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw BizException.notFound("设备");
        }
        if (!user.isAdmin() && !device.getOwnerUserId().equals(user.id())) {
            throw BizException.forbidden("无权操作该设备");
        }
        return device;
    }
}
