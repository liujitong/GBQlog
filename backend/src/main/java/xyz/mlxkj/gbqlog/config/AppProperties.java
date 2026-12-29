package xyz.mlxkj.gbqlog.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "gbqlog")
public class AppProperties {

    /**
     * 仓库里公开的默认密钥。生产环境沿用它会直接拒绝启动 ——
     * 密钥一旦是公开值，任何人都能对任意 qsoId 自签公开链接。
     */
    public static final String DEFAULT_QSO_TOKEN_SECRET = "GBQlog-Qso-Public-Token-Secret-0123456789";

    /** 兜底值；实际由 application.yml 中的 @project.version@ 注入构建版本 */
    private String version = "dev";
    private String publicBaseUrl = "http://localhost:5173";
    private String qsoTokenSecret = "change-me";

    /**
     * 旧格式（v1）公开链接的校验密钥。留空即关闭旧格式校验；
     * 与 {@link #qsoTokenSecret} 分开是因为它只用于"还能验旧链接"，不参与新链接签发。
     */
    private String qsoTokenLegacySecret = "";

    /** 旧格式校验开关，默认开；只有 {@link #qsoTokenLegacySecret} 非空时才真正生效。 */
    private boolean qsoTokenLegacyEnabled = true;

    /** 公开链接令牌有效期（秒），默认 30 天。 */
    private int qsoTokenTtlSeconds = 2_592_000;

    /** 仅用于启动期做环境相关的安全自检；单测里直接 new 出来的实例为 null。 */
    @Autowired(required = false)
    private Environment environment;

    private Jwt jwt = new Jwt();
    private Auth auth = new Auth();
    private Admin admin = new Admin();
    private Cors cors = new Cors();
    private Lotw lotw = new Lotw();
    private MapConfig map = new MapConfig();
    private Subdivision subdivision = new Subdivision();
    private Wechat wechat = new Wechat();

    /** 微信小程序配置：AppID/AppSecret 留空时前端只展示网页二维码。 */
    @Data
    public static class Wechat {
        private MiniProgram miniProgram = new MiniProgram();
    }

    @Data
    public static class MiniProgram {
        private String appId = "";
        private String appSecret = "";
        /** 小程序码落地页（需在 mini program app.json 的 pages 中注册） */
        private String page = "pages/gateway/gateway";
        /** release / trial / develop */
        private String envVersion = "release";
        private String apiBase = "https://api.weixin.qq.com";
        private int width = 430;
    }

    /**
     * QSO 地区（DXCC 下一级）回填开关。
     *
     * <p>规则在代码/资源文件里，历史数据的 {@code subdivision} 是空的，
     * 靠启动时按呼号重算一次补齐；这也是「dxcc 前缀库更新后重算」的入口。</p>
     */
    @Data
    public static class Subdivision {
        private Backfill backfill = new Backfill();

        @Data
        public static class Backfill {
            /** 关闭后启动不做任何 UPDATE（管理端点仍可手动跑） */
            private boolean enabled = true;
            /** 单次启动最多补多少行，超过就停，剩下的留给下次启动或手工端点 */
            private int maxRows = 50000;
        }
    }

    /**
     * 地图配置。按国内地图服务合规要求，只允许腾讯 / 高德 / 百度 / 天地图，
     * 不使用 Google、Bing、Mapbox、Leaflet + OSM 等境外或无资质底图。
     * 密钥留空时前端不加载任何瓦片，只展示矢量统计，避免白屏与合规风险。
     */
    @Data
    public static class MapConfig {
        /**
         * 底图提供方：gaode（高德，免 key 瓦片，默认）/ tencent（腾讯免 key 瓦片）/
         * tianditu（天地图，需要 key）/ none（只用矢量统计表）。
         *
         * <p>国内合规底图，不接境外 OSM / Google 等；高德与腾讯瓦片是 GCJ-02 坐标，
         * 前端会把 WGS84 的点转换后再叠加，天地图是 CGCS2000（≈WGS84）无需转换。</p>
         */
        private String provider = "gaode";
        /** 腾讯位置服务浏览器端密钥（旧的 JS SDK 方式保留兼容）；空表示不用 */
        private String tmapKey = "";
        /** 天地图 key（provider=tianditu 时必填） */
        private String tiandituKey = "";
        /** 已配置密钥时地图初始中心，默认中国中部 */
        private double centerLat = 34.5;
        private double centerLon = 108.9;
        private int zoom = 4;
    }

