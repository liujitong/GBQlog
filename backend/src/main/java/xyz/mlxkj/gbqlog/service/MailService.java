package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * SMTP 邮件发送：配置来自两个地方，按优先级取用——
 * <ol>
 *   <li><b>系统管理界面</b>（存 {@code app_setting}，改完即生效，无需重启）；</li>
 *   <li><b>docker 环境变量</b> {@code GBQLOG_SMTP_HOST / PORT / USERNAME / PASSWORD / FROM / SSL}。</li>
 * </ol>
 *
 * <p>两处都没配就视为「未开通邮件」：验证码退回日志打印，公开页的
 * 索取地址 / 发送链接会给出明确提示，而不是假装发送成功。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    public static final String KEY_HOST = "mail.smtp.host";
    public static final String KEY_PORT = "mail.smtp.port";
    public static final String KEY_USERNAME = "mail.smtp.username";
    public static final String KEY_PASSWORD = "mail.smtp.password";
    public static final String KEY_FROM = "mail.from";
    public static final String KEY_SSL = "mail.smtp.ssl";

    private static final String ENV_HOST = "GBQLOG_SMTP_HOST";
    private static final String ENV_PORT = "GBQLOG_SMTP_PORT";
    private static final String ENV_USERNAME = "GBQLOG_SMTP_USERNAME";
    private static final String ENV_PASSWORD = "GBQLOG_SMTP_PASSWORD";
    private static final String ENV_FROM = "GBQLOG_SMTP_FROM";
    private static final String ENV_SSL = "GBQLOG_SMTP_SSL";

    private final AppSettingService settings;
    private final Environment env;
    private final AuditService auditService;

    /** 一份生效的 SMTP 配置；{@code source} 标明它来自系统管理（DB）还是环境变量（ENV）。 */
    public record SmtpConfig(String host, int port, String username, String password,
                             String from, boolean ssl, String source) {
    }

    /** 解析当前生效的 SMTP 配置；未配置返回 empty。 */
    public Optional<SmtpConfig> resolve() {
        String host = first(KEY_HOST, ENV_HOST, null);
        if (!hasText(host)) {
            return Optional.empty();
        }
        // 哪边提供的 host，其余字段就优先从哪边取，避免两处配置互相拼接出怪东西
        boolean fromDb = hasText(settings.get(KEY_HOST));
        String source = fromDb ? "DB" : "ENV";
        int port = Integer.parseInt(first(
                fromDb ? KEY_PORT : null,
                ENV_PORT, "465"));
        boolean ssl = Boolean.parseBoolean(first(
                fromDb ? KEY_SSL : null,
                ENV_SSL, "true"));
        return Optional.of(new SmtpConfig(
                host.trim(),
                port,
                nvl(first(fromDb ? KEY_USERNAME : null, ENV_USERNAME, null)),
                nvl(first(fromDb ? KEY_PASSWORD : null, ENV_PASSWORD, null)),
                nvl(first(fromDb ? KEY_FROM : null, ENV_FROM, null)),
                ssl,
                source));
    }

    public boolean configured() {
        return resolve().isPresent();
    }

    /**
     * 发送纯文本邮件。未配置 SMTP 抛 503（前端能拿到明确文案），
     * 发送失败抛 500 并带上底层原因，方便在管理界面排查。
     */
    public void sendText(String to, String subject, String text) {
        SmtpConfig c = resolve().orElseThrow(() -> new BizException(503,
                "邮件服务尚未配置：请在「系统管理 → SMTP 邮件」填写，或在部署环境变量里设置 "
                        + ENV_HOST + " / " + ENV_USERNAME + " / " + ENV_PASSWORD));
        try {
            JavaMailSenderImpl sender = buildSender(c);
            SimpleMailMessage message = new SimpleMailMessage();
            if (hasText(c.from())) {
                message.setFrom(c.from());
            }
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            sender.send(message);
            log.info("邮件已发送 -> {}（{}）", to, subject);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("邮件发送失败 -> {}（{}:{}）", to, c.host(), c.port(), e);
            throw new BizException(500, "邮件发送失败：" + rootMessage(e));
        }
    }

    /** 发送 HTML 邮件（模板正文支持 <style> 与内联 CSS）。 */
    public void sendHtml(String to, String subject, String html) {
        SmtpConfig c = resolve().orElseThrow(() -> new BizException(503,
                "邮件服务尚未配置：请在「系统管理 → SMTP 邮件」填写，或在部署环境变量里设置 "
                        + ENV_HOST + " / " + ENV_USERNAME + " / " + ENV_PASSWORD));
        try {
            JavaMailSenderImpl sender = buildSender(c);
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            if (hasText(c.from())) {
                helper.setFrom(c.from());
            }
            helper.setTo(to);
            helper.setSubject(subject == null ? "" : subject.replaceAll("[\r\n]+", " "));
            helper.setText(html == null ? "" : html, true);
            sender.send(message);
            log.info("HTML 邮件已发送 -> {}（{}）", to, subject);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("HTML 邮件发送失败 -> {}（{}:{}）", to, c.host(), c.port(), e);
            throw new BizException(500, "邮件发送失败：" + rootMessage(e));
        }
    }

    /** 发送带附件的 HTML 邮件（电子 QSL 卡片以图片附件随信发送，正文不再内嵌卡片图）。 */
    public void sendHtmlWithAttachment(String to, String subject, String html,
                                       byte[] attachment, String filename, String contentType) {
        SmtpConfig c = resolve().orElseThrow(() -> new BizException(503,
                "邮件服务尚未配置：请在「系统管理 → SMTP 邮件」填写，或在部署环境变量里设置 "
                        + ENV_HOST + " / " + ENV_USERNAME + " / " + ENV_PASSWORD));
        try {
            JavaMailSenderImpl sender = buildSender(c);
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            if (hasText(c.from())) {
                helper.setFrom(c.from());
            }
            helper.setTo(to);
            helper.setSubject(subject == null ? "" : subject.replaceAll("[\r\n]+", " "));
            helper.setText(html == null ? "" : html, true);
            if (attachment != null && attachment.length > 0) {
                String name = hasText(filename) ? filename.replaceAll("[\r\n\"\\\\/]", "_") : "attachment.bin";
                String mime = hasText(contentType) ? contentType : "application/octet-stream";
                helper.addAttachment(name, new org.springframework.core.io.ByteArrayResource(attachment), mime);
            }
            sender.send(message);
            log.info("带附件邮件已发送 -> {}（{}，附件 {}，{} 字节）", to, subject, filename,
                    attachment == null ? 0 : attachment.length);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("带附件邮件发送失败 -> {}（{}:{}）", to, c.host(), c.port(), e);
            throw new BizException(500, "邮件发送失败：" + rootMessage(e));
        }
    }

    /** 管理界面「发送测试邮件」。 */
    public void testSend(String to, AuthUser user) {
        sendText(to, "[GBQlog] SMTP 测试邮件",
                "这是一封 GBQlog 的测试邮件。\n收到它说明 SMTP 配置有效，"
                        + "SMTP 配置正常。\n\n73!");
        auditService.log("MAIL_SETTINGS_TEST", "app_setting", null, "测试邮件发送至 " + maskEmail(to));
    }

    /** 管理界面展示用：密码只回显掩码，不回明文。 */
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        Optional<SmtpConfig> opt = resolve();
        m.put("configured", opt.isPresent());
        m.put("source", opt.map(SmtpConfig::source).orElse("NONE"));
        if (opt.isPresent()) {
            SmtpConfig c = opt.get();
            m.put("host", c.host());
            m.put("port", c.port());
            m.put("username", c.username());
            m.put("from", c.from());
            m.put("ssl", c.ssl());
            m.put("passwordSet", hasText(c.password()));
        }
        m.put("envHint", ENV_HOST + " / " + ENV_PORT + " / " + ENV_USERNAME
                + " / " + ENV_PASSWORD + " / " + ENV_FROM + " / " + ENV_SSL);
        return m;
    }

    private JavaMailSenderImpl buildSender(SmtpConfig c) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(c.host());
        sender.setPort(c.port());
        if (hasText(c.username())) {
            sender.setUsername(c.username());
            sender.setPassword(c.password());
        }
        Properties p = sender.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth", hasText(c.username()) ? "true" : "false");
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.writetimeout", "15000");
        if (c.ssl()) {
            // 465 走隐式 SSL
            p.put("mail.smtp.ssl.enable", "true");
            p.put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory");
            p.put("mail.smtp.socketFactory.port", String.valueOf(c.port()));
        } else {
            // 587 / 25 通常走 STARTTLS；服务器不支持时降级明文
            p.put("mail.smtp.starttls.enable", "true");
        }
        return sender;
    }

    /** 依序取第一个非空值：DB 键（可为 null 表示跳过）→ 环境变量 → 默认值。 */
    private String first(String dbKey, String envKey, String defaultValue) {
        if (dbKey != null) {
            String v = settings.get(dbKey);
            if (hasText(v)) {
                return v;
            }
        }
        String v = env.getProperty(envKey);
        return hasText(v) ? v : defaultValue;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String name = email.substring(0, at);
        return (name.length() <= 2 ? name : name.substring(0, 2)) + "***" + email.substring(at);
    }

    private static String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        return msg == null ? cur.getClass().getSimpleName()
                : msg.substring(0, Math.min(msg.length(), 200));
    }
}
