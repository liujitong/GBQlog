package xyz.mlxkj.gbqlog.config;

import xyz.mlxkj.gbqlog.util.Times;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.UserSetting;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.UserSettingMapper;
import xyz.mlxkj.gbqlog.service.DxccService;
import xyz.mlxkj.gbqlog.service.LogbookConsolidator;
import xyz.mlxkj.gbqlog.service.SubdivisionService;



/**
 * 启动初始化：管理员账号、DXCC 前缀索引。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StartupInitializer implements ApplicationRunner {

    private final AppProperties props;
    private final AppUserMapper userMapper;
    private final UserSettingMapper settingMapper;
    private final PasswordEncoder passwordEncoder;
    private final DxccService dxccService;
    private final SubdivisionService subdivisionService;
    private final LogbookConsolidator logbookConsolidator;

    @Override
    public void run(ApplicationArguments args) {
        ensureAdmin();
        try {
            logbookConsolidator.consolidate();
        } catch (Exception e) {
            log.error("日志簿归一失败（一个执照呼号一本），请检查数据后重启", e);
        }
        try {
            dxccService.reload();
        } catch (Exception e) {
            log.error("DXCC 数据初始化失败", e);
        }
        backfillSubdivision();
        log.info("GBQlog {} 启动完成，默认管理员：{}", props.getVersion(), props.getAdmin().getUsername());
    }

    /**
     * 历史 QSO 的「地区」回填（幂等）：只补 {@code subdivision IS NULL} 的行。
     *
     * <p>必须放在 {@code dxccService.reload()} 之后 —— 解析要用最新的前缀表；
     * 异常只记 ERROR，<b>不得阻断启动</b>：地区只是展示字段，不值得让服务起不来。</p>
     */
    private void backfillSubdivision() {
        AppProperties.Subdivision.Backfill cfg = props.getSubdivision().getBackfill();
        if (!cfg.isEnabled()) {
            log.info("已按 gbqlog.subdivision.backfill.enabled=false 跳过 QSO 地区回填");
            return;
        }
        try {
            SubdivisionService.BackfillResult r = subdivisionService.backfill(cfg.getMaxRows(), false);
            log.info("QSO 地区回填完成：scanned={} updated={} skipped={} 耗时 {} ms",
                    r.scanned(), r.updated(), r.skipped(), r.elapsedMs());
        } catch (Exception e) {
            log.error("QSO 地区回填失败（不影响启动，可用管理端点重跑）", e);
        }
    }

    private void ensureAdmin() {
        String username = props.getAdmin().getUsername();
        AppUser exists = userMapper.selectOne(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getUsername, username));
        if (exists != null) {
            if (props.getAdmin().isResetPassword()) {
                exists.setPasswordHash(passwordEncoder.encode(props.getAdmin().getPassword()));
                exists.setStatus("ACTIVE");
                exists.setEmailVerified(true);
                exists.setUpdatedAt(Times.now());
                userMapper.updateById(exists);
                log.warn("已按 GBQLOG_ADMIN_RESET_PASSWORD=true 重置管理员 {} 的密码；"
                        + "请把该变量改为 false 并重启，避免每次启动都重置", username);
            }
            return;
        }
        // 库里已有用户但默认用户名不在（例如安装向导把管理员改了名）：绝不能再默默新建一个
        // 默认密码账号——既会和现有账号抢唯一键，也等于每次重启都发一个 admin/admin123。
        Long userCount = userMapper.selectCount(null);
        if (userCount != null && userCount > 0) {
            log.warn("默认管理员 {} 不存在，但库中已有 {} 个用户，跳过自动创建（忘记密码请用 "
                    + "GBQLOG_ADMIN_RESET_PASSWORD=true 重置现有管理员）", username, userCount);
            return;
        }
        AppUser admin = new AppUser();
        admin.setUsername(username);
        admin.setPasswordHash(passwordEncoder.encode(props.getAdmin().getPassword()));
        admin.setNickname("系统管理员");
        admin.setEmail(props.getAdmin().getEmail());
        admin.setRole("SYSTEM_ADMIN");
        admin.setStatus("ACTIVE");
        admin.setEmailVerified(true);
        admin.setCreatedAt(Times.now());
        admin.setUpdatedAt(Times.now());
        userMapper.insert(admin);

        UserSetting setting = new UserSetting();
        setting.setUserId(admin.getId());
        setting.setLocale("zh-CN");
        setting.setTheme("light");
        setting.setTimezone("Asia/Shanghai");
        setting.setPublicQso(true);
        setting.setUpdatedAt(Times.now());
        settingMapper.insert(setting);
        log.warn("已创建默认管理员 {}，请尽快修改密码（环境变量 GBQLOG_ADMIN_PASSWORD）", username);
    }
}