    /**
     * LoTW 相关配置。签名在本地完成，不需要安装 TQSL；
     * 上传地址固定为 ARRL 的匿名接收端，只有下载需要账号密码。
     */
    @Data
    public static class Lotw {
        /** 加密 LoTW 私钥与网站密码用的口令，换掉后旧密文将无法解密 */
        private String secret = "GBQlog-Change-This-Lotw-Secret-0123456789";
        /** 是否允许定时自动上传（各账号可在 LoTW 页面开启） */
        private boolean autoUploadEnabled = true;
        /** 自动上传检查间隔（毫秒），默认 5 分钟 */
        private long autoUploadCheckMs = 300000;
        private String uploadUrl = "https://lotw.arrl.org/lotw/upload";
        private String downloadUrl = "https://lotw.arrl.org/lotwuser/lotwreport.adi";
        /** 单次上传最多条数，避免一次签太多导致请求过大 */
        private int batchSize = 500;
    }

    @Data
    public static class Jwt {
        private String secret = "change-me-change-me-change-me-change-me";
        private int accessMinutes = 120;
        private int refreshDays = 7;
    }

    @Data
    public static class Auth {
        private boolean allowRegistration = true;
        private boolean emailVerification = false;
        private int codeMinutes = 10;
        private boolean rsaEnabled = true;
        private String rsaPrivateKey = "";
    }

    @Data
    public static class Admin {
        private String username = "admin";
        private String password = "admin123";
        private String email = "admin@gbqlog.local";
        /**
         * 置为 true 时，启动会把已存在管理员的密码重置为 {@link #password}。
         * 用于忘记密码时自助恢复；重置完请改回 false 并重启。
         */
        private boolean resetPassword = false;
    }

    @Data
    public static class Cors {
        /**
         * 允许的跨域来源。生产是同源部署（nginx 反代 /api），但浏览器对 POST 仍会带
         * Origin 头，所以对外访问地址必须出现在这里，否则报 "Invalid CORS request"。
         * 除本列表外，{@code gbqlog.public-base-url} 的 origin 会被自动并入。
         */
        private List<String> allowedOrigins = new ArrayList<>(List.of(
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://localhost:8080",
                "http://127.0.0.1:8080",
                "http://localhost:8088",
                "http://127.0.0.1:8088"
        ));
    }

    /**
     * 生产环境安全自检：仍沿用仓库里的公开默认密钥就直接让启动失败（fail-fast）。
     *
     * <p>带着一个全世界都知道的密钥上线，等于把"对任意 qsoId 自签公开链接"的能力公开
     * —— 可读他人通联、可替他人确认/签收。宁可起不来，也不能悄悄降级。</p>
     */
    @PostConstruct
    void rejectDefaultQsoTokenSecretInProd() {
        if (environment == null
                || !Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            return;
        }
        String secret = qsoTokenSecret == null ? "" : qsoTokenSecret.trim();
        if (secret.isEmpty()
                || secret.equals("change-me")
                || secret.equals(DEFAULT_QSO_TOKEN_SECRET)
                // docker/.env.example 里的示例值，同样是公开的
                || secret.equals("Change-This-Qso-Token-Secret-In-Production")) {
            throw new IllegalStateException("FAIL-FAST: 生产环境（profile=prod）仍在使用默认的 "
                    + "gbqlog.qso-token-secret，公开确认/签收链接可被任意伪造。"
                    + "请设置环境变量 GBQLOG_QSO_TOKEN_SECRET 为随机长串后重新启动。");
        }
    }
}
