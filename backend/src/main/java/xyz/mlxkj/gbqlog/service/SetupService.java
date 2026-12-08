package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.Callsign;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.UserAddress;
import xyz.mlxkj.gbqlog.domain.entity.UserSetting;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.dto.SetupDtos;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.CallsignMapper;
import xyz.mlxkj.gbqlog.mapper.LogbookMapper;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.UserAddressMapper;
import xyz.mlxkj.gbqlog.mapper.UserSettingMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.util.Times;

import javax.sql.DataSource;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 首次安装向导：创建管理员、导入数据库 SQL、（DXCC 检查复用 /api/admin/dxcc*）。
 *
 * <p>「未初始化」的判定：系统里没有用户，或者自动创建的管理员仍在用默认密码
 * （{@code admin/admin123}，且操作者没有通过 {@code GBQLOG_ADMIN_PASSWORD} 覆盖）。
 * 这样向导只在真正需要的时候出现，配好环境变量的部署不会被它打扰。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SetupService {

    private static final long MAX_SQL_BYTES = 64L * 1024 * 1024;
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?im)^\\s*(USE|DELIMITER|CREATE\\s+DATABASE|DROP\\s+DATABASE|CREATE\\s+USER|GRANT|REVOKE)\\b");

    /** 允许从完整 mysqldump 里取数据的业务表；app_user / flyway / 审计等一律不导入。 */
    private static final Set<String> IMPORT_TABLES = Set.of(
            "callsign", "station", "logbook", "logbook_operator", "qso",
            "qsl_card", "card_exchange", "device", "user_address");

    private static final Pattern INSERT_HEAD = Pattern.compile(
            "(?is)^INSERT\\s+INTO\\s+`?([A-Za-z0-9_]+)`?\\s*[\\(VALUES]");
    private static final Pattern INSERT_NO_COLUMNS = Pattern.compile(
            "(?is)^INSERT\\s+INTO\\s+`?[A-Za-z0-9_]+`?\\s+VALUES");
    private static final Pattern CREATE_HEAD = Pattern.compile(
            "(?is)^CREATE\\s+TABLE\\s+`?([A-Za-z0-9_]+)`?\\s*\\(");

    /** 老库转储统一清空的业务表（顺序照顾外键）。 */
    private static final String IMPORT_HEADER = """
            SET NAMES utf8mb4;
            SET FOREIGN_KEY_CHECKS=0;
            SET @admin := (SELECT id FROM app_user WHERE role='SYSTEM_ADMIN' ORDER BY id LIMIT 1);
            DELETE FROM qsl_card;
            DELETE FROM card_exchange;
            DELETE FROM qso;
            DELETE FROM logbook_operator;
            DELETE FROM logbook;
            DELETE FROM device;
            DELETE FROM station;
            DELETE FROM callsign;
            DELETE FROM user_address;
            """;

    /**
     * 老库里的 user_id 全指向已丢弃的旧账号，导入后统一挂到当前管理员。
     * 成员表直接按日志簿重建一行 OWNER，避免多用户 id 撞主键；
     * 通讯地址可能有多个旧 user_id，合并成管理员名下的一行。
     */
    private static final String IMPORT_REMAP = """
            UPDATE callsign SET user_id = @admin;
            UPDATE station SET owner_user_id = @admin;
            UPDATE logbook SET created_by = @admin;
            DELETE FROM logbook_operator;
            INSERT INTO logbook_operator (logbook_id, user_id, role, created_at)
              SELECT id, @admin, 'SUPER_ADMIN', NOW() FROM logbook;
            UPDATE device SET owner_user_id = @admin;
            SET @addr_name := (SELECT name FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_line := (SELECT address FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_tel := (SELECT telephone FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_zip := (SELECT zip_code FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_country := (SELECT country FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_prov := (SELECT province FROM user_address ORDER BY user_id LIMIT 1);
            SET @addr_city := (SELECT city FROM user_address ORDER BY user_id LIMIT 1);
            DELETE FROM user_address;
            -- 新数据包可能完全不带通讯地址；没有就不要凭空插一行空地址
            INSERT INTO user_address (user_id, name, address, telephone, zip_code,
                                      country, province, city, updated_at)
            SELECT @admin, @addr_name, @addr_line, @addr_tel, @addr_zip,
                   @addr_country, @addr_prov, @addr_city, NOW()
            FROM DUAL WHERE @addr_name IS NOT NULL;
            """;

    /** 清洗后的脚本 + 识别出的格式，统一给 importSql 用。 */
    private record PreparedScript(String sql, String format, int statements) {
    }

    /**
     * {@link AppProperties.Admin#getPassword()} 的出厂默认值。判断「管理员还是初始状态」时
     * 必须跟这个字面量比，而不能跟 props 比——运维用 GBQLOG_ADMIN_PASSWORD 配好密码后，
     * props 里就是真密码，若拿它比对，配好的部署反而会被误判成未初始化、向导重新弹出。
     */
    private static final String FACTORY_DEFAULT_PASSWORD = "admin123";

    /**
     * 向导完成标记（app_setting 表）。
     *
     * <p>只按「管理员密码是否仍是出厂默认」判断初始化状态会漏一种情况：
     * 操作者把密码设成 admin123（或部署环境 GBQLOG_ADMIN_PASSWORD 正好就是 admin123），
     * 向导走完了、状态却还是「未初始化」，前端每次进页面都被弹回向导。
     * 向导成功时落这个标记，之后以标记为准。</p>
     */
    private static final String SETUP_COMPLETED_KEY = "setup.completed";

    private final AppProperties props;
    private final AppUserMapper userMapper;
    private final UserSettingMapper settingMapper;
    private final UserAddressMapper addressMapper;
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final LogbookMapper logbookMapper;
    private final QsoMapper qsoMapper;
    private final PasswordEncoder passwordEncoder;
    private final RsaService rsaService;
    private final AuthService authService;
    private final AuditService auditService;
    private final LogbookService logbookService;
    private final SubdivisionService subdivisionService;
    private final AppSettingService appSettingService;
    private final LegacyDumpService legacyDumpService;
    private final CallsignMapper callsignMapper;
    private final Environment env;

    public SetupDtos.StatusResponse status() {
        long users = userMapper.selectCount(null);
        AppUser admin = findDefaultAdmin();
        boolean defaultPasswordInUse = admin != null
                && passwordEncoder.matches(FACTORY_DEFAULT_PASSWORD, admin.getPasswordHash());
        boolean wizardDone = "true".equalsIgnoreCase(appSettingService.get(SETUP_COMPLETED_KEY, "false"));
        boolean initialized = users > 0 && (wizardDone || !defaultPasswordInUse);
        return new SetupDtos.StatusResponse(initialized, users, props.getAdmin().getUsername());
    }

    /**
     * 向导第一步：部署环境自检（只读，不阻塞安装）。
     *
     * <p>数据库连不上属于阻塞项；时区、磁盘、对外地址只提示，运维可以在部署后调整。</p>
     */
    public SetupDtos.ChecksResponse checks() {
        List<SetupDtos.CheckItem> items = new ArrayList<>();
        String dsUrl = env.getProperty("spring.datasource.url", "");
        String db = dsUrl.startsWith("jdbc:mysql:") ? "MySQL"
                : dsUrl.startsWith("jdbc:h2:") ? "H2" : "未知";
        String dbVersion = "";
        boolean dbOk = false;
        try (Connection conn = dataSource.getConnection()) {
            // 版本号从 JDBC 元数据取：MySQL 的 SELECT VERSION() 在 H2 上会报
            // 「Function "version" not found」，自检会把好库判成阻塞项。
            try {
                dbVersion = conn.getMetaData().getDatabaseProductVersion();
            } catch (Exception ignored) {
                dbVersion = "";
            }
            // 再跑一条各数据库通用的探活语句，确认连接真的能执行查询
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1")) {
                rs.next();
            }
            dbOk = true;
        } catch (Exception e) {
            dbVersion = rootMessage(e);
        }
        items.add(new SetupDtos.CheckItem("database", "数据库连接", dbOk, true,
                dbOk ? db + " " + dbVersion : db + " 连接失败：" + dbVersion));

        String schema = schemaVersion();
        items.add(new SetupDtos.CheckItem("schema", "表结构（Flyway）", !"-".equals(schema), false,
                "-".equals(schema) ? "还没有执行过迁移" : "迁移版本 V" + schema));

        TimeZone tz = TimeZone.getDefault();
        int offset = tz.getOffset(System.currentTimeMillis()) / 3_600_000;
        items.add(new SetupDtos.CheckItem("timezone", "服务端时区", true, false,
                tz.getID() + "（UTC" + (offset >= 0 ? "+" : "") + offset + "），库内时间统一按 UTC 存储"));

        long freeMb = new File(".").getUsableSpace() / 1024 / 1024;
        items.add(new SetupDtos.CheckItem("disk", "数据目录剩余空间", freeMb >= 1024, false,
                freeMb + " MB" + (freeMb < 1024 ? "，建议至少保留 1 GB 用于备份与升级" : "")));

        String base = props.getPublicBaseUrl() == null ? "" : props.getPublicBaseUrl();
        boolean localBase = base.contains("localhost") || base.contains("127.0.0.1");
        items.add(new SetupDtos.CheckItem("public-url", "对外访问地址", !localBase, false,
                localBase ? base + "（公开确认/签收链接会指向本机，部署后请在 .env 改 GBQLOG_PUBLIC_URL）"
                        : base));

        SetupDtos.StatusResponse st = status();
        items.add(new SetupDtos.CheckItem("init", "初始化状态", true, false,
                st.initialized() ? "已初始化（用户 " + st.userCount() + " 个）" : "未初始化，可以开始"));

        return new SetupDtos.ChecksResponse(props.getVersion(), db, schema, st.userCount(),
                st.initialized(), base, tz.getID(), freeMb, items);
    }

    private String schemaVersion() {
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT version FROM flyway_schema_history WHERE success = TRUE "
                             + "ORDER BY installed_rank DESC LIMIT 1")) {
            return rs.next() ? rs.getString(1) : "-";
        } catch (Exception e) {
            return "-";
        }
    }

    /**
     * 向导第二步（可选）：批量创建实际操作员账户。
     *
     * <p>操作员是普通用户（role=USER），进不了系统管理；建好后由管理员在
     * 「日志簿 → 成员」里把他们加成 OPERATOR。逐条创建，一条失败不影响其余。</p>
     */
    public SetupDtos.OperatorsResult createOperators(List<SetupDtos.OperatorSpec> operators) {
        if (!status().initialized()) {
            throw new BizException(400, "请先完成管理员账户创建");
        }
        int created = 0;
        List<String> failures = new ArrayList<>();
        for (SetupDtos.OperatorSpec op : operators) {
            String username = op.username() == null ? "" : op.username().trim();
            try {
                if (!username.matches("[A-Za-z0-9_.\\-]{3,32}")) {
                    throw new BizException(400, "用户名只能包含字母、数字、下划线、点或中划线，长度 3-32 位");
                }
                String raw = rsaService.maybeDecrypt(op.password(), op.encrypted());
                if (raw == null || raw.length() < 8) {
                    throw new BizException(400, "密码至少 8 位");
                }
                if (raw.length() > 64) {
                    throw new BizException(400, "密码最长 64 位");
                }
                if (userMapper.selectCount(Wrappers.<AppUser>lambdaQuery()
                        .eq(AppUser::getUsername, username)) > 0) {
                    throw new BizException(400, "用户名已被占用");
                }
                String nickname = op.nickname() == null || op.nickname().isBlank()
                        ? username : op.nickname().trim();
                AppUser user = new AppUser();
                user.setUsername(username);
                user.setPasswordHash(passwordEncoder.encode(raw));
                user.setNickname(nickname);
                user.setRole("USER");
                user.setStatus("ACTIVE");
                user.setEmailVerified(true);
                user.setCreatedAt(Times.now());
                user.setUpdatedAt(Times.now());
                userMapper.insert(user);

                UserSetting setting = new UserSetting();
                setting.setUserId(user.getId());
                setting.setLocale("zh-CN");
                setting.setTheme("light");
                setting.setTimezone("Asia/Shanghai");
                setting.setPublicQso(true);
                setting.setUpdatedAt(Times.now());
                settingMapper.insert(setting);

                UserAddress address = new UserAddress();
                address.setUserId(user.getId());
                address.setName(nickname);
                address.setUpdatedAt(Times.now());
                addressMapper.insert(address);

                created++;
            } catch (BizException e) {
                failures.add(username + "：" + e.getMessage());
            } catch (Exception e) {
                failures.add(username + "：创建失败（" + rootMessage(e) + "）");
            }
        }
        auditService.log("SETUP_OPERATORS", "user", null,
                "向导创建操作员 " + created + " 个，失败 " + failures.size() + " 个");
        log.warn("首次安装向导创建操作员 {} 个，失败 {} 个", created, failures.size());
        return new SetupDtos.OperatorsResult(created, failures);
    }

    /** 向导第一步：创建（或接管默认）管理员，返回登录态让向导直接进入下一步。 */
    @Transactional
    public AuthDtos.TokenResponse initialize(SetupDtos.InitializeRequest req) {
        if (status().initialized()) {
            throw new BizException(400, "系统已完成初始化，请直接登录；如需重建管理员请联系运维");
        }
        String username = req.username().trim();
        if (!username.matches("[A-Za-z0-9_\\-]{3,32}")) {
            throw new BizException(400, "用户名只能包含字母、数字、下划线或中划线，长度 3-32 位");
        }
        String raw = rsaService.maybeDecrypt(req.password(), req.encrypted());
        if (raw == null || raw.length() < 8) {
            throw new BizException(400, "密码至少 8 位");
        }
        if (raw.length() > 64) {
            throw new BizException(400, "密码最长 64 位");
        }

        AppUser admin = findDefaultAdmin();
        boolean tookOver = admin != null;
        // 用户名被其他账号占用要提前拦下，别让唯一键冲突变成 500
        AppUser nameClash = userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getUsername, username));
        if (nameClash != null && (admin == null || !nameClash.getId().equals(admin.getId()))) {
            throw new BizException(400, "用户名 " + username + " 已被占用，请换一个");
        }
        String nickname = req.nickname() == null || req.nickname().isBlank() ? "管理员" : req.nickname().trim();
        String email = req.email() == null || req.email().isBlank() ? null : req.email().trim();
        if (tookOver) {
            // updateById 会忽略 null 字段（比如清空邮箱），这里用 UpdateWrapper 显式逐列更新
            userMapper.update(null, Wrappers.<AppUser>lambdaUpdate()
                    .eq(AppUser::getId, admin.getId())
                    .set(AppUser::getUsername, username)
                    .set(AppUser::getPasswordHash, passwordEncoder.encode(raw))
                    .set(AppUser::getNickname, nickname)
                    .set(AppUser::getEmail, email)
                    .set(AppUser::getRole, "SYSTEM_ADMIN")
                    .set(AppUser::getStatus, "ACTIVE")
                    .set(AppUser::getEmailVerified, true)
                    .set(AppUser::getUpdatedAt, Times.now()));
            admin.setUsername(username);
        } else {
            admin = new AppUser();
            admin.setUsername(username);
            admin.setPasswordHash(passwordEncoder.encode(raw));
            admin.setNickname(nickname);
            admin.setEmail(email);
            admin.setRole("SYSTEM_ADMIN");
            admin.setStatus("ACTIVE");
            admin.setEmailVerified(true);
            admin.setCreatedAt(Times.now());
            admin.setUpdatedAt(Times.now());
            userMapper.insert(admin);
        }

        UserSetting setting = settingMapper.selectOne(Wrappers.<UserSetting>lambdaQuery()
                .eq(UserSetting::getUserId, admin.getId()));
        if (setting == null) {
            setting = new UserSetting();
            setting.setUserId(admin.getId());
            setting.setLocale("zh-CN");
            setting.setTheme("light");
            setting.setTimezone("Asia/Shanghai");
            setting.setPublicQso(true);
            setting.setUpdatedAt(Times.now());
            settingMapper.insert(setting);
        }

        auditService.logAs(admin.getId(), admin.getUsername(), tookOver ? "SETUP_TAKEOVER" : "SETUP_INIT",
                "user", admin.getId(), "首次安装向导创建管理员");
        // 落「向导已完成」标记：即使密码与出厂默认相同，也不再反复弹向导
        appSettingService.put(SETUP_COMPLETED_KEY, "true");
        log.warn("首次安装向导已{}管理员 {}（请提醒操作者尽快修改密码）",
                tookOver ? "接管默认" : "创建", admin.getUsername());

        return authService.login(new AuthDtos.LoginRequest(username, req.password(), req.encrypted()));
    }

    /**
     * 向导「导入旧库」：老版本 hamlogbook 导出的整库 SQL。
     *
     * <p>与「系统管理 → 数据迁移」里的同名功能不同，向导阶段库里还没有任何呼号，
     * 所以这里先把操作者填写的本台呼号登记到当前管理员名下，再交给
     * {@link LegacyDumpService} 做表结构转换导入；呼号已存在则直接复用。
     * 老库的台站/QSO 都要挂在这个呼号所在的日志簿上，没有它整批数据无处落脚。</p>
     */
    public Map<String, Object> importLegacy(MultipartFile file, String callsign,
                                            String suffixStations, AuthUser user) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择老版本导出的 .sql 文件");
        }
        String base = callsign == null ? "" : callsign.trim().toUpperCase(Locale.ROOT);
        if (base.isEmpty()) {
            throw new BizException(400, "请填写老数据对应的本台呼号，例如 BG2GBQ");
        }
        // 只留执照呼号本体：BG2GBQ/5 这种带后缀的写法按 BG2GBQ 登记
        if (base.contains("/")) {
            base = base.substring(0, base.indexOf('/'));
        }
        Callsign exists = callsignMapper.selectOne(Wrappers.<Callsign>lambdaQuery()
                .eq(Callsign::getCallsign, base));
        if (exists == null) {
            Callsign cs = new Callsign();
            cs.setCallsign(base);
            cs.setUserId(user.id());
            cs.setVerified(true);
            cs.setCreatedAt(Times.now());
            callsignMapper.insert(cs);
            auditService.log("CALLSIGN_CREATE", "callsign", cs.getId(),
                    base + "（安装向导导入旧库时自动登记）");
            log.warn("安装向导：自动登记本台呼号 {} 到管理员 {}", base, user.username());
        } else if (!user.isAdmin() && !exists.getUserId().equals(user.id())) {
            throw new BizException(403, "呼号 " + base + " 不属于当前账号");
        }
        return legacyDumpService.importOldDump(file, base, suffixStations, user);
    }

    /**
     * 向导第二步（可选）：执行上传的数据库 SQL（新版「仅数据」脚本，含 {@code SET @admin}）。
     *
     * <p>用独立连接开 {@code allowMultiQueries=true} 整段执行，保证脚本里的
     * 会话变量、{@code SET FOREIGN_KEY_CHECKS} 都在同一连接内生效。
     * 仅支持 MySQL；H2（开发/测试）直接拒绝。</p>
     *
     * <p><b>整段一个事务</b>：脚本中途报错就整体回滚，不会留下「导了一半」的库。
     * 脚本自身写不全的部分（历史交付包漏了 {@code logbook.callsign}、
     * {@code logbook_operator} 一行都不写）在提交后由自愈补齐。</p>
     */
    public SetupDtos.ImportResult importSql(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "请选择要导入的 .sql 文件");
        }
        if (file.getSize() > MAX_SQL_BYTES) {
            throw new BizException(400, "SQL 文件超过 64MB，请拆分后分批导入");
        }
        String url = env.getProperty("spring.datasource.url", "");
        if (!url.startsWith("jdbc:mysql:")) {
            throw new BizException(400, "数据库 SQL 导入只在 MySQL 部署下可用（当前数据源：" + url + "）");
        }
        PreparedScript prepared = prepareScript(readScript(file));
        String script = prepared.sql();
        if (FORBIDDEN.matcher(script).find()) {
            throw new BizException(400, "脚本包含 USE / DELIMITER / 建库 / 授权类语句，请只导入业务数据的「仅数据」脚本");
        }

        String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "allowMultiQueries=true";
        String username = env.getProperty("spring.datasource.username", "");
        String password = env.getProperty("spring.datasource.password", "");
        long start = System.currentTimeMillis();
        try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password);
             Statement st = conn.createStatement()) {
            // 关掉自动提交：整段脚本要么全部生效，要么一条不落
            conn.setAutoCommit(false);
            try {
                st.execute(script);
                // 交付脚本/整段 SQL 可能带重复 QSO：在提交前用与唯一索引相同的键
                // 清理一次，保留 LoTW 已确认、非“批量导入”备注和 id 较小的一条。
                dedupeQsoRows(conn);
                conn.commit();
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("向导导入 SQL 失败", e);
            throw new BizException(500, "导入失败（已整体回滚）：" + rootMessage(e));
        }
        long millis = System.currentTimeMillis() - start;
        // 提交后自愈：交付脚本写不全的三处（呼号、成员、计数）在这里一次性补齐
        int callbacks = logbookService.backfillCallsigns();
        int owned = logbookService.healOrphanOwnership();
        int resynced = resyncQsoCounts();
        normalizeQslAfterImport();
        // 地区是展示字段，导入的老数据一般没填；失败只记日志，不让整个导入回滚
        int subdivided = backfillSubdivision();
        long qsoCount = qsoMapper.selectCount(null);
        auditService.log("SETUP_IMPORT_SQL", "database", null, file.getOriginalFilename()
                + " (" + prepared.format() + ", " + file.getSize() + "B, 补归属呼号 " + callbacks
                + " 本, 补所有者 " + owned + " 本, 重算计数 " + resynced
                + " 本, 地区回填 " + subdivided + " 条)");
        log.warn("向导导入 SQL 完成：{}（{}，{}B，{}ms，补归属呼号 {} 本，补所有者 {} 本，重算计数 {} 本，地区回填 {} 条）",
                file.getOriginalFilename(), prepared.format(), file.getSize(), millis,
                callbacks, owned, resynced, subdivided);
        return new SetupDtos.ImportResult(file.getSize(), millis,
                "导入完成（" + ("mysql-dump".equals(prepared.format()) ? "老版本 mysqldump" : "交付数据包")
                        + "，通联 " + qsoCount + " 条；补归属呼号 " + callbacks
                        + " 本、补所有者 " + owned + " 本、重算计数 " + resynced
                        + " 本、地区回填 " + subdivided + " 条）",
                prepared.format(), prepared.statements(), qsoCount);
    }

    /**
     * 交付脚本里的 QSL 卡片是老版本数据：邮寄方式可能还是 ADIF 单字母 B/D/E，
     * 平信没有单号；图片库也可能没带。导入后统一纠正，保证新装实例直接可读。
     *
     * <p>只对 {@code LEGACY-} 前缀的卡片做平信纠正；B/D/E 只在卡面没有更具体
     * 信息时映射为业务枚举，不覆盖已规范化的记录。</p>
     */
    /** 整段 SQL 导入后的兜底去重，口径与 QSO 唯一键一致。 */
    private void dedupeQsoRows(Connection conn) throws Exception {
        List<Long> ids = new ArrayList<>();
        String sql = """
                SELECT id FROM (
                  SELECT id, ROW_NUMBER() OVER (
                    PARTITION BY logbook_id, UPPER(callsign), UPPER(COALESCE(band, '')),
                                 UPPER(COALESCE(mode, '')), qso_time_utc
                    ORDER BY CASE WHEN lotw_rcvd = 'Y' THEN 0 ELSE 1 END,
                             CASE WHEN remark IS NULL OR remark = '日志系统批量导入' THEN 1 ELSE 0 END,
                             id
                  ) rn
                  FROM qso WHERE deleted = 0
                ) t WHERE rn > 1
                """;
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("UPDATE qso SET deleted = 1 WHERE id = ?")) {
            for (Long id : ids) {
                ps.setLong(1, id);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        log.warn("SQL 导入兜底去重：软删除 {} 条重复 QSO", ids.size());
    }

    private void normalizeQslAfterImport() {
        try {
            jdbc.update("UPDATE qsl_card SET mail_way = 'CN_POST_ORDINARY', mail_no = NULL, tracking_no = NULL "
                    + "WHERE qsl_no LIKE 'LEGACY-%' AND (mail_way IS NULL OR mail_way IN ('B','BUREAU','D','DIRECT','E','ELECTRONIC'))");
            jdbc.update("UPDATE qsl_card SET mail_way = 'BUREAU' WHERE mail_way = 'B'");
            jdbc.update("UPDATE qsl_card SET mail_way = 'DIRECT' WHERE mail_way = 'D'");
            jdbc.update("UPDATE qsl_card SET mail_way = 'ELECTRONIC' WHERE mail_way = 'E'");
            jdbc.update("INSERT INTO qsl_image (code, name, image_url, note, created_at, updated_at) "
                    + "SELECT c.legacy_qsl_no, c.legacy_qsl_no, MAX(c.image_url), '交付数据包导入', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP "
                    + "FROM qsl_card c WHERE c.legacy_qsl_no IS NOT NULL AND c.legacy_qsl_no <> '' "
                    + "AND c.image_url IS NOT NULL AND c.image_url <> '' "
                    + "AND NOT EXISTS (SELECT 1 FROM qsl_image i WHERE i.code = c.legacy_qsl_no) "
                    + "GROUP BY c.legacy_qsl_no");
            jdbc.update("UPDATE qsl_card SET image_code = legacy_qsl_no "
                    + "WHERE legacy_qsl_no IS NOT NULL AND legacy_qsl_no <> '' AND image_code IS NULL");
            jdbc.update("UPDATE card_exchange SET receive = CASE WHEN receive IN ('1','Y') THEN 'Y' ELSE 'N' END, "
                    + "send = CASE WHEN send IN ('1','Y') THEN 'Y' ELSE 'N' END");
        } catch (Exception e) {
            log.warn("导入后 QSL 数据规范化失败（不影响主数据）：{}", e.toString());
        }
    }

    /**
     * 导入后按对方呼号补 DXCC 下一级地区（中国省份 / 日本呼号区）。
     *
     * <p>幂等：只处理 {@code subdivision} 为空的行，重复导入不会重复写。
     * 与启动时的回填同一套实现，上限同为 5 万行，够覆盖一次整库导入。</p>
     *
     * @return 真正被写入的行数；失败返回 0 并记日志，不抛出
     */
    private int backfillSubdivision() {
        try {
            SubdivisionService.BackfillResult r = subdivisionService.backfill(50000, false);
            return r.updated();
        } catch (Exception e) {
            log.warn("导入后地区回填失败（不影响导入结果）：{}", e.toString());
            return 0;
        }
    }

    /**
     * 整段 SQL 是直接插表的，应用层的冗余计数（{@code logbook.qso_count}）不会被触发，
     * 导入完按 qso 实际行数重算一遍，避免列表上显示 4 条、点进去却是 51 条。
     */
    private int resyncQsoCounts() {
        int changed = 0;
        for (Logbook lb : logbookMapper.selectList(null)) {
            long actual = qsoMapper.countByLogbook(lb.getId());
            if (lb.getQsoCount() == null || lb.getQsoCount() != (int) actual) {
                Logbook patch = new Logbook();
                patch.setId(lb.getId());
                patch.setQsoCount((int) actual);
                logbookMapper.updateById(patch);
                changed++;
            }
        }
        return changed;
    }

    /**
     * 识别上传脚本：
     * · 交付包「仅数据」脚本（含 SET @admin）原样执行；
     * · 老版本完整 mysqldump 只保留业务表 INSERT，丢掉建表、锁表、app_user、flyway 等。
     */
    private PreparedScript prepareScript(String script) {
        String lower = script.toLowerCase(Locale.ROOT);
        boolean fullDump = lower.contains("create table") || lower.contains("-- mysql dump");
        if (!fullDump) {
            return new PreparedScript(script, "delivery-package", countStatements(script));
        }
        String cleaned = sanitizeDump(script);
        return new PreparedScript(cleaned, "mysql-dump", countStatements(cleaned));
    }

    /**
     * 把老版本完整 mysqldump 清洗成「仅数据」脚本。
     *
     * <p>只保留 {@link #IMPORT_TABLES} 里的 INSERT；先在头部清空业务表，尾部把旧 user_id
     * 统一挂到当前管理员。没有列名的 {@code INSERT INTO t VALUES} 直接拒绝——列顺序对不上，
     * 硬塞进去只会把数据写错列。</p>
     */
    private String sanitizeDump(String script) {
        StringBuilder filtered = new StringBuilder();
        for (String line : script.split("\\R")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("--") || t.startsWith("#")
                    || t.startsWith("/*") || t.startsWith("LOCK TABLES")
                    || t.startsWith("UNLOCK TABLES")) {
                continue;
            }
            filtered.append(line).append('\n');
        }
        // mysqldump 默认写 `INSERT INTO t VALUES ...`（不带列名），列顺序以它自己的 CREATE TABLE 为准。
        // 先把建表语句里的列名记下来，遇到无列名 INSERT 时补成 `INSERT INTO t (c1,c2,...) VALUES`，
        // 新版本多出来的列交给默认值，这样老结构也能安全落进新表。
        Map<String, List<String>> columnsByTable = new HashMap<>();
        List<String> kept = new ArrayList<>();
        for (String stmt : splitStatements(filtered.toString())) {
            String t = stmt.trim();
            if (t.isEmpty()) {
                continue;
            }
            Matcher create = CREATE_HEAD.matcher(t);
            if (create.find()) {
                String table = create.group(1).toLowerCase(Locale.ROOT);
                if (IMPORT_TABLES.contains(table)) {
                    columnsByTable.put(table, parseColumns(t));
                }
                continue;
            }
            Matcher m = INSERT_HEAD.matcher(t);
            if (!m.find()) {
                continue;
            }
            String table = m.group(1).toLowerCase(Locale.ROOT);
            if (!IMPORT_TABLES.contains(table)) {
                continue;
            }
            if (INSERT_NO_COLUMNS.matcher(t).find()) {
                List<String> cols = columnsByTable.get(table);
                if (cols == null || cols.isEmpty()) {
                    throw new BizException(400, "转储里没有表 " + table + " 的建表语句，无法确定列顺序；"
                            + "请改用交付包里的「仅数据」脚本");
                }
                String colList = cols.stream().map(c -> "`" + c + "`")
                        .collect(Collectors.joining(","));
                t = INSERT_NO_COLUMNS.matcher(t).replaceFirst(Matcher.quoteReplacement(
                        "INSERT INTO `" + table + "` (" + colList + ") VALUES"));
            }
            kept.add(t);
        }
        if (kept.isEmpty()) {
            throw new BizException(400, "没有找到可导入的业务数据（callsign / station / logbook / qso 等），"
                    + "请确认这是 GBQlog 数据库转储");
        }
        StringBuilder out = new StringBuilder(IMPORT_HEADER);
        for (String s : kept) {
            out.append(s);
            if (!s.endsWith(";")) {
                out.append(';');
            }
            out.append('\n');
        }
        out.append(IMPORT_REMAP);
        return out.toString();
    }

    /** 从 CREATE TABLE 里按行取出列名；PRIMARY KEY / KEY / CONSTRAINT 等行不以反引号开头，自然跳过。 */
    private static List<String> parseColumns(String createStmt) {
        List<String> cols = new ArrayList<>();
        for (String line : createStmt.split("\\R")) {
            String s = line.trim();
            if (!s.startsWith("`")) {
                continue;
            }
            int end = s.indexOf('`', 1);
            if (end > 1) {
                cols.add(s.substring(1, end));
            }
        }
        return cols;
    }

    /** 按分号切语句，跳过字符串与反引号里的分号。 */
    private static List<String> splitStatements(String script) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        boolean inBacktick = false;
        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (inSingle) {
                cur.append(c);
                if (c == '\\' && i + 1 < script.length()) {
                    cur.append(script.charAt(++i));
                } else if (c == '\'') {
                    if (i + 1 < script.length() && script.charAt(i + 1) == '\'') {
                        cur.append(script.charAt(++i));
                    } else {
                        inSingle = false;
                    }
                }
                continue;
            }
            if (inDouble) {
                cur.append(c);
                if (c == '\\' && i + 1 < script.length()) {
                    cur.append(script.charAt(++i));
                } else if (c == '"') {
                    inDouble = false;
                }
                continue;
            }
            if (inBacktick) {
                cur.append(c);
                if (c == '`') {
                    inBacktick = false;
                }
                continue;
            }
            if (c == '\'') {
                inSingle = true;
                cur.append(c);
            } else if (c == '"') {
                inDouble = true;
                cur.append(c);
            } else if (c == '`') {
                inBacktick = true;
                cur.append(c);
            } else if (c == ';') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (!cur.toString().isBlank()) {
            out.add(cur.toString());
        }
        return out;
    }

    private static int countStatements(String script) {
        return (int) splitStatements(script).stream().filter(s -> !s.isBlank()).count();
    }

    private String readScript(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            String s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (s.startsWith("\uFEFF")) {
                s = s.substring(1);
            }
            if (s.isBlank()) {
                throw new BizException(400, "SQL 文件是空的");
            }
            return s;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "读取 SQL 文件失败：" + rootMessage(e));
        }
    }

    private AppUser findDefaultAdmin() {
        return userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getUsername, props.getAdmin().getUsername()));
    }

    private static String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        return msg == null ? cur.getClass().getSimpleName()
                : msg.substring(0, Math.min(msg.length(), 300));
    }
}
