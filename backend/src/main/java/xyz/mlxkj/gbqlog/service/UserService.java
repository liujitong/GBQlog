package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.ApiToken;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.UserAddress;
import xyz.mlxkj.gbqlog.domain.entity.UserSetting;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.mapper.ApiTokenMapper;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.UserAddressMapper;
import xyz.mlxkj.gbqlog.mapper.UserSettingMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.JwtAuthFilter;

import java.security.SecureRandom;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppUserMapper userMapper;
    private final UserAddressMapper addressMapper;
    private final UserSettingMapper settingMapper;
    private final ApiTokenMapper tokenMapper;
    private final CallsignService callsignService;
    private final AuditService auditService;

    public Map<String, Object> profile(AuthUser principal) {
        AppUser user = userMapper.selectById(principal.id());
        if (user == null) {
            throw BizException.notFound("用户");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user", AuthService.toView(user));
        m.put("address", addressMapper.selectById(principal.id()));
        m.put("setting", settingMapper.selectById(principal.id()));
        m.put("callsigns", callsignService.listMine(principal.id()));
        return m;
    }

    @Transactional
    public void updateProfile(AuthUser principal, AuthDtos.ProfileRequest req) {
        AppUser user = userMapper.selectById(principal.id());
        String email = AuthService.normalizeEmail(req.email());
        if (email != null && !email.equals(user.getEmail())) {
            long taken = userMapper.selectCount(Wrappers.<AppUser>lambdaQuery()
                    .eq(AppUser::getEmail, email)
                    .ne(AppUser::getId, principal.id()));
            if (taken > 0) {
                throw new BizException(400, "该邮箱已被其他账号使用");
            }
        }
        user.setNickname(req.nickname().trim());
        user.setEmail(email);
        user.setUpdatedAt(Times.now());
        userMapper.updateById(user);
        auditService.log("PROFILE_UPDATE", "user", principal.id(), "更新个人资料");
    }

    @Transactional
    public UserAddress updateAddress(AuthUser principal, AuthDtos.AddressRequest req) {
        UserAddress address = addressMapper.selectById(principal.id());
        if (address == null) {
            address = new UserAddress();
            address.setUserId(principal.id());
        }
        address.setName(req.name());
        address.setAddress(req.address());
        address.setTelephone(req.telephone());
        address.setZipCode(req.zipCode());
        address.setCountry(req.country());
        address.setProvince(req.province());
        address.setCity(req.city());
        address.setUpdatedAt(Times.now());
        if (addressMapper.selectById(principal.id()) == null) {
            addressMapper.insert(address);
        } else {
            addressMapper.updateById(address);
        }
        // 通信地址属个人隐私，也是 QSL 寄递依据，改动必须留痕
        auditService.log("ADDRESS_UPDATE", "user_address", principal.id(),
                address.getName() + " " + address.getCity());
        return address;
    }

    @Transactional
    public UserSetting updateSettings(AuthUser principal, AuthDtos.SettingRequest req) {
        UserSetting setting = settingMapper.selectById(principal.id());
        if (setting == null) {
            setting = new UserSetting();
            setting.setUserId(principal.id());
            setting.setLocale("zh-CN");
            setting.setTheme("light");
            setting.setTimezone("Asia/Shanghai");
            setting.setPublicQso(true);
        }
        if (req.locale() != null) {
            setting.setLocale(req.locale());
        }
        if (req.theme() != null) {
            setting.setTheme(req.theme());
        }
        if (req.timezone() != null) {
            setting.setTimezone(req.timezone());
        }
        if (req.defaultLogbookId() != null) {
            setting.setDefaultLogbookId(req.defaultLogbookId());
        }
        if (req.publicQso() != null) {
            setting.setPublicQso(req.publicQso());
        }
        setting.setUpdatedAt(Times.now());
        if (settingMapper.selectById(principal.id()) == null) {
            settingMapper.insert(setting);
        } else {
            settingMapper.updateById(setting);
        }
        // 公开/私有开关会直接影响访客能看到什么，属于安全相关变更
        auditService.log("SETTING_UPDATE", "user_setting", principal.id(),
                "公开通联=" + setting.getPublicQso() + " 默认日志簿=" + setting.getDefaultLogbookId());
        return setting;
    }

    public List<ApiToken> listTokens(AuthUser principal) {
        return tokenMapper.selectList(Wrappers.<ApiToken>lambdaQuery()
                .eq(ApiToken::getUserId, principal.id())
                .orderByDesc(ApiToken::getId));
    }

    @Transactional
    public Map<String, Object> createToken(AuthUser principal, String name) {
        return createToken(principal, name, "rw");
    }

    /**
     * 签发 API 密钥。
     *
     * @param rights {@code rw} 读写（默认）或 {@code r} 只读；前者对应 Wavelog 的
     *               {@code rights=rw}，后者对应 {@code rights=r}。
     *               存储上用 {@code scopes} 表达：{@code qso:write} / {@code qso:read}。
     */
    @Transactional
    public Map<String, Object> createToken(AuthUser principal, String name, String rights) {
        String level = "r".equalsIgnoreCase(rights) ? "r" : "rw";
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = "gbq_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiToken token = new ApiToken();
        token.setUserId(principal.id());
        token.setName(name == null || name.isBlank() ? "默认令牌" : name.trim());
        token.setTokenHash(JwtAuthFilter.sha256(raw));
        token.setScopes("r".equals(level) ? "qso:read" : "qso:write");
        tokenMapper.insert(token);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", token.getId());
        m.put("name", token.getName());
        m.put("token", raw);
        m.put("rights", level);
        m.put("scopes", token.getScopes());
        m.put("createdAt", token.getCreatedAt());
        // 密钥能读写全部通联数据，签发必须留痕
        auditService.log("TOKEN_CREATE", "api_token", token.getId(),
                token.getName() + " 权限=" + level);
        return m;
    }

    @Transactional
    public void deleteToken(Long id, AuthUser principal) {
        ApiToken token = tokenMapper.selectById(id);
        if (token == null) {
            return;
        }
        if (!principal.isAdmin() && !token.getUserId().equals(principal.id())) {
            throw BizException.forbidden("无权删除该令牌");
        }
        tokenMapper.deleteById(id);
        auditService.log("TOKEN_DELETE", "api_token", id, token.getName());
    }
}
