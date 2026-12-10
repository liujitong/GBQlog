package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.mapper.QsoMapper;
import xyz.mlxkj.gbqlog.mapper.StationMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 可配置邮件模板。正文按 HTML 发送，因此管理员可以写内联 CSS / &lt;style&gt;。
 *
 * <p>占位符统一写成 {@code {{key}}}，由 {@link #render} 替换；未提供的占位符替换为空串。
 * 模板存 {@code app_setting}，键为 {@code mail.template.<type>.subject/body}，改完立即生效。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailTemplateService {

    /** 模板定义：type / 名称 / 默认主题 / 默认正文。 */
    public record Definition(String type, String label, String subject, String body) {
    }

    private static final Map<String, Definition> DEFAULTS = new LinkedHashMap<>();
    private static final Map<String, Definition> EN_DEFAULTS = new LinkedHashMap<>();

    private static final String FOOTER_ZH = """
            <div style="margin-top:28px;padding-top:14px;border-top:1px solid #e2e8f0;color:#94a3b8;font-size:11px;line-height:1.7">
              由 <a href="https://github.com/liujitong/GBQlog" style="color:#94a3b8;text-decoration:none">GBQlog</a> 生成并发送，-- 一个由
              <a href="https://github.com/liujitong" style="color:#94a3b8;text-decoration:none">BG2GBQ</a> 开发的日志管理员
            </div>""";
    private static final String FOOTER_EN = """
            <div style="margin-top:28px;padding-top:14px;border-top:1px solid #e2e8f0;color:#94a3b8;font-size:11px;line-height:1.7">
              Generated and sent by <a href="https://github.com/liujitong/GBQlog" style="color:#94a3b8;text-decoration:none">GBQlog</a>,
              -- a logbook manager developed by <a href="https://github.com/liujitong" style="color:#94a3b8;text-decoration:none">BG2GBQ</a>
            </div>""";

    static {
        DEFAULTS.put("verify", new Definition("verify", "邮箱验证码",
                "[{{siteName}}] 邮箱验证码",
                """
                <div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;background:#f1f5f9;padding:28px">
                  <div style="max-width:520px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;overflow:hidden">
                    <div style="background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff">
                      <div style="font-size:13px;letter-spacing:2px;opacity:.8">{{siteName}}</div>
                      <div style="font-size:22px;font-weight:700;margin-top:4px">邮箱验证码</div>
                    </div>
                    <div style="padding:26px">
                      <p style="margin:0 0 14px;color:#334155">你好，你的验证码是：</p>
                      <div style="font-size:30px;font-weight:700;letter-spacing:8px;color:#1e3a8a;background:#eff6ff;border-radius:10px;padding:14px;text-align:center">{{emailCode}}</div>
                      <p style="margin:14px 0 0;color:#64748b;font-size:13px">验证码 {{validMinutes}} 分钟内有效，如非本人操作请忽略这封邮件。</p>
                    </div>
                  </div>
                </div>
                """));

        String linkStyle = "display:inline-block;background:#2563eb;color:#fff;text-decoration:none;padding:10px 18px;border-radius:8px;font-weight:600;margin:6px 6px 6px 0";
        String box = "max-width:560px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;overflow:hidden;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif";
        DEFAULTS.put("confirm", new Definition("confirm", "通联确认链接",
                "[{{siteName}}] 通联确认 - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\">"
                        + "<div style=\"" + box + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">通联确认</div></div>"
                        + "<div style=\"padding:26px;color:#334155\">"
                        + "<p style=\"margin:0 0 12px\">老朋友你好 / Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">我的日志里记录了这次通联：</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:12px 14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationCallsign}}</b> ⇄ <b>{{qsoCallsign}}</b><br>"
                        + "时间：{{qsoTimeUtc}}<br>频率 / 波段 / 模式：{{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}<br>"
                        + "RST：{{qsoRstSent}} / {{qsoRstRecv}}{{qsoExtra}}</div>"
                        + "<p style=\"margin:0 0 12px\">麻烦你确认一下这次通联是否真实发生：</p>"
                        + "<a href=\"{{confirmUrl}}\" style=\"" + linkStyle + "\">确认这次通联</a>"
                        + "<p style=\"margin:14px 0 0;color:#64748b;font-size:13px\">确认通联与卡片签收是两件独立的事，本邮件只用于确认通联。</p>"
                        + "{{customNote}}"
                        + "<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p>"
                        + "</div></div></div>"));

        DEFAULTS.put("sign", new Definition("sign", "卡片签收链接",
                "[{{siteName}}] QSL 卡片签收 - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\">"
                        + "<div style=\"" + box + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#0e7490);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">QSL 卡片签收</div></div>"
                        + "<div style=\"padding:26px;color:#334155\">"
                        + "<p style=\"margin:0 0 12px\">老朋友你好 / Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">我的 QSL 卡片已经寄出：</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:12px 14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationCallsign}}</b> ⇄ <b>{{qsoCallsign}}</b><br>"
                        + "时间：{{qsoTimeUtc}}<br>频率 / 波段 / 模式：{{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}{{qsoExtra}}</div>"
                        + "<a href=\"{{signUrl}}\" style=\"" + linkStyle + "\">我已收到卡片，签收</a>"
                        + "{{customNote}}"
                        + "<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p>"
                        + "</div></div></div>"));

        Definition signDef = DEFAULTS.get("sign");
        String signConfirmedBody = signDef.body().replaceAll(
                "<a href=\"\\{\\{confirmUrl}}[^>]*>.*?</a>", "");
        DEFAULTS.put("signConfirmed", new Definition("signConfirmed", "卡片签收（通联已确认）",
                signDef.subject(), signConfirmedBody));

        DEFAULTS.put("address", new Definition("address", "通信地址邮件",
                "我的通信地址 / My QSL address - {{stationCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\">"
                        + "<div style=\"" + box + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">我的通信地址</div></div>"
                        + "<div style=\"padding:26px;color:#334155\">"
                        + "<p style=\"margin:0 0 12px\">老朋友你好 / Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">非常感谢你与我通联，我的通信地址如下：</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationAddress}}</b> {{stationCallsign}} &lt;收&gt;<br>{{stationName}}"
                        + "</div>"
                        + "<p style=\"margin:0 0 8px\">你我的通联记录：<b>{{qsoCallsign}}</b> · {{qsoTimeUtc}} · {{qsoBand}} {{qsoMode}}</p>"
                        + "<p style=\"margin:0 0 8px;color:#64748b\">如需 QSL 卡片，请来信注明你的呼号与邮寄地址。</p>"
                        + "<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p>"
                        + "</div></div></div>"));

        DEFAULTS.put("eqsl", new Definition("eqsl", "电子 QSL 邮件",
                "[{{siteName}}] 电子 QSL - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:24px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif\">"
                        + "<div style=\"max-width:640px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;padding:24px;color:#334155\">"
                        + "<p style=\"margin:0 0 12px\">你好 / Hello OM,</p>"
                        + "<p style=\"margin:0 0 12px\">感谢与 <b>{{stationCallsign}}</b> 通联，附上本次通联的电子 QSL 卡片：</p>"
                        + "<img src=\"cid:qslcard\" alt=\"QSL\" style=\"max-width:100%;border-radius:10px;border:1px solid #e2e8f0\" />"
                        + "<div style=\"margin-top:14px;line-height:1.9;font-size:14px\">"
                        + "<b>{{qsoCallsign}}</b> · {{qsoDate}} {{qsoTimeUtc}}<br>"
                        + "频率 / 波段 / 模式：{{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}<br>RST：{{qsoRstSent}} / {{qsoRstRecv}}"
                        + "</div>"
                        + "<p style=\"margin:14px 0 0\"><a href=\"{{confirmUrl}}\" style=\"display:inline-block;background:#2563eb;color:#fff;text-decoration:none;padding:9px 16px;border-radius:8px\">确认这次通联</a></p>"
                        + "{{customNote}}"
                        + "<p style=\"margin:20px 0 0\">73!<br><b>{{operatorCallsign}}</b></p>"
                        + "</div></div>"));

        DEFAULTS.put("test", new Definition("test", "SMTP 测试邮件",
                "[{{siteName}}] SMTP 测试邮件",
                "<div style=\"font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;padding:24px;color:#334155\">"
                        + "<h2 style=\"margin:0 0 10px;color:#1e3a8a\">{{siteName}} SMTP 测试</h2>"
                        + "<p>这是一封测试邮件。收到它说明 SMTP 配置有效，公开页的「索取通信地址」「发送确认/签收链接」都可以正常发信了。</p>"
                        + "<p style=\"margin-top:22px\">73!<br><b>{{operatorCallsign}}</b></p></div>"));

        String enBox = "max-width:560px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;overflow:hidden;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;color:#334155";
        String enLink = "display:inline-block;background:#2563eb;color:#fff;text-decoration:none;padding:10px 18px;border-radius:8px;font-weight:600;margin:6px 6px 6px 0";
        EN_DEFAULTS.put("verify", new Definition("verify", "Email verification",
                "[{{siteName}}] Email verification code",
                "<div style=\"background:#f1f5f9;padding:28px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif\">"
                        + "<div style=\"max-width:520px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;overflow:hidden\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">Email verification</div></div>"
                        + "<div style=\"padding:26px;color:#334155\"><p style=\"margin:0 0 14px\">Hello, your verification code is:</p>"
                        + "<div style=\"font-size:30px;font-weight:700;letter-spacing:8px;color:#1e3a8a;background:#eff6ff;border-radius:10px;padding:14px;text-align:center\">{{emailCode}}</div>"
                        + "<p style=\"margin:14px 0 0;color:#64748b;font-size:13px\">The code is valid for {{validMinutes}} minutes. If you did not request it, please ignore this email.</p></div></div></div>"));

        EN_DEFAULTS.put("confirm", new Definition("confirm", "Contact confirmation link",
                "[{{siteName}}] Contact confirmation - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\"><div style=\"" + enBox + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">Contact confirmation</div></div>"
                        + "<div style=\"padding:26px\"><p style=\"margin:0 0 12px\">Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">I have this contact in my log:</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:12px 14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationCallsign}}</b> ⇄ <b>{{qsoCallsign}}</b><br>Time: {{qsoTimeUtc}}<br>Frequency / Band / Mode: {{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}<br>"
                        + "RST: {{qsoRstSent}} / {{qsoRstRecv}}{{qsoExtra}}</div>"
                        + "<p style=\"margin:0 0 12px\">Please confirm whether this contact took place:</p>"
                        + "<a href=\"{{confirmUrl}}\" style=\"" + enLink + "\">Confirm this contact</a>"
                        + "<p style=\"margin:14px 0 0;color:#64748b;font-size:13px\">Contact confirmation and QSL card receipt are independent. This email is only for confirming the contact.</p>"
                        + "{{customNote}}<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p></div></div></div>"));

        EN_DEFAULTS.put("sign", new Definition("sign", "QSL card receipt link",
                "[{{siteName}}] QSL card receipt - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\"><div style=\"" + enBox + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#0e7490);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">QSL card receipt</div></div>"
                        + "<div style=\"padding:26px\"><p style=\"margin:0 0 12px\">Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">My QSL card has been sent:</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:12px 14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationCallsign}}</b> ⇄ <b>{{qsoCallsign}}</b><br>Time: {{qsoTimeUtc}}<br>Frequency / Band / Mode: {{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}{{qsoExtra}}</div>"
                        + "<a href=\"{{signUrl}}\" style=\"" + enLink + "\">I received the card</a>{{customNote}}"
                        + "<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p></div></div></div>"));

        Definition enSignDef = EN_DEFAULTS.get("sign");
        String enSignConfirmedBody = enSignDef.body().replaceAll(
                "<a href=\"\\{\\{signUrl}}[^>]*>.*?</a>", "");
        EN_DEFAULTS.put("signConfirmed", new Definition("signConfirmed", "Card receipt (contact confirmed)",
                enSignDef.subject(), enSignConfirmedBody));

        EN_DEFAULTS.put("address", new Definition("address", "Mailing address",
                "My QSL address - {{stationCallsign}}",
                "<div style=\"background:#f1f5f9;padding:28px\"><div style=\"" + enBox + "\">"
                        + "<div style=\"background:linear-gradient(135deg,#0f172a,#1e3a8a);padding:22px 26px;color:#fff\">"
                        + "<div style=\"font-size:13px;letter-spacing:2px;opacity:.8\">{{siteName}}</div>"
                        + "<div style=\"font-size:22px;font-weight:700;margin-top:4px\">My mailing address</div></div>"
                        + "<div style=\"padding:26px\"><p style=\"margin:0 0 12px\">Hello OM,</p>"
                        + "<p style=\"margin:0 0 8px\">Thank you for the contact. My mailing address is:</p>"
                        + "<div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:14px;margin-bottom:14px;line-height:1.9\">"
                        + "<b>{{stationAddress}}</b> {{stationCallsign}} &lt;TO&gt;<br>{{stationName}}</div>"
                        + "<p style=\"margin:0 0 8px\">Our contact: <b>{{qsoCallsign}}</b> · {{qsoTimeUtc}} · {{qsoFreqMhz}} MHz · {{qsoBand}} {{qsoMode}}</p>"
                        + "<p style=\"margin:0 0 8px;color:#64748b\">If you need a QSL card, please include your callsign and mailing address in your reply.</p>"
                        + "<p style=\"margin:22px 0 0\">73!<br><b>{{operatorCallsign}}</b></p></div></div></div>"));

        EN_DEFAULTS.put("eqsl", new Definition("eqsl", "Electronic QSL email",
                "[{{siteName}}] Electronic QSL - {{stationCallsign}} ⇄ {{qsoCallsign}}",
                "<div style=\"background:#f1f5f9;padding:24px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif\">"
                        + "<div style=\"max-width:640px;margin:0 auto;background:#fff;border:1px solid #e2e8f0;border-radius:16px;padding:24px;color:#334155\">"
                        + "<p style=\"margin:0 0 12px\">Hello OM,</p>"
                        + "<p style=\"margin:0 0 12px\">Thank you for the contact with <b>{{stationCallsign}}</b>. Here is the electronic QSL card:</p>"
                        + "<img src=\"cid:qslcard\" alt=\"QSL\" style=\"max-width:100%;border-radius:10px;border:1px solid #e2e8f0\" />"
                        + "<div style=\"margin-top:14px;line-height:1.9;font-size:14px\"><b>{{qsoCallsign}}</b> · {{qsoDate}} {{qsoTimeUtc}}<br>"
                        + "Frequency / Band / Mode: {{qsoFreqMhz}} MHz / {{qsoBand}} / {{qsoMode}}<br>RST: {{qsoRstSent}} / {{qsoRstRecv}}</div>"
                        + "<p style=\"margin:14px 0 0\"><a href=\"{{confirmUrl}}\" style=\"display:inline-block;background:#2563eb;color:#fff;text-decoration:none;padding:9px 16px;border-radius:8px\">Confirm this contact</a></p>"
                        + "{{customNote}}<p style=\"margin:20px 0 0\">73!<br><b>{{operatorCallsign}}</b></p></div></div>"));

        EN_DEFAULTS.put("test", new Definition("test", "SMTP test email",
                "[{{siteName}}] SMTP test email",
                "<div style=\"font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;padding:24px;color:#334155\">"
                        + "<h2 style=\"margin:0 0 10px;color:#1e3a8a\">{{siteName}} SMTP test</h2>"
                        + "<p>This is a test email. If you received it, the SMTP configuration works.</p>"
                        + "<p style=\"margin-top:22px\">73!<br><b>{{operatorCallsign}}</b></p></div>"));

        // 所有默认模板统一加不醒目页脚；用户自定义模板不强制追加。
        DEFAULTS.replaceAll((k, d) -> new Definition(d.type(), d.label(), d.subject(), d.body() + FOOTER_ZH));
        EN_DEFAULTS.replaceAll((k, d) -> new Definition(d.type(), d.label(), d.subject(), d.body() + FOOTER_EN));
    }

    /** 管理页可插入的占位符。 */
    public static final List<Map<String, String>> PLACEHOLDERS = List.of(
            ph("siteName", "站点名称"),
            ph("siteTitle", "首页标题"),
            ph("operatorNickname", "操作员昵称"),
            ph("operatorUsername", "操作员账号"),
            ph("operatorCallsign", "操作员/绑定呼号"),
            ph("stationCallsign", "台站呼号"),
            ph("stationName", "台站名称"),
            ph("stationQth", "台站 QTH"),
            ph("stationAddress", "台站通信地址"),
            ph("stationGrid", "台站网格"),
            ph("stationProvince", "台站省份"),
            ph("stationCountry", "台站国家/地区"),
            ph("stationCqZone", "台站 CQ 区"),
            ph("stationItuZone", "台站 ITU 区"),
            ph("qsoCallsign", "对方呼号"),
            ph("qsoName", "对方姓名"),
            ph("qsoEmail", "对方邮箱"),
            ph("qsoFreqMhz", "通联频率（MHz）"),
            ph("qsoSubmode", "子模式"),
            ph("qsoTxPower", "发射功率"),
            ph("qsoQth", "对方 QTH"),
            ph("qsoGrid", "对方网格"),
            ph("qsoCountry", "对方国家/地区"),
            ph("qsoState", "对方省/州"),
            ph("qsoCont", "对方大洲"),
            ph("qsoCqZone", "对方 CQ 区"),
            ph("qsoItuZone", "对方 ITU 区"),
            ph("qsoIota", "IOTA 编号"),
            ph("qsoSota", "SOTA 编号"),
            ph("qsoPota", "POTA 编号"),
            ph("qsoPropMode", "传播模式"),
            ph("qsoSatMode", "卫星模式"),
            ph("qsoQslVia", "QSL 方式"),
            ph("qsoQslSent", "QSL 已寄出"),
            ph("qsoQslRcvd", "QSL 已收到"),
            ph("qsoOperator", "对方操作员"),
            ph("qsoDate", "通联日期"),
            ph("qsoTimeUtc", "通联时间（UTC）"),
            ph("qsoBand", "波段"),
            ph("qsoMode", "模式"),
            ph("qsoRstSent", "我方 RST"),
            ph("qsoRstRecv", "对方 RST"),
            ph("qsoSatName", "卫星名称"),
            ph("qsoExtra", "附加信息（卫星/备注）"),
            ph("qsoNote", "这条 QSO 的备注"),
            ph("confirmUrl", "通联确认链接"),
            ph("signUrl", "卡片签收链接"),
            ph("qslCardNo", "电子 QSL 卡片号"),
            ph("customNote", "发送时附加备注"),
            ph("emailCode", "邮箱验证码"),
            ph("validMinutes", "验证码有效期（分钟）"),
            ph("year", "当前年份"));

    private final AppSettingService settings;
    private final MailService mailService;
    private final SiteSettingsService siteSettings;
    private final QsoMapper qsoMapper;
    private final StationMapper stationMapper;

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Definition d : DEFAULTS.values()) {
            Definition en = EN_DEFAULTS.get(d.type());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", d.type());
            m.put("label", d.label());
            m.put("labelEn", en == null ? d.label() : en.label());
            m.put("subject", value(d.type(), "zh", "subject", d.subject()));
            m.put("body", value(d.type(), "zh", "body", d.body()));
            m.put("subjectEn", value(d.type(), "en", "subject", en == null ? d.subject() : en.subject()));
            m.put("bodyEn", value(d.type(), "en", "body", en == null ? d.body() : en.body()));
            out.add(m);
        }
        return out;
    }

    public List<Map<String, String>> placeholders() {
        return PLACEHOLDERS;
    }

    public void save(String type, String lang, String subject, String body) {
        require(type);
        String l = normalizeLang(lang);
        if (subject != null) {
            settings.put(key(type, l, "subject"), subject.trim());
        }
        if (body != null) {
            settings.put(key(type, l, "body"), body);
        }
    }

    public void reset(String type, String lang) {
        require(type);
        String l = normalizeLang(lang);
        settings.put(key(type, l, "subject"), null);
        settings.put(key(type, l, "body"), null);
    }

    public Rendered render(String type, String lang, Map<String, String> vars) {
        String l = normalizeLang(lang);
        Definition d = require(type, l);
        Map<String, String> all = baseVars();
        if (vars != null) {
            all.putAll(vars);
        }
        String subject = replace(value(type, l, "subject", d.subject()), all, false);
        String body = replace(value(type, l, "body", d.body()), all, true);
        return new Rendered(type, l, subject, body);
    }

    /** 预览：用系统里最近一条 QSO 随机填充字段，返回渲染后的主题/正文。 */
    public Map<String, Object> preview(String type, String lang) {
        Qso q = null;
        try {
            var list = qsoMapper.selectList(com.baomidou.mybatisplus.core.toolkit.Wrappers.<Qso>lambdaQuery()
                    .eq(Qso::getDeleted, false).orderByDesc(Qso::getId).last("LIMIT 50"));
            if (!list.isEmpty()) {
                q = list.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(list.size()));
            }
        } catch (Exception ignore) {
            // 数据库暂不可用时仍用占位数据预览
        }
        Map<String, String> vars = new LinkedHashMap<>();
        if (q != null) {
            Station st = q.getStationId() == null ? null : stationMapper.selectById(q.getStationId());
            vars.put("stationCallsign", st == null ? q.getStationCallsign() : st.getCallsign());
            vars.put("stationName", st == null ? "" : st.getName());
            vars.put("stationQth", st == null ? "" : st.getQth());
            vars.put("stationGrid", st == null ? "" : st.getGrid());
            vars.put("qsoCallsign", q.getCallsign());
            vars.put("qsoName", q.getName() == null ? "" : q.getName());
            vars.put("qsoEmail", q.getEmail() == null ? "" : q.getEmail());
            vars.put("qsoDate", q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toLocalDate().toString());
            vars.put("qsoTimeUtc", q.getQsoTimeUtc() == null ? "" : q.getQsoTimeUtc().toString().replace('T', ' ') + " UTC");
            vars.put("qsoFreqMhz", q.getFreqMhz() == null ? "" : q.getFreqMhz().stripTrailingZeros().toPlainString());
            vars.put("qsoBand", q.getBand());
            vars.put("qsoMode", q.getMode());
            vars.put("qsoSubmode", q.getSubmode());
            vars.put("qsoTxPower", q.getTxPower() == null ? "" : q.getTxPower().stripTrailingZeros().toPlainString() + " W");
            vars.put("qsoRstSent", q.getRstSent());
            vars.put("qsoRstRecv", q.getRstRecv());
            vars.put("qsoQth", q.getQth());
            vars.put("qsoGrid", q.getGrid());
            vars.put("qsoCountry", q.getCountry());
            vars.put("qsoState", q.getState());
            vars.put("qsoCont", q.getCont());
            vars.put("qsoCqZone", q.getCqz() == null ? "" : String.valueOf(q.getCqz()));
            vars.put("qsoItuZone", q.getItuz() == null ? "" : String.valueOf(q.getItuz()));
            vars.put("qsoIota", q.getIota());
            vars.put("qsoSota", q.getSotaRef());
            vars.put("qsoPota", q.getPotaRef());
            vars.put("qsoPropMode", q.getPropMode());
            vars.put("qsoSatName", q.getSatName());
            vars.put("qsoSatMode", q.getSatMode());
            vars.put("qsoQslVia", q.getQslVia());
            vars.put("qsoQslSent", q.getQslSent());
            vars.put("qsoQslRcvd", q.getQslRcvd());
            vars.put("qsoNote", q.getRemark());
            vars.put("qslCardNo", "DIG-PREVIEW");
            vars.put("confirmUrl", "https://example.com/public/qso/preview");
        }
        Rendered r = render(type, lang, vars);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subject", r.subject());
        out.put("body", r.body());
        out.put("qsoCallsign", vars.getOrDefault("qsoCallsign", "BG2GBQ"));
        out.put("lang", normalizeLang(lang));
        return out;
    }

    /** 管理界面测试邮件，使用可配置的 test 模板。 */
    public void sendTest(String to, String operatorCallsign, String lang) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("operatorCallsign", operatorCallsign == null ? "" : operatorCallsign);
        send("test", to, lang, vars);
    }

    public void send(String type, String to, Map<String, String> vars) {
        send(type, to, "zh", vars);
    }

    public void send(String type, String to, String lang, Map<String, String> vars) {
        Rendered r = render(type, lang, vars);
        mailService.sendHtml(to, r.subject(), r.body());
    }

    public record Rendered(String type, String lang, String subject, String body) {
    }

    private Map<String, String> baseVars() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("siteName", str(siteSettings.publicView().get("name")));
        m.put("siteTitle", str(siteSettings.publicView().get("title")));
        m.put("operatorNickname", "");
        m.put("operatorUsername", "");
        m.put("operatorCallsign", "");
        m.put("stationCallsign", "");
        m.put("stationName", "");
        m.put("stationQth", "");
        m.put("stationAddress", "");
        m.put("stationGrid", "");
        m.put("stationProvince", "");
        m.put("stationCountry", "");
        m.put("stationCqZone", "");
        m.put("stationItuZone", "");
        m.put("qsoCallsign", "");
        m.put("qsoName", "");
        m.put("qsoEmail", "");
        m.put("qsoFreqMhz", "");
        m.put("qsoSubmode", "");
        m.put("qsoTxPower", "");
        m.put("qsoQth", "");
        m.put("qsoGrid", "");
        m.put("qsoCountry", "");
        m.put("qsoState", "");
        m.put("qsoCont", "");
        m.put("qsoCqZone", "");
        m.put("qsoItuZone", "");
        m.put("qsoIota", "");
        m.put("qsoSota", "");
        m.put("qsoPota", "");
        m.put("qsoPropMode", "");
        m.put("qsoSatMode", "");
        m.put("qsoQslVia", "");
        m.put("qsoQslSent", "");
        m.put("qsoQslRcvd", "");
        m.put("qsoOperator", "");
        m.put("qsoDate", "");
        m.put("qsoTimeUtc", "");
        m.put("qsoBand", "");
        m.put("qsoMode", "");
        m.put("qsoRstSent", "");
        m.put("qsoRstRecv", "");
        m.put("qsoSatName", "");
        m.put("qsoExtra", "");
        m.put("qsoNote", "");
        m.put("confirmUrl", "");
        m.put("signUrl", "");
        m.put("customNote", "");
        m.put("emailCode", "");
        m.put("validMinutes", "");
        m.put("year", String.valueOf(LocalDate.now().getYear()));
        return m;
    }

    private Definition require(String type, String lang) {
        Definition d = type == null ? null
                : ("en".equals(normalizeLang(lang)) ? EN_DEFAULTS.get(type) : DEFAULTS.get(type));
        if (d == null) {
            throw new IllegalArgumentException("未知邮件模板：" + type);
        }
        return d;
    }

    private Definition require(String type) {
        return require(type, "zh");
    }

    private String value(String type, String lang, String field, String def) {
        String v = settings.get(key(type, lang, field));
        return v == null || v.isBlank() ? def : v;
    }

    private String key(String type, String lang, String field) {
        return "mail.template." + type + ("en".equals(normalizeLang(lang)) ? ".en." : ".") + field;
    }

    private static String normalizeLang(String lang) {
        return lang != null && lang.trim().toLowerCase().startsWith("en") ? "en" : "zh";
    }

    private static String replace(String text, Map<String, String> vars, boolean html) {
        if (text == null) {
            return "";
        }
        String out = text;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            String v = e.getValue() == null ? "" : e.getValue();
            out = out.replace("{{" + e.getKey() + "}}", html ? escapeHtml(v) : v);
        }
        // 未提供的占位符统一清空，避免把 {{xxx}} 原样发给对方
        return out.replaceAll("\\{\\{[A-Za-z0-9_]+}}", "");
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static Map<String, String> ph(String key, String label) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        return m;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
