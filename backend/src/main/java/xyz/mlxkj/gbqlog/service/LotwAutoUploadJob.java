package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.LotwAccount;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.LotwAccountMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * LoTW 定时自动上传。
 *
 * <p>只处理在 LoTW 页面显式开启「自动上传」的账号；间隔取自账号配置（默认 24 小时）。
 * 每轮检查只做「是否到期」判断，真正的上传仍走 {@link LotwService#upload}，
 * 因此待上传过滤、按台站/证书分组、已确认跳过等规则与手动上传完全一致。</p>
 *
 * <p>上传失败只写回账号状态并记日志，不抛异常，避免一轮失败影响下一轮。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LotwAutoUploadJob {

    private final AppProperties props;
    private final LotwAccountMapper accountMapper;
    private final AppUserMapper userMapper;
    private final LotwService lotwService;

    @Scheduled(fixedDelayString = "${gbqlog.lotw.auto-upload-check-ms:300000}", initialDelayString = "60000")
    public synchronized void tick() {
        if (!props.getLotw().isAutoUploadEnabled()) {
            return;
        }
        List<LotwAccount> accounts = accountMapper.selectList(Wrappers.<LotwAccount>lambdaQuery()
                .eq(LotwAccount::getAutoUploadEnabled, true));
        LocalDateTime now = Times.now();
        for (LotwAccount acc : accounts) {
            int hours = acc.getAutoUploadIntervalHours() == null ? 24 : acc.getAutoUploadIntervalHours();
            LocalDateTime last = acc.getLastAutoUploadAt();
            if (last != null && last.plusHours(hours).isAfter(now)) {
                continue;
            }
            AppUser user = userMapper.selectById(acc.getUserId());
            if (user == null || !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
                continue;
            }
            String status;
            try {
                AuthUser auth = new AuthUser(user.getId(), user.getUsername(), user.getRole());
                Map<String, Object> result = lotwService.upload(auth);
                status = "成功：" + (result.get("message") == null ? "已上传" : result.get("message"));
                log.info("LoTW 自动上传成功：user={}，{}", user.getId(), status);
            } catch (BizException e) {
                // 「没有待上传」是正常情况，不当作失败
                status = "跳过：" + e.getMessage();
                log.info("LoTW 自动上传跳过：user={}，{}", user.getId(), e.getMessage());
            } catch (Exception e) {
                status = "失败：" + e.getMessage();
                log.warn("LoTW 自动上传失败：user={}", user.getId(), e);
            }
            // 只更新自动上传字段：upload() 可能已更新证书/账号；整对象 updateById 会把
            // 刚写入的 last_download 等字段覆盖回旧值。
            accountMapper.update(null, Wrappers.<LotwAccount>lambdaUpdate()
                    .eq(LotwAccount::getId, acc.getId())
                    .set(LotwAccount::getLastAutoUploadAt, now)
                    .set(LotwAccount::getLastAutoUploadStatus,
                            status.length() > 250 ? status.substring(0, 250) : status));

            // 自动下载确认结果：与上传同一轮检查，间隔独立
            if (Boolean.TRUE.equals(acc.getAutoDownloadEnabled())
                    && acc.getLotwPasswordEnc() != null && !acc.getLotwPasswordEnc().isBlank()) {
                int dHours = acc.getAutoDownloadIntervalHours() == null ? 24 : acc.getAutoDownloadIntervalHours();
                LocalDateTime dLast = acc.getLastAutoDownloadAt();
                if (dLast == null || !dLast.plusHours(dHours).isAfter(now)) {
                    try {
                        AuthUser auth = new AuthUser(user.getId(), user.getUsername(), user.getRole());
                        Map<String, Object> down = lotwService.download(null, false, auth);
                        String st = "成功：" + down.get("message");
                        acc.setLastAutoDownloadStatus(st.length() > 250 ? st.substring(0, 250) : st);
                        log.info("LoTW 自动下载成功：user={}，{}", user.getId(), st);
                    } catch (BizException e) {
                        String st = "跳过：" + e.getMessage();
                        acc.setLastAutoDownloadStatus(st.length() > 250 ? st.substring(0, 250) : st);
                        log.info("LoTW 自动下载跳过：user={}，{}", user.getId(), e.getMessage());
                    } catch (Exception e) {
                        acc.setLastAutoDownloadStatus("失败：" + e.getMessage());
                        log.warn("LoTW 自动下载失败：user={}", user.getId(), e);
                    }
                    // download() 内部会写 last_download；这里绝不能用旧的 acc 整对象回写，
                    // 否则 last_download 会被覆盖回上一次值，下次又从老日期开始扫。
                    accountMapper.update(null, Wrappers.<LotwAccount>lambdaUpdate()
                            .eq(LotwAccount::getId, acc.getId())
                            .set(LotwAccount::getLastAutoDownloadAt, now)
                            .set(LotwAccount::getLastAutoDownloadStatus,
                                    acc.getLastAutoDownloadStatus() == null ? null
                                            : acc.getLastAutoDownloadStatus().length() > 250
                                            ? acc.getLastAutoDownloadStatus().substring(0, 250)
                                            : acc.getLastAutoDownloadStatus()));
                }
            }
        }
    }
}
