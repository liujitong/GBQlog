package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.EmailCode;
import xyz.mlxkj.gbqlog.mapper.EmailCodeMapper;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;


@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailCodeMapper emailCodeMapper;
    private final MailService mailService;
    private final MailTemplateService mailTemplateService;

    /**
     * 生成验证码并尝试发送。返回 devCode 仅用于未配置 SMTP 的开发环境
     * （此时验证码会打印在服务端日志里）。
     */
    public String sendCode(String email, String purpose, int validMinutes, String lang) {
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        EmailCode row = new EmailCode();
        row.setEmail(email);
        row.setCode(code);
        row.setPurpose(purpose);
        row.setExpiresAt(Times.now().plusMinutes(validMinutes));
        row.setUsed(false);
        row.setCreatedAt(Times.now());
        emailCodeMapper.insert(row);

        if (!mailService.configured()) {
            log.warn("未配置 SMTP，验证码 {} 仅打印在日志中（{}）", code, email);
            return code;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("emailCode", code);
        vars.put("validMinutes", String.valueOf(validMinutes));
        mailTemplateService.send("verify", email, lang, vars);
        return null;
    }

    /**
     * 发送一封普通纯文本邮件。未配置 SMTP 时直接抛业务异常，
     * 让调用方（如公开页「索取通信地址」）能明确告诉用户「本台未开通邮件」，
     * 而不是假装发送成功。
     */
    public void sendText(String to, String subject, String text) {
        mailService.sendText(to, subject, text);
    }

    public void verify(String email, String purpose, String code) {        if (code == null || code.isBlank()) {
            throw new BizException(400, "请输入邮箱验证码");
        }
        EmailCode row = emailCodeMapper.selectOne(com.baomidou.mybatisplus.core.toolkit.Wrappers
                .<EmailCode>lambdaQuery()
                .eq(EmailCode::getEmail, email)
                .eq(EmailCode::getPurpose, purpose)
                .eq(EmailCode::getUsed, false)
                .orderByDesc(EmailCode::getId)
                .last("LIMIT 1"));
        if (row == null || row.getExpiresAt().isBefore(Times.now())) {
            throw new BizException(400, "验证码已失效，请重新获取");
        }
        if (!row.getCode().equals(code.trim())) {
            throw new BizException(400, "验证码不正确");
        }
        row.setUsed(true);
        emailCodeMapper.updateById(row);
    }
}
